package com.limelight.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.nvstream.http.NvApp;

import org.junit.Test;

// CLUE: the launch modes are told apart from apps by ClueHost's fixed IDs (src/launch_modes.h there).
public class LaunchModesTest {
    @Test
    public void theFourModesAreKnownByTheirHostIds() {
        assertTrue(LaunchModes.isModeId(2147483620));  // Desktop
        assertTrue(LaunchModes.isModeId(2147483621));  // Second screen
        assertTrue(LaunchModes.isModeId(2147483622));  // Mirror
        assertTrue(LaunchModes.isModeId(2147483623));  // Xbox mode
    }

    @Test
    public void theIdsAroundThemAreApps() {
        assertFalse(LaunchModes.isModeId(2147483619));
        assertFalse(LaunchModes.isModeId(2147483624));
        assertFalse(LaunchModes.isModeId(0));
        assertFalse(LaunchModes.isModeId(1));
    }

    @Test
    public void anAppIsAModeWhenItCarriesAModeId() {
        NvApp xbox = new NvApp("Xbox mode", LaunchModes.XBOX_ID, false);
        NvApp game = new NvApp("Game", 12345, false);
        assertTrue(LaunchModes.isMode(xbox));
        assertFalse(LaunchModes.isMode(game));
    }
}
