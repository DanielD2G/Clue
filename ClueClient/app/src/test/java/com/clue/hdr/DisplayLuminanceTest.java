package com.clue.hdr;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DisplayLuminanceTest {
    private static long u32(byte[] b, int at) {
        return (b[at] & 0xFFL) | (b[at + 1] & 0xFFL) << 8 | (b[at + 2] & 0xFFL) << 16 | (b[at + 3] & 0xFFL) << 24;
    }

    @Test
    public void encodesTheDocumentedLayout() {
        byte[] b = DisplayLuminance.encode(true, 1000f, 400f, 0.0005f);
        assertEquals(DisplayLuminance.LENGTH, b.length);
        assertEquals(1, b[0]);
        assertEquals(DisplayLuminance.FLAG_HDR, b[1]);
        assertEquals(0, b[2]);
        assertEquals(0, b[3]);
        assertEquals(100_000, u32(b, 4)); // 1000 nits in hundredths
        assertEquals(40_000, u32(b, 8));
        assertEquals(5, u32(b, 12)); // 0.0005 nits in ten-thousandths
    }

    @Test
    public void valuesTheHostWouldRejectGoAsUnknown() {
        byte[] b = DisplayLuminance.encode(false, 20_000f, 30_000f, 2f);
        assertEquals(0, b[1]);
        assertEquals(0, u32(b, 4));
        assertEquals(0, u32(b, 8));
        assertEquals(0, u32(b, 12));
        // An average above the peak is dropped, the peak kept
        b = DisplayLuminance.encode(false, 500f, 600f, 0f);
        assertEquals(50_000, u32(b, 4));
        assertEquals(0, u32(b, 8));
        // Unknown values (Android reports 0 or less)
        b = DisplayLuminance.encode(false, 0f, -1f, -1f);
        assertEquals(0, u32(b, 4));
        assertEquals(0, u32(b, 8));
        assertEquals(0, u32(b, 12));
    }
}
