/*
 * Translated from Rubylight's Nightjar client,
 * client/app/src/main/java/com/limelight/GameHostTextInput.java (currentKeyboardLayout),
 * https://github.com/RamazanKara/Rubylight
 * Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
 * Modified for Clue: only with a hardware keyboard attached, and no fallback to the input
 * method's own language, which describes the on-screen keyboard rather than the hardware one.
 */
package com.clue.input;

import android.content.Context;
import android.icu.util.ULocale;
import android.os.Build;
import android.view.InputDevice;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;

/**
 * The layout of the hardware keyboard attached to this device, as the BCP 47 tag Clue reports to
 * a host that takes it (0x553E), or null.
 *
 * <p>Apps cannot read the layout the user picked for a hardware keyboard. From Android 14 the
 * input method says which layout it expects on physical keyboards
 * ({@link InputMethodSubtype#getPhysicalKeyboardHintLanguageTag}); that is the source here.
 * Before Android 14, without a hardware keyboard, or when the input method gives no hint, there
 * is no report and the host keeps its own layout, as today.
 */
public final class KeyboardLayoutTag {
    private KeyboardLayoutTag() {}

    /** Any thread. The tag to report, or null. */
    public static String current(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return null;
        }
        // Only with an enabled hardware keyboard with letters attached
        boolean hardwareKeyboard = false;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device != null && !device.isVirtual() && device.isEnabled()
                    && device.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC) {
                hardwareKeyboard = true;
                break;
            }
        }
        if (!hardwareKeyboard) {
            return null;
        }
        InputMethodManager inputManager = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        InputMethodSubtype subtype = inputManager != null ? inputManager.getCurrentInputMethodSubtype() : null;
        ULocale hint = subtype != null ? subtype.getPhysicalKeyboardHintLanguageTag() : null;
        return hint != null ? KeyboardLayoutReport.normalize(hint.toLanguageTag()) : null;
    }
}
