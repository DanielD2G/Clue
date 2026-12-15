// CLUE: the client microphone's Opus encoder and its JNI entry points (com.clue.audio.Microphone).
//
// A capture thread calls clueMicOpen, which returns a generation, then clueMicEncodeAndSend with
// that generation once per captured frame, then clueMicClose. Nothing here runs on a hot path
// (network receive, decode, presentation, audio playback or input), and nothing allocates per
// packet: the encoder and the packet buffer are made once in clueMicOpen, the PCM comes in a
// direct buffer that the thread reuses, and moonlight-common-c encrypts and sends from static
// buffers.
//
// The generation makes a capture thread that outlived its stop inert. Microphone.stop() waits for
// its thread only for a bounded time; if a read stays stuck in Android, it closes the stream for
// that thread. Every entry point checks the caller's generation under one lock, so a late call
// from the old thread can neither use a destroyed encoder nor send on a newer stream. The lock is
// held only to encode and hand one packet to a non-blocking socket.
#include <jni.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>

#include <android/log.h>
#include <opus.h>

#include "ClueMicWire.h"
#include "ClueMicrophone.h"

#define TAG "ClueMic"

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static OpusEncoder* encoder;      // guarded by lock
static jint generation;           // guarded by lock: the open stream's, 0 when none is open
static jint lastGeneration;       // guarded by lock
static unsigned char packet[CLUE_MIC_MAX_OPUS_BYTES]; // guarded by lock

// Destroys the encoder and closes the native stream. Lock held.
static void closeLocked(void) {
    LiClueMicStop();
    if (encoder != NULL) {
        opus_encoder_destroy(encoder);
        encoder = NULL;
    }
    generation = 0;
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicSetRequested(JNIEnv* env, jclass clazz, jboolean requested) {
    LiClueMicSetRequested(requested);
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicNegotiated(JNIEnv* env, jclass clazz) {
    return LiClueMicNegotiated();
}

// Opens the stream's socket and a mono 48 kHz VOIP encoder with in-band FEC, as the host's
// documentation asks. A stream still open for an earlier capture thread is closed first, which
// makes that thread inert. Returns the new generation (> 0) or a negative error.
JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicOpen(JNIEnv* env, jclass clazz, jint bitrate, jint lossPercent) {
    int err;
    jint result;

    pthread_mutex_lock(&lock);
    if (generation != 0) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "Closing the stream of an earlier capture thread");
        closeLocked();
    }
    err = LiClueMicStart();
    if (err != 0) {
        pthread_mutex_unlock(&lock);
        return err < 0 ? err : -1;
    }
    encoder = opus_encoder_create(48000, 1, OPUS_APPLICATION_VOIP, &err);
    if (encoder == NULL || err != OPUS_OK) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "opus_encoder_create failed: %d", err);
        encoder = NULL;
        LiClueMicStop();
        pthread_mutex_unlock(&lock);
        return -10;
    }
    opus_encoder_ctl(encoder, OPUS_SET_BITRATE(bitrate));
    opus_encoder_ctl(encoder, OPUS_SET_SIGNAL(OPUS_SIGNAL_VOICE));
    opus_encoder_ctl(encoder, OPUS_SET_INBAND_FEC(1));
    opus_encoder_ctl(encoder, OPUS_SET_PACKET_LOSS_PERC(lossPercent));
    // Voice at these rates sounds the same at a medium complexity, for less CPU
    opus_encoder_ctl(encoder, OPUS_SET_COMPLEXITY(5));

    lastGeneration = lastGeneration >= 0x7FFFFFFF ? 1 : lastGeneration + 1;
    generation = lastGeneration;
    result = generation;
    pthread_mutex_unlock(&lock);
    __android_log_print(ANDROID_LOG_INFO, TAG, "Microphone encoder open: %d b/s, loss %d%%", bitrate, lossPercent);
    return result;
}

// The microphone was muted and comes back: start the encoder from silence, not from the last
// frame before the pause.
JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicResetEncoder(JNIEnv* env, jclass clazz, jint gen) {
    pthread_mutex_lock(&lock);
    if (gen != 0 && gen == generation && encoder != NULL) {
        opus_encoder_ctl(encoder, OPUS_RESET_STATE);
    }
    pthread_mutex_unlock(&lock);
}

// Encodes one frame of 16-bit mono PCM from a direct buffer and sends it. Returns the Opus
// packet's size, or a negative error (-1 when the stream of this generation is closed).
JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicEncodeAndSend(JNIEnv* env, jclass clazz, jint gen,
                                                               jobject pcmBuffer, jint samples) {
    const opus_int16* pcm = (const opus_int16*)(*env)->GetDirectBufferAddress(env, pcmBuffer);
    int length;
    int err;

    if (pcm == NULL) {
        return -2;
    }
    pthread_mutex_lock(&lock);
    if (gen == 0 || gen != generation || encoder == NULL) {
        pthread_mutex_unlock(&lock);
        return -1;
    }
    length = opus_encode(encoder, pcm, samples, packet, sizeof(packet));
    if (length < 0) {
        pthread_mutex_unlock(&lock);
        return -3;
    }
    err = LiClueMicSendOpus(packet, length);
    pthread_mutex_unlock(&lock);
    return err == 0 ? length : err - 10;
}

// Closes the stream if it is still this generation's; a stale generation changes nothing.
JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicClose(JNIEnv* env, jclass clazz, jint gen) {
    pthread_mutex_lock(&lock);
    if (gen != 0 && gen == generation) {
        closeLocked();
    }
    pthread_mutex_unlock(&lock);
}
