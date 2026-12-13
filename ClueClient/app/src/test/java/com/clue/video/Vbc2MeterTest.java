package com.clue.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.clue.trace.FrameTrace;
import com.clue.ui.FrameMeterStats;
import com.limelight.binding.video.PerfOverlayListener;

import org.junit.Test;

public class Vbc2MeterTest implements PerfOverlayListener {
    private int reports, format;
    private float loss, fps, decodeMs, hostMs;

    @Override
    public void onPerfNumbers(float lossPct, float fps, float decodeMs, float hostLatencyMs, int videoFormat) {
        this.reports++;
        this.loss = lossPct;
        this.fps = fps;
        this.decodeMs = decodeMs;
        this.hostMs = hostLatencyMs;
        this.format = videoFormat;
    }

    @Test
    public void completedDrawsFeedTraceAndMeterWithIndependentTimestamps() {
        Vbc2Meter meter = new Vbc2Meter(this);
        Vbc2Meter.Frame frame = new Vbc2Meter.Frame();
        FrameTrace trace = new FrameTrace(256);
        for (int i = 0; i <= 165; ++i) {
            long in = 1_000_000_000L + i * 1_000_000_000L / 165;
            int lost = i == 0 ? 0 : 1;
            frame.set(i + lost, in / 1000 - 1200, in / 1000 - 200, 0, 15, lost);
            meter.presented(trace, frame, in, in + 700_000, in + 900_000, in + 1_000_000);
        }
        FrameMeterStats stats = new FrameMeterStats(256);
        stats.compute(trace);
        assertTrue(stats.hasData());
        assertEquals(0, trace.ptsMisses());
        trace.forEachRecent(1, (n, first, complete, host, input, output, release, target, posted) -> {
            assertEquals(200_000, release - output);
            assertEquals(100_000, posted - release);
        });
        assertEquals(165, stats.fps(), 0.001);
        assertEquals(0.7, stats.decodeMs(), 0.001);
        assertEquals(1.0, stats.netMs(), 0.001);
        assertEquals(1.5, stats.hostMs(), 0.001);
        assertEquals(1.2, stats.toPresentMs(), 0.001);
        assertEquals(2, reports);
        assertEquals(FORMAT_VBC2, format);
        assertEquals(165, fps, 0.001);
        assertEquals(100f / 166, loss, 0.001);
        assertEquals(0.7, decodeMs, 0.001);
        assertEquals(1.5, hostMs, 0.001);
    }

    @Test
    public void fallbackCountsOnlyFinishedDrawsAndResetsEachWindow() {
        Vbc2Meter meter = new Vbc2Meter(this);
        Vbc2Meter.Frame frame = new Vbc2Meter.Frame();
        frame.set(10, 0, 0, 0, 0, 0);
        meter.presented(null, frame, 10, 20, 25, 30);
        assertEquals(FORMAT_VBC2, format);
        assertEquals(0, fps, 0);
        // An unrendered record between successful draws must not inflate FPS.
        frame.set(12, 0, 0, 0, 0, 1);
        meter.presented(null, frame, 1_000_000_010L, 1_000_000_020L, 1_000_000_025L, 1_000_000_030L);
        assertEquals(1, fps, 0.001);
        assertEquals(50, loss, 0.001);
        assertEquals(0, hostMs, 0);
        for (int i = 1; i <= 2; ++i) {
            long in = 1_000_000_030L + i * 500_000_000L;
            frame.set(12 + i, 0, 0, 0, 12, 1);
            meter.presented(null, frame, in, in + 800_000, in + 850_000, in + 900_000);
        }
        assertEquals(2, fps, 0.01);
        assertEquals(0, loss, 0);
        assertEquals(0.8, decodeMs, 0.001);
        assertEquals(1.2, hostMs, 0.001);
    }
}
