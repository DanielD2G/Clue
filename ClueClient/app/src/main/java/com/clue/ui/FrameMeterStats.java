package com.clue.ui;

import com.clue.trace.FrameTrace;

import java.util.Arrays;

/**
 * Numbers behind the in-stream frame meter, computed from the session's {@link FrameTrace}.
 *
 * Everything is preallocated: {@link #compute} allocates nothing, so the meter can run it a few
 * times a second on a low-priority thread. Frame time is the interval between consecutive
 * presented frames (MediaCodec's render time, which on the reference device is the vsync the
 * frame was latched on), so it shows what reached the panel, repeats included.
 */
public final class FrameMeterStats {
    /** Points in the frame-time sparkline. */
    public static final int SPARK_POINTS = 120;

    private final int window;
    private final long[] intervals;
    private final long[] sorted;
    private final long[] net;
    private final long[] decode;
    private final long[] toPresent;
    private final long[] hostLatency;
    private int nIntervals, nNet, nDecode, nToPresent, nHost;
    private long lastPresentNs;
    private long newestPresentNs;

    // Results
    private float fps;
    private float low1Fps;
    private float low01Fps;
    private float avgFrameMs;
    private float netMs;
    private float decodeMs;
    private float toPresentMs;
    private float hostMs;
    private final float[] spark = new float[SPARK_POINTS];
    private int sparkCount;
    private boolean hasData;

    private final FrameTrace.FrameVisitor visitor;

    /** @param window newest frames looked at; the lows need at least ~1000 for the 0.1% figure */
    public FrameMeterStats(int window) {
        this.window = window;
        intervals = new long[window];
        sorted = new long[window];
        net = new long[window];
        decode = new long[window];
        toPresent = new long[window];
        hostLatency = new long[window];
        visitor = (frameNumber, firstPacketUs, completeUs, hostLatency01ms, decodeInNs,
                   decodeOutNs, releaseNs, targetVsyncNs, presentNs) -> {
            if (completeUs > 0 && firstPacketUs > 0 && completeUs >= firstPacketUs) {
                net[nNet++] = (completeUs - firstPacketUs) * 1000L;
            }
            if (hostLatency01ms > 0) {
                hostLatency[nHost++] = hostLatency01ms * 100_000L; // 0.1 ms -> ns
            }
            if (decodeOutNs > 0 && decodeInNs > 0 && decodeOutNs >= decodeInNs) {
                decode[nDecode++] = decodeOutNs - decodeInNs;
            }
            if (presentNs > 0) {
                if (completeUs > 0 && presentNs > completeUs * 1000L) {
                    toPresent[nToPresent++] = presentNs - completeUs * 1000L;
                }
                // A frame read half-updated (or out of order) is skipped, not counted as a stall
                if (lastPresentNs > 0 && presentNs > lastPresentNs) {
                    intervals[nIntervals++] = presentNs - lastPresentNs;
                }
                if (presentNs > lastPresentNs) {
                    lastPresentNs = presentNs;
                }
            }
        };
    }

    public void compute(FrameTrace frames) {
        nIntervals = nNet = nDecode = nToPresent = nHost = 0;
        lastPresentNs = 0;
        frames.forEachRecent(window, visitor);
        newestPresentNs = lastPresentNs;

        hasData = nIntervals > 0;
        if (!hasData) {
            fps = low1Fps = low01Fps = avgFrameMs = 0;
            sparkCount = 0;
        } else {
            // FPS and average frame time over the newest second of presented frames
            long sum = 0;
            int n = 0;
            for (int i = nIntervals - 1; i >= 0 && sum < 1_000_000_000L; i--) {
                sum += intervals[i];
                n++;
            }
            avgFrameMs = (float) (sum / 1e6 / n);
            fps = (float) (n * 1e9 / sum);

            System.arraycopy(intervals, 0, sorted, 0, nIntervals);
            Arrays.sort(sorted, 0, nIntervals);
            low1Fps = toFps(percentile(sorted, nIntervals, 0.99));
            low01Fps = toFps(percentile(sorted, nIntervals, 0.999));

            sparkCount = Math.min(SPARK_POINTS, nIntervals);
            int base = nIntervals - sparkCount;
            for (int i = 0; i < sparkCount; i++) {
                spark[i] = intervals[base + i] / 1e6f;
            }
        }

        netMs = medianMs(net, nNet);
        decodeMs = medianMs(decode, nDecode);
        toPresentMs = medianMs(toPresent, nToPresent);
        hostMs = medianMs(hostLatency, nHost);
    }

    /** Nearest-rank percentile of the first n sorted values. */
    static long percentile(long[] sortedValues, int n, double q) {
        int rank = (int) Math.ceil(q * n);
        return sortedValues[Math.min(n - 1, Math.max(0, rank - 1))];
    }

    private static float medianMs(long[] values, int n) {
        if (n == 0) {
            return 0;
        }
        Arrays.sort(values, 0, n);
        return (float) (percentile(values, n, 0.5) / 1e6);
    }

    private static float toFps(long intervalNs) {
        return intervalNs > 0 ? (float) (1e9 / intervalNs) : 0;
    }

    /** Copies the results into {@code dst} (used to hand a consistent set to the UI thread). */
    public void copyTo(FrameMeterStats dst) {
        dst.fps = fps;
        dst.low1Fps = low1Fps;
        dst.low01Fps = low01Fps;
        dst.avgFrameMs = avgFrameMs;
        dst.netMs = netMs;
        dst.decodeMs = decodeMs;
        dst.toPresentMs = toPresentMs;
        dst.hostMs = hostMs;
        dst.sparkCount = sparkCount;
        dst.hasData = hasData;
        dst.newestPresentNs = newestPresentNs;
        System.arraycopy(spark, 0, dst.spark, 0, sparkCount);
    }

    public boolean hasData() { return hasData; }
    public float fps() { return fps; }
    public float low1Fps() { return low1Fps; }
    public float low01Fps() { return low01Fps; }
    public float avgFrameMs() { return avgFrameMs; }
    public float netMs() { return netMs; }
    public float decodeMs() { return decodeMs; }
    public float toPresentMs() { return toPresentMs; }
    public float hostMs() { return hostMs; }
    public long newestPresentNs() { return newestPresentNs; }
    public int sparkCount() { return sparkCount; }
    /** Frame time in ms of sparkline point {@code i} (0 = oldest). */
    public float spark(int i) { return spark[i]; }
}
