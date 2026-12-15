package com.clue.video;

import static org.junit.Assert.*;

import com.clue.chroma.FullChroma;

import org.junit.Test;

/**
 * The front-buffer input MediaCodecDecoderRenderer.setup() computes for a stream with no HDR
 * request or metadata: 10-bit or 4:4:4 means direct output. 8-bit 4:2:0 keeps the front buffer.
 */
public class FullChromaOutputTest {
    private static boolean hdrOrTenBit(int format) {
        return (format & 0x2200) != 0 || FullChroma.negotiated(format);
    }

    @Test
    public void eightBit420KeepsTheFrontBuffer() {
        for (int f : new int[] {0x0001, 0x0100, 0x1000}) {
            assertTrue(Integer.toHexString(f), FrontBufferFrames.supports(true, hdrOrTenBit(f)));
        }
    }

    @Test
    public void tenBitAnd444UseDirectOutput() {
        for (int f : new int[] {0x0200, 0x2000, FullChroma.VIDEO_FORMAT_H265_REXT8_444}) {
            assertFalse(Integer.toHexString(f), FrontBufferFrames.supports(true, hdrOrTenBit(f)));
        }
    }
}
