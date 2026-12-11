package com.clue.video;

/**
 * The host capture time of the newest 32 frames, keyed by the PTS the decoder hands back.
 *
 * The submit thread writes a pair when it queues a frame, and the thread that releases decoder
 * output reads it. Each slot is an independent pair of longs without a lock: a torn read makes one
 * lookup miss, and the presenter then releases that frame as soon as possible. Nothing allocates.
 */
public final class HostTimeMap {
    static final int SLOTS = 32;

    private final long[] codecPtsUs = new long[SLOTS];
    private final long[] hostTimeUs = new long[SLOTS];
    private volatile int head;

    /** Remembers the host capture time of the frame queued with this PTS. */
    public void put(long codecPtsUs, long hostTimeUs) {
        int slot = head;
        this.hostTimeUs[slot] = hostTimeUs;
        this.codecPtsUs[slot] = codecPtsUs;
        head = (slot + 1) % SLOTS;
    }

    /**
     * Host capture time in ns for a decoder output PTS, or -1 if it is no longer remembered. The
     * newest entry wins when a PTS appears twice.
     */
    public long hostTimeNs(long codecPtsUs) {
        int slot = head;
        for (int i = 0; i < SLOTS; i++) {
            slot = (slot + SLOTS - 1) % SLOTS;
            if (this.codecPtsUs[slot] == codecPtsUs) {
                return hostTimeUs[slot] * 1000L;
            }
        }
        return -1;
    }
}
