/*
 * Translated from Rubylight's Nightjar client, client/protocol/core/src/phase_lock.rs
 * (SlackWindow, report_over, circular_mean, wrap_half, PhaseLock::target_ns) and
 * client/protocol/android/src/extras.rs (PhaseLockReports),
 * https://github.com/RamazanKara/Rubylight
 * Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
 * Modified for Clue: translated from Rust to Java, the report kept in fields instead of a
 * struct, and the half-second cadence folded into the same class.
 */
package com.clue.video;

import java.util.Arrays;

/**
 * Collects each shown frame's slack (time from the frame being ready to the next latch deadline)
 * and every half second summarises it into Rubylight's phase lock report, control message 0x5530:
 * frames, the display period, the 10th percentile of slack ("lead") and the 10th-to-90th
 * percentile spread, after centring the samples on their circular mean so a cluster that straddles
 * the latch stays together.
 *
 * Renderer thread only. Nothing allocates after construction.
 */
public final class SlackWindow {
    /** Enough for half a second at 500 fps; later frames in a full window are dropped. */
    public static final int CAPACITY = 256;
    public static final long REPORT_INTERVAL_MS = 500;
    public static final int MIN_FRAMES = 10;
    /** Rubylight control message type of the report, client to host. */
    public static final int MESSAGE_TYPE = 0x5530;
    public static final int REPORT_BYTES = 16;
    static final byte REPORT_VERSION = 1;
    /** Rubylight's host margin, PhaseLock::DEFAULT_MARGIN_NS. */
    static final long HOST_MARGIN_NS = 1_500_000L;

    private final long[] samples = new long[CAPACITY];
    private final long[] sorted = new long[CAPACITY];
    private int count;
    private long periodNs;
    private long lastReportMs;

    // The last report, valid after report() or offer() returned true
    public int frames;
    public long reportPeriodNs;
    public long leadNs;
    public long spreadNs;

    /** Records one frame. A refresh-rate change drops the earlier samples. */
    public void push(long slackNs, long periodNs) {
        if (periodNs <= 0) {
            return;
        }
        if (periodNs != this.periodNs) {
            count = 0;
            this.periodNs = periodNs;
        }
        if (count < CAPACITY) {
            samples[count++] = Math.floorMod(slackNs, periodNs);
        }
    }

    public int size() {
        return count;
    }

    /**
     * Records one frame and, once half a second has passed since the last report, summarises the
     * window. Returns true when a report is ready in the public fields.
     */
    public boolean offer(long slackNs, long periodNs, long nowMs) {
        if (lastReportMs == 0) {
            lastReportMs = nowMs;
        }
        push(slackNs, periodNs);
        if (nowMs - lastReportMs < REPORT_INTERVAL_MS) {
            return false;
        }
        long elapsedNs = Math.min(nowMs - lastReportMs, 0xFFFFFFFFL) * 1_000_000L;
        lastReportMs = nowMs;
        return reportOver(MIN_FRAMES, elapsedNs);
    }

    /**
     * Writes the last report in its 16-byte little-endian wire form: version 1, reserved, u16
     * frames, u32 period, i32 lead, u32 spread.
     */
    public void encode(byte[] out) {
        out[0] = REPORT_VERSION;
        out[1] = 0;
        putLe(out, 2, frames, 2);
        putLe(out, 4, reportPeriodNs, 4);
        putLe(out, 8, leadNs, 4);
        putLe(out, 12, spreadNs, 4);
    }

    private static void putLe(byte[] out, int at, long value, int bytes) {
        for (int i = 0; i < bytes; i++) {
            out[at + i] = (byte) (value >>> (8 * i));
        }
    }

    /** Forgets everything, as at a new stream. */
    public void reset() {
        count = 0;
        periodNs = 0;
        lastReportMs = 0;
    }

    /**
     * {@link #report} for a window that took elapsedNs (zero or less: unknown). When the stream had
     * a frame for 90% or more of the refreshes, a frame that misses its latch costs a shown frame,
     * so the early edge is reported lower by a quarter of the spread (within the room that keeps
     * the cluster inside half a refresh), and the host keeps it further from the latch.
     */
    boolean reportOver(int minFrames, long elapsedNs) {
        long windowFrames = count;
        long period = periodNs;
        if (!report(minFrames)) {
            return false;
        }
        if (elapsedNs > 0 && windowFrames * period * 10 >= elapsedNs * 9) {
            long target = targetNs(HOST_MARGIN_NS, spreadNs, period);
            long room = Math.max(0, period / 2 - spreadNs - target);
            leadNs = wrapHalf(leadNs - Math.min(spreadNs / 4, room), period);
        }
        return true;
    }

    /** Summarises and clears the window; needs at least minFrames frames. */
    boolean report(int minFrames) {
        int n = count;
        count = 0;
        if (n < Math.max(1, minFrames)) {
            return false;
        }
        long period = periodNs;
        long centre = circularMean(n, period);
        for (int i = 0; i < n; i++) {
            samples[i] = wrapHalf(samples[i] - centre, period);
        }
        Arrays.sort(samples, 0, n);
        long low = samples[(n - 1) * 10 / 100];
        long high = samples[(n - 1) * 90 / 100];
        frames = Math.min(n, 0xFFFF);
        reportPeriodNs = Math.max(0, Math.min(period, 0xFFFFFFFFL));
        leadNs = wrapHalf(centre + low, period);
        spreadNs = Math.max(0, Math.min(high - low, 0xFFFFFFFFL));
        return true;
    }

    /** The host's target for the early edge: its margin or a quarter of the spread, at most a third of a refresh. */
    static long targetNs(long marginNs, long spreadNs, long periodNs) {
        return Math.min(Math.max(marginNs, spreadNs / 4), periodNs / 3);
    }

    /** Wraps value into (-period / 2, period / 2]. */
    static long wrapHalf(long value, long period) {
        long wrapped = Math.floorMod(value, period);
        if (wrapped > period / 2) {
            wrapped -= period;
        }
        return wrapped;
    }

    /**
     * Circular mean of the first n samples in [0, period) without trigonometry: the mean after
     * rotating them so the largest gap between neighbours sits at the wrap.
     */
    private long circularMean(int n, long period) {
        System.arraycopy(samples, 0, sorted, 0, n);
        Arrays.sort(sorted, 0, n);
        int start = 0;
        long widest = sorted[0] + period - sorted[n - 1];
        for (int i = 1; i < n; i++) {
            long gap = sorted[i] - sorted[i - 1];
            if (gap > widest) {
                widest = gap;
                start = i;
            }
        }
        long origin = sorted[start];
        long total = 0;
        for (int i = 0; i < n; i++) {
            total += Math.floorMod(sorted[i] - origin, period);
        }
        return Math.floorMod(origin + total / n, period);
    }
}
