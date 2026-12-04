package com.clue.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.clue.trace.FrameTrace;

import org.junit.Test;

public class FrameMeterStatsTest {
    private static final long VSYNC = 8_333_333L; // 120 Hz

    /** Adds a frame received at t, decoded in 2 ms and presented at {@code presentNs}. */
    private static void frame(FrameTrace ft, int n, long presentNs) {
        long completeUs = (presentNs - 6_000_000L) / 1000;
        ft.onReceived(n, completeUs - 1500, completeUs, 35); // 1.5 ms net, host 3.5 ms
        ft.onDecodeInput(n, n, completeUs * 1000 + 500_000);
        ft.onDecodeOutput(n, completeUs * 1000 + 2_500_000);
        if (presentNs > 0) {
            ft.onPresented(n, presentNs);
        }
    }

    @Test
    public void steadyCadence() {
        FrameTrace ft = new FrameTrace(4096);
        for (int i = 1; i <= 600; i++) {
            frame(ft, i, 1_000_000_000L + i * VSYNC);
        }
        FrameMeterStats s = new FrameMeterStats(2048);
        s.compute(ft);
        assertTrue(s.hasData());
        assertEquals(120f, s.fps(), 0.5f);
        assertEquals(8.33f, s.avgFrameMs(), 0.01f);
        assertEquals(120f, s.low1Fps(), 0.5f);
        assertEquals(120f, s.low01Fps(), 0.5f);
        assertEquals(1.5f, s.netMs(), 0.01f);
        assertEquals(2.0f, s.decodeMs(), 0.01f);
        assertEquals(3.5f, s.hostMs(), 0.01f);
        assertEquals(6.0f, s.toPresentMs(), 0.01f);
        assertEquals(FrameMeterStats.SPARK_POINTS, s.sparkCount());
        assertEquals(8.33f, s.spark(FrameMeterStats.SPARK_POINTS - 1), 0.01f);
    }

    @Test
    public void repeatsShowInLowsAndSparkline() {
        FrameTrace ft = new FrameTrace(4096);
        long t = 1_000_000_000L;
        for (int i = 1; i <= 1000; i++) {
            t += (i % 100 == 0) ? 2 * VSYNC : VSYNC; // one repeat every 100 frames
            frame(ft, i, t);
        }
        FrameMeterStats s = new FrameMeterStats(2048);
        s.compute(ft);
        // 1% of intervals are double: the 1% low is 60 fps, the median stays at 120
        assertEquals(60f, s.low1Fps(), 0.5f);
        assertEquals(60f, s.low01Fps(), 0.5f);
        // the newest frame (1000) followed a repeat
        assertEquals(16.67f, s.spark(s.sparkCount() - 1), 0.01f);
    }

    @Test
    public void unpresentedFramesAreNotStalls() {
        FrameTrace ft = new FrameTrace(4096);
        for (int i = 1; i <= 300; i++) {
            frame(ft, i, i % 10 == 0 ? 0 : 1_000_000_000L + i * VSYNC);
        }
        FrameMeterStats s = new FrameMeterStats(2048);
        s.compute(ft);
        // Each skipped frame leaves a 2-vsync gap between the presented neighbours
        assertEquals(60f, s.low1Fps(), 0.5f);
        assertEquals(108f, s.fps(), 1.5f);
    }

    @Test
    public void emptyTrace() {
        FrameMeterStats s = new FrameMeterStats(256);
        s.compute(new FrameTrace(256));
        assertFalse(s.hasData());
        assertEquals(0f, s.fps(), 0f);
        assertEquals(0, s.sparkCount());
    }

    @Test
    public void copyCarriesEverything() {
        FrameTrace ft = new FrameTrace(1024);
        for (int i = 1; i <= 200; i++) {
            frame(ft, i, 1_000_000_000L + i * VSYNC);
        }
        FrameMeterStats a = new FrameMeterStats(1024);
        FrameMeterStats b = new FrameMeterStats(1);
        a.compute(ft);
        a.copyTo(b);
        assertEquals(a.fps(), b.fps(), 0f);
        assertEquals(a.low1Fps(), b.low1Fps(), 0f);
        assertEquals(a.toPresentMs(), b.toPresentMs(), 0f);
        assertEquals(a.sparkCount(), b.sparkCount());
        assertEquals(a.spark(5), b.spark(5), 0f);
    }

    @Test
    public void formatsWithoutAllocating() {
        char[] buf = new char[16];
        assertEquals("119.9", new String(buf, 0, FrameMeterView.Fmt.fixed(buf, 119.94f, 1)));
        assertEquals("0.0", new String(buf, 0, FrameMeterView.Fmt.fixed(buf, 0.04f, 1)));
        assertEquals("8.3", new String(buf, 0, FrameMeterView.Fmt.fixed(buf, 8.333f, 1)));
        assertEquals("60.0", new String(buf, 0, FrameMeterView.Fmt.fixed(buf, 59.96f, 1)));
        assertEquals("165", new String(buf, 0, FrameMeterView.Fmt.fixed(buf, 165f, 0)));
        assertEquals("-1.25", new String(buf, 0, FrameMeterView.Fmt.fixed(buf, -1.25f, 2)));
    }
}
