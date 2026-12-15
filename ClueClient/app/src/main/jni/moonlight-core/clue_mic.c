// CLUE: the client microphone's Opus encoder and its JNI entry points (com.clue.audio.Microphone).
//
// The microphone thread calls clueMicOpen, then clueMicEncodeAndSend once per captured frame,
// then clueMicClose, all on that one thread. Nothing here runs on a hot path (network receive,
// decode, presentation, audio playback or input), and nothing allocates per packet: the encoder
// and the packet buffer are made once in clueMicOpen, the PCM comes in a direct buffer that the
// thread reuses, and moonlight-common-c encrypts and sends from static buffers.
#include <jni.h>
#include <stdbool.h>
#include <stdint.h>

#include <android/log.h>
#include <opus.h>

#include "ClueMicWire.h"
#include "ClueMicrophone.h"

#define TAG "ClueMic"

static OpusEncoder* encoder;
static unsigned char packet[CLUE_MIC_MAX_OPUS_BYTES];

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicSetRequested(JNIEnv* env, jclass clazz, jboolean requested) {
    LiClueMicSetRequested(requested);
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicNegotiated(JNIEnv* env, jclass clazz) {
    return LiClueMicNegotiated();
}

// Opens the stream's socket and a mono 48 kHz VOIP encoder with in-band FEC, as the host's
// documentation asks. Returns 0 or a negative error.
JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicOpen(JNIEnv* env, jclass clazz, jint bitrate, jint lossPercent) {
    int err;

    if (encoder != NULL) {
        return 0;
    }
    err = LiClueMicStart();
    if (err != 0) {
        return err;
    }
    encoder = opus_encoder_create(48000, 1, OPUS_APPLICATION_VOIP, &err);
    if (encoder == NULL || err != OPUS_OK) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "opus_encoder_create failed: %d", err);
        encoder = NULL;
        LiClueMicStop();
        return -10;
    }
    opus_encoder_ctl(encoder, OPUS_SET_BITRATE(bitrate));
    opus_encoder_ctl(encoder, OPUS_SET_SIGNAL(OPUS_SIGNAL_VOICE));
    opus_encoder_ctl(encoder, OPUS_SET_INBAND_FEC(1));
    opus_encoder_ctl(encoder, OPUS_SET_PACKET_LOSS_PERC(lossPercent));
    // Voice at these rates sounds the same at a medium complexity, for less CPU
    opus_encoder_ctl(encoder, OPUS_SET_COMPLEXITY(5));
    __android_log_print(ANDROID_LOG_INFO, TAG, "Microphone encoder open: %d b/s, loss %d%%", bitrate, lossPercent);
    return 0;
}

// The microphone was muted and comes back: start the encoder from silence, not from the last
// frame before the pause.
JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicResetEncoder(JNIEnv* env, jclass clazz) {
    if (encoder != NULL) {
        opus_encoder_ctl(encoder, OPUS_RESET_STATE);
    }
}

// Encodes one frame of 16-bit mono PCM from a direct buffer and sends it. Returns the Opus
// packet's size, or a negative error.
JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicEncodeAndSend(JNIEnv* env, jclass clazz, jobject pcmBuffer, jint samples) {
    const opus_int16* pcm;
    int length;
    int err;

    if (encoder == NULL) {
        return -1;
    }
    pcm = (const opus_int16*)(*env)->GetDirectBufferAddress(env, pcmBuffer);
    if (pcm == NULL) {
        return -2;
    }
    length = opus_encode(encoder, pcm, samples, packet, sizeof(packet));
    if (length < 0) {
        return -3;
    }
    err = LiClueMicSendOpus(packet, length);
    return err == 0 ? length : err - 10;
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_clueMicClose(JNIEnv* env, jclass clazz) {
    LiClueMicStop();
    if (encoder != NULL) {
        opus_encoder_destroy(encoder);
        encoder = NULL;
    }
}
