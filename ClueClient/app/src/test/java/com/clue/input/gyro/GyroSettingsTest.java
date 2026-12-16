package com.clue.input.gyro;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.clue.testing.FakePrefs;

import org.junit.Test;

public class GyroSettingsTest {
    @Test
    public void aimsWithTheRightStickByDefault() {
        assertFalse(GyroSettings.from(new FakePrefs()).mouse);
        assertFalse(new GyroSettings().mouse);
    }

    @Test
    public void mouseOnlyWhenChosen() {
        FakePrefs p = new FakePrefs();
        p.putString(GyroSettings.KEY_OUTPUT, GyroSettings.OUTPUT_MOUSE);
        assertTrue(GyroSettings.from(p).mouse);
        p.putString(GyroSettings.KEY_OUTPUT, GyroSettings.OUTPUT_STICK);
        assertFalse(GyroSettings.from(p).mouse);
    }
}
