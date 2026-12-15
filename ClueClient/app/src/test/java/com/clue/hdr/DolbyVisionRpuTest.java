package com.clue.hdr;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DolbyVisionRpuTest {
    // HEVC NAL unit headers: type in bits 1-6 of the first byte
    private static final byte[] SLICE = {0, 0, 0, 1, 0x26, 0x01, (byte) 0xAF, 0x12, 0x34, (byte) 0x80};
    private static final byte[] RPU = {0, 0, 1, 0x7C, 0x01, 0x19, 0x08, 0x09, (byte) 0x80};

    private static byte[] cat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    @Test
    public void aFrameEndingInAnRpuIsQueuedWithoutItsPadding() {
        byte[] frame = cat(SLICE, RPU, new byte[]{0, 0, 0, 0});
        assertEquals(SLICE.length + RPU.length, DolbyVisionRpu.queuedLength(frame, frame.length));
        byte[] exact = cat(SLICE, RPU);
        assertEquals(exact.length, DolbyVisionRpu.queuedLength(exact, exact.length));
    }

    @Test
    public void aFrameWithoutAnRpuIsRefused() {
        byte[] frame = cat(SLICE, new byte[]{0, 0});
        assertEquals(-1, DolbyVisionRpu.queuedLength(frame, frame.length));
        // The RPU must be the last NAL unit
        byte[] rpuFirst = cat(RPU, SLICE);
        assertEquals(-1, DolbyVisionRpu.queuedLength(rpuFirst, rpuFirst.length));
        assertEquals(-1, DolbyVisionRpu.queuedLength(new byte[0], 0));
        assertEquals(-1, DolbyVisionRpu.queuedLength(new byte[8], 8));
    }

    @Test
    public void onlyTheGivenLengthCounts() {
        byte[] buffer = cat(SLICE, RPU, SLICE);
        assertEquals(SLICE.length + RPU.length, DolbyVisionRpu.queuedLength(buffer, SLICE.length + RPU.length));
    }
}
