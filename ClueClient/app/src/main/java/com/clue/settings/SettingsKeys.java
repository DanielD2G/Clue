package com.clue.settings;

import android.view.KeyEvent;

/**
 * How the Settings screen treats a few keys before the normal focus handling ({@link
 * ClueSettingsPage#dispatchKey}). Plain Java over key codes, so the rules are JUnit-tested.
 */
final class SettingsKeys {
    private SettingsKeys() {
    }

    /**
     * X, Y and Start: the legend never gives them a meaning here, so they are used up. Android's
     * fallbacks would otherwise turn X into a select (it toggled or opened the focused row) and Y
     * into Back (it left the rows or Settings).
     */
    static boolean unused(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_BUTTON_X || keyCode == KeyEvent.KEYCODE_BUTTON_Y
                || keyCode == KeyEvent.KEYCODE_BUTTON_START;
    }

    /**
     * The keys that, after a touch left nothing focused, only bring the focus back (to the current
     * section) instead of moving it or selecting: the D-pad, its centre, Enter and A.
     */
    static boolean bringsFocusBack(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                return true;
            default:
                return false;
        }
    }

    /**
     * Whether Left on a slider row goes back to the section list, as it does from other rows: a
     * fresh press with the slider at its minimum, or on a slider that is turned off. Held Left
     * stops at the minimum.
     */
    static boolean sliderLeftLeaves(int value, int min, boolean enabled, int repeatCount) {
        return repeatCount == 0 && (!enabled || value <= min);
    }
}
