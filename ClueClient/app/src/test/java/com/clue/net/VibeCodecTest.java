package com.clue.net;

import static org.junit.Assert.*;
import org.junit.Test;

public class VibeCodecTest {
    @Test public void requiresMatchingVersionTransportAndSdrBudget() {
        assertTrue(HostCapabilities.vibeCodec(1, 0x10101, 3040, 1904, 165, 300000, false));
        assertFalse(HostCapabilities.vibeCodec(0, 0x10101, 3040, 1904, 165, 300000, false));
        assertFalse(HostCapabilities.vibeCodec(2, 0x10101, 3040, 1904, 165, 300000, false));
        assertFalse(HostCapabilities.vibeCodec(1, 0x101, 3040, 1904, 165, 300000, false));
        assertFalse(HostCapabilities.vibeCodec(1, 0x10101, 3040, 1904, 165, 300000, true));
        assertFalse(HostCapabilities.vibeCodec(1, 0x10101, 3040, 1904, 165, 150000, false));
        assertFalse(HostCapabilities.vibeCodec(1, 0x10101, 3040, 1904, 120, 300000, false));
        assertFalse(HostCapabilities.vibeCodec(1, 0x10101, 2560, 1600, 165, 300000, false));
    }
}
