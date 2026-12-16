package com.clue.settings;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

public class SettingsKeysTest {
    @Test
    public void xYAndStartAreUsedUp() {
        assertTrue(SettingsKeys.unused(KeyEvent.KEYCODE_BUTTON_X));
        assertTrue(SettingsKeys.unused(KeyEvent.KEYCODE_BUTTON_Y));
        assertTrue(SettingsKeys.unused(KeyEvent.KEYCODE_BUTTON_START));
        assertFalse(SettingsKeys.unused(KeyEvent.KEYCODE_BUTTON_A));
        assertFalse(SettingsKeys.unused(KeyEvent.KEYCODE_BUTTON_B));
        assertFalse(SettingsKeys.unused(KeyEvent.KEYCODE_BUTTON_L1));
    }

    @Test
    public void theDpadAndABringTheFocusBack() {
        assertTrue(SettingsKeys.bringsFocusBack(KeyEvent.KEYCODE_DPAD_DOWN));
        assertTrue(SettingsKeys.bringsFocusBack(KeyEvent.KEYCODE_DPAD_LEFT));
        assertTrue(SettingsKeys.bringsFocusBack(KeyEvent.KEYCODE_DPAD_CENTER));
        assertTrue(SettingsKeys.bringsFocusBack(KeyEvent.KEYCODE_BUTTON_A));
        assertTrue(SettingsKeys.bringsFocusBack(KeyEvent.KEYCODE_ENTER));
        // B still goes back, and LB/RB still change tabs
        assertFalse(SettingsKeys.bringsFocusBack(KeyEvent.KEYCODE_BUTTON_B));
        assertFalse(SettingsKeys.bringsFocusBack(KeyEvent.KEYCODE_BUTTON_L1));
    }

}
