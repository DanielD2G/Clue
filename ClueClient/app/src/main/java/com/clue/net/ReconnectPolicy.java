package com.clue.net;

/**
 * When a dropped stream reconnects on its own, and how often.
 *
 * The host keeps the game and its display running when a client drops (ClueHost, Rubylight and
 * Sunshine-family hosts all keep the session until it is quit), so a lost connection can simply be
 * resumed. The budget follows Nightjar's (protocol/policy/src/recovery.rs), which Rubylight's own
 * client ships with: at most {@link #MAX_ATTEMPTS} attempts, waiting 1, 2, 4, 8 and 12 s, all
 * inside {@link #WINDOW_MS} of the first one, and a fresh budget once a connection has stayed up
 * for {@link #STABLE_MS}. Only transport failures of a stream that already showed video retry: a
 * stream that never got a frame most often hit a firewall, and retrying would hide why.
 *
 * Plain Java, no Android types, so the timing can be unit tested. Not thread-safe; Game uses it on
 * the UI thread.
 */
public final class ReconnectPolicy {
    public static final int MAX_ATTEMPTS = 5;
    public static final long WINDOW_MS = 60_000;
    public static final long STABLE_MS = 30_000;
    private static final long[] DELAYS_MS = {1000, 2000, 4000, 8000, 12000};

    /** moonlight-common-c's ML_ERROR_* codes (MoonBridge) that mean the media path went quiet. */
    static final int ML_ERROR_NO_VIDEO_TRAFFIC = -100;
    static final int ML_ERROR_NO_VIDEO_FRAME = -101;
    static final int ML_ERROR_UNEXPECTED_EARLY_TERMINATION = -102;

    private int attempts;
    private long startedAtMs;

    /** Attempts spent in the current window. */
    public int attempts() {
        return attempts;
    }

    /**
     * Spends one attempt and returns how long to wait before it, or -1 when the budget is spent.
     *
     * @param nowMs         monotonic time now
     * @param connectedAtMs when the connection that just dropped had started, or -1 if none did
     */
    public long nextDelayMs(long nowMs, long connectedAtMs) {
        resetIfStable(nowMs, connectedAtMs);
        if (attempts == 0) {
            startedAtMs = nowMs;
        }
        if (attempts >= MAX_ATTEMPTS || nowMs < startedAtMs) {
            return -1;
        }
        long delay = DELAYS_MS[attempts];
        if (nowMs - startedAtMs + delay >= WINDOW_MS) {
            return -1;
        }
        attempts++;
        return delay;
    }

    /** Forgets spent attempts once a connection has been up for {@link #STABLE_MS}. */
    public void resetIfStable(long nowMs, long connectedAtMs) {
        // A stream that comes up only briefly must not give a flapping link an endless budget
        if (connectedAtMs >= 0 && nowMs - connectedAtMs >= STABLE_MS) {
            attempts = 0;
            startedAtMs = 0;
        }
    }

    /**
     * Whether a stream that ended with {@code errorCode} may reconnect: a quiet media path or a
     * socket failure, after the stream showed video. A graceful end (0), protected content (-103),
     * a frame conversion failure (-104) and the host's own termination reasons never retry.
     */
    public static boolean isRetryable(int errorCode, boolean videoStarted) {
        return videoStarted && (isMediaTimeout(errorCode) || isTransportFailure(errorCode));
    }

    static boolean isMediaTimeout(int errorCode) {
        return errorCode == ML_ERROR_NO_VIDEO_TRAFFIC
                || errorCode == ML_ERROR_NO_VIDEO_FRAME
                || errorCode == ML_ERROR_UNEXPECTED_EARLY_TERMINATION;
    }

    /**
     * Socket errors moonlight-common-c passes through (LastSocketFail()) and -1, an ENet
     * disconnect without an errno. Linux errno values, as on Android: EPIPE 32, ENETDOWN 100,
     * ENETUNREACH 101, ENETRESET 102, ECONNABORTED 103, ECONNRESET 104, ENOTCONN 107,
     * ETIMEDOUT 110, ECONNREFUSED 111, EHOSTDOWN 112, EHOSTUNREACH 113.
     */
    static boolean isTransportFailure(int errorCode) {
        switch (errorCode) {
            case -1:
            case 32:
            case 100:
            case 101:
            case 102:
            case 103:
            case 104:
            case 107:
            case 110:
            case 111:
            case 112:
            case 113:
                return true;
            default:
                return false;
        }
    }
}
