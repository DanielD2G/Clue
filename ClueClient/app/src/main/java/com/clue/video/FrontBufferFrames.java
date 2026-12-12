package com.clue.video;

/**
 * Single producer (codec output), single consumer (GL). Keep at most one image
 * awaiting acquisition. A stalled consumer must not build a queue in SurfaceTexture.
 */
public final class FrontBufferFrames {
    public static final int IMMEDIATE = 2;
    public static final int PROBE = 3;
    private static final long STALL_NS = 100_000_000L;
    private volatile long pendingNs;
    private volatile long dropped;

    public static boolean eligible(int mode, boolean debug, boolean cluePacing,
                                   boolean fullScreen, boolean hdrOrTenBit) {
        return debug && (mode == IMMEDIATE || mode == PROBE)
                && cluePacing && fullScreen && !hdrOrTenBit;
    }

    /** The release timestamp is also the SurfaceTexture timestamp. */
    public boolean offer(long releaseNs) {
        if (pendingNs != 0) {
            dropped++;
            return false;
        }
        pendingNs = releaseNs;
        return true;
    }

    public boolean stalled(long nowNs) {
        long pending = pendingNs;
        return pending != 0 && nowNs - pending >= STALL_NS;
    }

    /** An old or duplicate callback must not free a newer frame's slot. */
    public boolean acquired(long timestampNs) {
        if (timestampNs == 0 || timestampNs != pendingNs) {
            return false;
        }
        pendingNs = 0;
        return true;
    }

    public long dropped() {
        return dropped;
    }
}
