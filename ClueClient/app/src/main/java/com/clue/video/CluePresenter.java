package com.clue.video;

import android.annotation.TargetApi;
import android.media.MediaCodec;
import android.os.Build;
import android.os.SystemClock;

import com.clue.trace.FrameTrace;
import com.clue.trace.PresenterTrace;
import com.clue.trace.TraceSession;

/**
 * The Clue presenter as the decoder renderer uses it. It releases each decoded frame at the vsync
 * that {@link PresentPolicy} picks from the frame's host capture time, and it feeds the phase lock
 * reports and the presenter trace from the same frames.
 *
 * The renderer keeps the codec, its threads and its recovery. It calls this class at four points:
 * <ol>
 *   <li>{@link #rememberHostTime} when it queues a frame into the decoder;</li>
 *   <li>{@link #onDecodeOutput} for every output buffer, including ones a newer buffer replaces;</li>
 *   <li>{@link #release} for the buffer it shows;</li>
 *   <li>{@link #startVsync} and {@link #stopVsync} on its Choreographer thread.</li>
 * </ol>
 * The sync renderer thread and the async codec callback both release through {@link #release}.
 * Only one of them runs in a stream. Nothing allocates per frame.
 */
public final class CluePresenter {
    private final PresentPolicy policy;
    private final PhaseLockReporter phaseLock;
    private final HostTimeMap hostTimes = new HostTimeMap();
    private ClueVsyncSource vsync;

    /**
     * @param variant the presenter variant, a measurement knob ({@link PresentPolicy#forVariant})
     * @param sender  sends the phase lock reports (MoonBridge.sendHostControlMessage)
     */
    public CluePresenter(String variant, PhaseLockReporter.Sender sender) {
        this.policy = PresentPolicy.forVariant(variant);
        this.phaseLock = new PhaseLockReporter(sender);
    }

    /** The submit thread queued the frame with this PTS; hostTimeUs is its capture time. */
    public void rememberHostTime(long codecPtsUs, long hostTimeUs) {
        hostTimes.put(codecPtsUs, hostTimeUs);
    }

    /** A new decoder starts without a buffer decision. */
    public void reset() {
        policy.reset();
    }

    /**
     * Traces one decoder output buffer: the frame trace's decode-out time and the presenter
     * trace's input for offline replay. Does nothing while tracing is off (trace is null).
     */
    public void onDecodeOutput(FrameTrace trace, long ptsUs) {
        if (trace == null) {
            return;
        }
        trace.onDecodeOutput(ptsUs, System.nanoTime());
        PresenterTrace presenterTrace = TraceSession.activePresenter();
        if (presenterTrace != null) {
            presenterTrace.onFrame(hostTimes.hostTimeNs(ptsUs), System.nanoTime(), 0);
        }
    }

    /**
     * Releases an output buffer to the vsync the policy picks. Until the first vsync arrives, or
     * when the frame's host time is unknown, it releases for the earliest vsync, as the lowest
     * latency pacing does. Then it hands the frame to the phase lock reporter.
     *
     * @return the vsync target in ns, or 0 when the policy gave none
     * @throws IllegalStateException from MediaCodec, for the renderer's recovery
     */
    public long release(MediaCodec codec, int index, long ptsUs) {
        long hostNs = hostTimes.hostTimeNs(ptsUs);
        long readyNs = System.nanoTime();
        long targetNs = hostNs < 0 ? 0 : policy.targetFor(readyNs, hostNs);
        codec.releaseOutputBuffer(index, targetNs != 0 ? targetNs : System.nanoTime());
        phaseLock.onFrame(policy, readyNs, SystemClock.uptimeMillis());
        return targetNs;
    }

    /**
     * Starts feeding vsync timelines to the policy. Runs on the looper thread that owns the
     * callbacks; afterVsync runs after every update (the renderer's recovery handshake).
     */
    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    public void startVsync(Runnable afterVsync) {
        vsync = new ClueVsyncSource(policy, afterVsync);
        vsync.start();
    }

    /** Stops the vsync callbacks, if started. Runs on the same looper thread as startVsync. */
    public void stopVsync() {
        if (vsync != null) {
            vsync.stop();
        }
    }

    /**
     * Rubylight phase lock reports (0x5530). The stream turns them on when the host lists the
     * message. Only frames released by {@link #release} are measured.
     */
    public void setPhaseLockReports(boolean enabled) {
        phaseLock.setEnabled(enabled);
    }

    /** One line for the log at the end of a stream, or null when reports were off. */
    public String phaseLockSummary() {
        if (!phaseLock.enabled()) {
            return null;
        }
        return "Phase lock reports: " + phaseLock.reportsSent() + " sent, " +
                phaseLock.sendFailures() + " failed, last lead " +
                phaseLock.lastLeadNs() / 1000 + " us spread " +
                phaseLock.lastSpreadNs() / 1000 + " us";
    }

    /**
     * Appends the presenter's line to the detailed stats card: the policy's lateness margin and
     * how many times the frame-to-vsync mapping moved (each move costs a repeat or a drop).
     */
    public void appendOverlayLine(StringBuilder sb) {
        sb.append(String.format(java.util.Locale.US,
                "\nClue presenter: margin %.2f ms · remaps %d",
                policy.marginNs() / 1e6, policy.remaps()));
    }
}
