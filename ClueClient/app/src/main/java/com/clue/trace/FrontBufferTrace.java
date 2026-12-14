package com.clue.trace;

import java.io.IOException;
import java.io.Writer;

/**
 * One GL writer. Release timestamps join these rows to frames.csv. Submission
 * is distinct from panel present. Keep the historical CSV layout for replay.
 */
public final class FrontBufferTrace {
    private final long[] rows;
    private volatile int count;
    public volatile String state = "starting";
    public volatile long pendingDrops;
    public volatile long gpuDrops;
    public volatile int layerSubmissions;

    public FrontBufferTrace(int capacity) {
        rows = new long[3 * capacity];
    }

    public void record(long releaseNs, long acquiredNs, long submittedNs) {
        int i = count;
        if (i < rows.length / 3) {
            rows[3 * i] = releaseNs;
            rows[3 * i + 1] = acquiredNs;
            rows[3 * i + 2] = submittedNs;
        }
        count = i + 1;
    }

    void writeRows(Writer out) throws IOException {
        out.write("releaseNs,acquiredNs,submittedNs,fenceObservedNs\n");
        int end = Math.min(count, rows.length / 3);
        for (int i = 0; i < end * 3; i += 3) {
            out.write(rows[i] + "," + rows[i + 1] + "," + rows[i + 2] + ",0\n");
        }
    }

    void writeSummary(Writer out) throws IOException {
        // 4 identifies the linear layout in archived traces. The app has no mode selector.
        out.write("frontBufferMode=4\nfrontBufferState=" + state + "\n");
        out.write("frontBufferSwaps=0\nfrontBufferDraws=" + count + "\n");
        out.write("frontBufferLayerSubmissions=" + layerSubmissions + "\n");
        out.write("frontBufferPendingDrops=" + pendingDrops + "\nfrontBufferGpuDrops=" + gpuDrops + "\n");
        out.write("frontBufferFenceTimeouts=0\n");
        out.write("frontBufferTraceOverflow=" + Math.max(0, count - rows.length / 3) + "\n");
    }
}
