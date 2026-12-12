// CLUE: keep the pinned moonlight-common-c tree intact. The AV1 depacketizer
// transports opaque whole frames and preserves their exact length.
#include <jni.h>
#include <stdatomic.h>
#define getSdpPayloadForStreamConfig stockSdpPayload
#include "moonlight-common-c/src/SdpGenerator.c"
#undef getSdpPayloadForStreamConfig

static atomic_bool requestVbc2;

JNIEXPORT void JNICALL Java_com_clue_video_VibeRenderer_request(JNIEnv* env, jclass type, jboolean enabled) {
    (void)env;
    (void)type;
    atomic_store(&requestVbc2, enabled == JNI_TRUE);
}

char* getSdpPayloadForStreamConfig(int version, int* length) {
    char* stock = stockSdpPayload(version, length);
    if (!stock || !atomic_load(&requestVbc2)) return stock;
    if (NegotiatedVideoFormat != VIDEO_FORMAT_AV1_MAIN8) {
        free(stock);
        return NULL;
    }
    static const char attribute[] = "a=x-clue-vbc2:1\r\n";
    // Insert with the other attributes, before the stock timing/media tail.
    char* tail = strstr(stock, "t=0 0\r\nm=video ");
    if (!tail) {
        free(stock);
        return NULL;
    }
    size_t offset = (size_t)(tail - stock);
    size_t extra = sizeof(attribute) - 1;
    char* result = realloc(stock, (size_t)*length + extra + 1);
    if (!result) {
        free(stock);
        return NULL;
    }
    memmove(result + offset + extra, result + offset, (size_t)*length - offset + 1);
    memcpy(result + offset, attribute, extra);
    *length += (int)extra;
    return result;
}
