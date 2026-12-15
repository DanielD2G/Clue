// CLUE: host feedback for controllers that upstream's callbacks.c does not pass to Java.
//
// Adaptive triggers (control message 0x5503): moonlight-common-c parses the message on the
// control stream's receive thread and calls back on its async callback thread. Here that callback
// hands the two ten-byte effects to MoonBridge.bridgeClSetAdaptiveTriggers in two arrays made once
// at init, so nothing is allocated per message. Only the one callback thread calls this, so the
// arrays are never written by two threads at once; the Java side copies them before it returns.
#include "clue_controller_feedback.h"

#include <Limelight.h>

JNIEnv* GetThreadEnv(void); // callbacks.c

static jclass BridgeClass;
static jmethodID BridgeClSetAdaptiveTriggersMethod;
static jbyteArray TriggerLeft;
static jbyteArray TriggerRight;

void clueControllerFeedbackInit(JNIEnv* env, jclass bridgeClass) {
    jbyteArray array;

    BridgeClass = (*env)->NewGlobalRef(env, bridgeClass);
    BridgeClSetAdaptiveTriggersMethod = (*env)->GetStaticMethodID(env, bridgeClass,
            "bridgeClSetAdaptiveTriggers", "(SBBB[B[B)V");

    array = (*env)->NewByteArray(env, DS_EFFECT_PAYLOAD_SIZE);
    TriggerLeft = (*env)->NewGlobalRef(env, array);
    (*env)->DeleteLocalRef(env, array);
    array = (*env)->NewByteArray(env, DS_EFFECT_PAYLOAD_SIZE);
    TriggerRight = (*env)->NewGlobalRef(env, array);
    (*env)->DeleteLocalRef(env, array);
}

void clueBridgeSetAdaptiveTriggers(uint16_t controllerNumber, uint8_t eventFlags, uint8_t typeLeft,
                                   uint8_t typeRight, uint8_t* left, uint8_t* right) {
    JNIEnv* env = GetThreadEnv();

    if (BridgeClSetAdaptiveTriggersMethod == NULL || TriggerLeft == NULL || TriggerRight == NULL) {
        return;
    }

    (*env)->SetByteArrayRegion(env, TriggerLeft, 0, DS_EFFECT_PAYLOAD_SIZE, (const jbyte*)left);
    (*env)->SetByteArrayRegion(env, TriggerRight, 0, DS_EFFECT_PAYLOAD_SIZE, (const jbyte*)right);
    // The casts keep CheckJNI happy with values above 127, as upstream's LED callback does
    (*env)->CallStaticVoidMethod(env, BridgeClass, BridgeClSetAdaptiveTriggersMethod,
                                 (jshort)controllerNumber, (jbyte)eventFlags, (jbyte)typeLeft,
                                 (jbyte)typeRight, TriggerLeft, TriggerRight);
    if ((*env)->ExceptionCheck(env)) {
        // We will crash here, like upstream's callbacks
        JavaVM* vm;
        if ((*env)->GetJavaVM(env, &vm) == JNI_OK) {
            (*vm)->DetachCurrentThread(vm);
        }
    }
}
