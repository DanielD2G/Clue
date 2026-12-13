package com.clue.net;

import static org.junit.Assert.*;
import org.junit.Test;

public class VibeCodecTest {
    @Test public void requiresMatchingVersionTransportAndSdrBudget() {
        assertTrue(HostCapabilities.vibeCodec(3, 0x10101, 3040, 1904, 165, 300000, false));
        assertTrue(HostCapabilities.vibeCodec(3, 0x10101, 1920, 1080, 60, 50000, false));
        assertFalse(HostCapabilities.vibeCodec(2, 0x10101, 3040, 1904, 165, 300000, false));
        assertFalse(HostCapabilities.vibeCodec(1, 0x10101, 3040, 1904, 165, 300000, false));
        assertFalse(HostCapabilities.vibeCodec(3, 0x101, 3040, 1904, 165, 300000, false));
        assertFalse(HostCapabilities.vibeCodec(3, 0x10101, 3040, 1904, 165, 300000, true));
        assertTrue(HostCapabilities.vibeCodec(3, 0x10101, 2560, 1600, 120, 80000, false));
    }

    @Test public void rejectsInvalidProfilesInsteadOfReplacingPreferences() {
        int minimum = HostCapabilities.vbc2MinimumKbps(3040, 1904, 165);
        assertEquals(82987, minimum);
        assertFalse(HostCapabilities.validVbc2Profile(3040, 1904, 165, minimum-1));
        assertTrue(HostCapabilities.validVbc2Profile(3040, 1904, 165, minimum));
        assertFalse(HostCapabilities.validVbc2Profile(4096, 4096, 120, 200000));
        assertFalse(HostCapabilities.validVbc2Profile(1921, 1080, 120, 100000));
        assertFalse(HostCapabilities.validVbc2Profile(1920, 1080, 241, 100000));
        assertFalse(HostCapabilities.validVbc2Profile(1920, 1080, 60, 300001));
    }
}
