package com.clue.trace;

import java.io.IOException;
import java.io.Writer;

/**
 * One GL writer. Release timestamps join these rows to frames.csv. Submission
 * and the optional GPU fence observation are both distinct from panel present.
 */
public final class FrontBufferTrace {
    private final long[] rows;
    private volatile int count;
    public final int mode;
    public volatile String state = "starting";
    public volatile long pendingDrops;
    public volatile long gpuDrops;
    public volatile long timeouts;
    public volatile int swaps;

    public FrontBufferTrace(int mode, int capacity) {
        this.mode = mode;
        rows = new long[4 * capacity];
    }

    public void record(long releaseNs, long acquiredNs, long submittedNs, long fenceNs) {
        int i = count;
        if (i < rows.length / 4) {
            rows[4 * i] = releaseNs;
            rows[4 * i + 1] = acquiredNs;
            rows[4 * i + 2] = submittedNs;
            rows[4 * i + 3] = fenceNs;
        }
        count = i + 1;
    }

    void writeRows(Writer out) throws IOException {
        out.write("releaseNs,acquiredNs,submittedNs,fenceObservedNs\n");
        int end = Math.min(count, rows.length / 4);
        for (int i = 0; i < end * 4; i += 4) {
            out.write(rows[i] + "," + rows[i + 1] + "," + rows[i + 2] + "," + rows[i + 3] + "\n");
        }
    }

    void writeSummary(Writer out) throws IOException {
        out.write("frontBufferMode=" + mode + "\nfrontBufferState=" + state + "\n");
        out.write("frontBufferSwaps=" + swaps + "\nfrontBufferDraws=" + count + "\n");
        out.write("frontBufferPendingDrops=" + pendingDrops + "\nfrontBufferGpuDrops=" + gpuDrops + "\n");
        out.write("frontBufferFenceTimeouts=" + timeouts + "\n");
        out.write("frontBufferTraceOverflow=" + Math.max(0, count - rows.length / 4) + "\n");
    }
}
