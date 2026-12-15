// CLUE: host feedback for controllers that upstream's callbacks.c does not pass to Java,
// see clue_controller_feedback.c
#pragma once

#include <jni.h>
#include <stdint.h>

// Looks up the Java callbacks and makes the arrays they reuse. Call from MoonBridge.init.
void clueControllerFeedbackInit(JNIEnv* env, jclass bridgeClass);

// moonlight-common-c's setAdaptiveTriggers callback (control message 0x5503)
void clueBridgeSetAdaptiveTriggers(uint16_t controllerNumber, uint8_t eventFlags, uint8_t typeLeft,
                                   uint8_t typeRight, uint8_t* left, uint8_t* right);
