package com.clue.video;

/**
 * Single producer (codec output), single consumer (GL). Keep at most one image
 * awaiting acquisition. A stalled consumer must not build a queue in SurfaceTexture.
 */
public final class FrontBufferFrames {
    private static final long STALL_NS = 100_000_000L;
    private volatile long pendingNs;
    private volatile long dropped;

    // The single RGBA8888 overlay cannot carry HDR or follow a PiP transition.
    static boolean supports(boolean fullScreen, boolean hdrOrTenBit) {
        return fullScreen && !hdrOrTenBit;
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
