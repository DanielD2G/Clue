package com.clue.menu;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UsbStartComboTest {
    private static final int LONG_PRESS_MS = 750; // ControllerHandler.START_DOWN_TIME_MOUSE_MODE_MS

    @Test
    public void tapThenHoldOpensTheMenu() {
        UsbStartCombo c = new UsbStartCombo();
        c.down(10_000);
        assertFalse(c.up(10_080, LONG_PRESS_MS)); // the tap
        c.down(10_200);                            // 120 ms later
        assertTrue(c.up(11_000, LONG_PRESS_MS));   // held 800 ms
    }

    @Test
    public void holdWithoutATapDoesNot() {
        UsbStartCombo c = new UsbStartCombo();
        c.down(10_000);
        assertFalse(c.up(11_000, LONG_PRESS_MS));
    }

    @Test
    public void lateSecondPressDoesNot() {
        UsbStartCombo c = new UsbStartCombo();
        c.down(10_000);
        c.up(10_080, LONG_PRESS_MS);
        c.down(10_281); // 201 ms after the tap
        assertFalse(c.up(11_100, LONG_PRESS_MS));
    }

    @Test
    public void doubleTapDoesNot() {
        UsbStartCombo c = new UsbStartCombo();
        c.down(10_000);
        c.up(10_080, LONG_PRESS_MS);
        c.down(10_150);
        assertFalse(c.up(10_230, LONG_PRESS_MS));
    }

    @Test
    public void theComboIsUsedOnce() {
        UsbStartCombo c = new UsbStartCombo();
        c.down(10_000);
        c.up(10_080, LONG_PRESS_MS);
        c.down(10_200);
        assertTrue(c.up(11_000, LONG_PRESS_MS));
        // Another long hold right after doesn't open it again without a new tap
        c.down(11_500);
        assertFalse(c.up(12_400, LONG_PRESS_MS));
    }
}
