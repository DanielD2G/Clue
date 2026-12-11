package com.limelight.ui;

import static org.junit.Assert.assertEquals;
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

    @Test
    public void anAppIsAModeWhenItCarriesAModeUuid() {
        // Rubylight: its own hashed ID, the mode marked by UUID (any letter case)
        NvApp desktop = new NvApp("Desktop", 1511956749, false);
        desktop.setUuid("7FFFFFE4-0000-4000-8000-00000000C1E0");
        NvApp mirror = new NvApp("Mirror", 99, false);
        mirror.setUuid(LaunchModes.MIRROR_UUID);
        assertEquals(LaunchModes.DESKTOP_ID, LaunchModes.modeOf(desktop));
        assertEquals(LaunchModes.MIRROR_ID, LaunchModes.modeOf(mirror));
        assertEquals(LaunchModes.SECOND_SCREEN_ID, LaunchModes.modeOfUuid(LaunchModes.SECOND_SCREEN_UUID));
        assertEquals(LaunchModes.XBOX_ID, LaunchModes.modeOfUuid(LaunchModes.XBOX_UUID));
    }

    @Test
    public void otherUuidsAreGames() {
        NvApp game = new NvApp("Game", 12345, false);
        game.setUuid("30f6960b-8b2e-4f0a-acd7-99a607af5680");
        assertEquals(0, LaunchModes.modeOf(game));
        assertEquals(0, LaunchModes.modeOfUuid(""));
        assertEquals(0, LaunchModes.modeOfUuid(null));
        assertEquals(0, LaunchModes.modeOfUuid("7fffffe8-0000-4000-8000-00000000c1e0"));
    }
}
