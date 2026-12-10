package com.clue.video;

/**
 * Sends Rubylight's phase lock report (control message 0x5530) from the frames the Clue presenter
 * releases: each frame's slack against the vsync it can reach goes into a {@link SlackWindow}, and
 * every half second with at least ten frames the summary goes to the host, unreliably. The host
 * then times its captures so frames reach this device just before the latch. The presenter's
 * choice of vsync is not touched.
 *
 * Off until {@link #setEnabled} with true, which the stream does only when the host lists 0x5530.
 * onFrame() runs on the thread that releases frames; nothing allocates after construction.
 */
public final class PhaseLockReporter {
    /** Sends one control message; returns 0 when sent (MoonBridge.sendHostControlMessage). */
    public interface Sender {
        int send(int messageType, byte[] payload, boolean reliable);
    }

    private final Sender sender;
    private final SlackWindow window = new SlackWindow();
    private final byte[] payload = new byte[SlackWindow.REPORT_BYTES];
    private final long[] slack = new long[2];
    private volatile boolean enabled;
    private volatile boolean resetPending;

    // Read by the stats overlay and the log; written by the frame thread
    private volatile int reportsSent;
    private volatile int sendFailures;
    private volatile long lastLeadNs;
    private volatile long lastSpreadNs;

    public PhaseLockReporter(Sender sender) {
        this.sender = sender;
    }

    /** Turns reporting on or off; either way the next frame starts a fresh window. */
    public void setEnabled(boolean enabled) {
        resetPending = true;
        this.enabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }

    /**
     * One frame released by the Clue presenter.
     *
     * @param policy  the presenter, for the vsync snapshot
     * @param readyNs when the frame left the decoder (System.nanoTime)
     * @param nowMs   a millisecond clock (SystemClock.uptimeMillis)
     */
    public void onFrame(PresentPolicy policy, long readyNs, long nowMs) {
        if (!enabled) {
            return;
        }
        if (resetPending) {
            resetPending = false;
            window.reset();
        }
        if (!policy.latchSlack(readyNs, slack)) {
            return;
        }
        if (!window.offer(slack[0], slack[1], nowMs)) {
            return;
        }
        window.encode(payload);
        lastLeadNs = window.leadNs;
        lastSpreadNs = window.spreadNs;
        if (sender.send(SlackWindow.MESSAGE_TYPE, payload, false) == 0) {
            reportsSent++;
        } else {
            sendFailures++;
        }
    }

    public int reportsSent() {
        return reportsSent;
    }

    public int sendFailures() {
        return sendFailures;
    }

    public long lastLeadNs() {
        return lastLeadNs;
    }

    public long lastSpreadNs() {
        return lastSpreadNs;
    }
}
