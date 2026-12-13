package com.clue.video;

import android.annotation.TargetApi;
import android.media.MediaCodec;
import android.os.Build;
import android.os.SystemClock;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import com.clue.trace.FrameTrace;
import com.clue.trace.FrontBufferTrace;
import com.clue.trace.PresenterTrace;
import com.clue.trace.SessionCounters;
import com.clue.trace.TraceSession;

/**
 * Sends decoded frames straight to the linear front buffer. On direct-output fallback,
 * {@link PresentPolicy} picks the vsync from the frame's host capture time.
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
    private volatile FrontBufferSink front;
    private LinearFrontBuffer linearTarget;

    public void setFrontBufferParent(SurfaceView view, SurfaceHolder holder, int fps) {
        linearTarget = view != null && view.getHolder() == holder ? LinearFrontBuffer.snapshot(view, fps) : null;
    }

    /** Called at every stream setup while the codec is stopped, even when tracing is disabled. */
    public void openFrontBuffer(Surface output, boolean fullScreen,
                                boolean hdrOrTenBit, Runnable fallback) {
        if (linearTarget == null || !FrontBufferFrames.supports(fullScreen, hdrOrTenBit)) return;
        SessionCounters counters = TraceSession.activeCounters();
        FrontBufferTrace trace = new FrontBufferTrace(counters == null ? 0 : 1 << 17);
        if (counters != null) counters.frontBuffer = trace;
        front = FrontBufferSink.open(output, trace, fallback, linearTarget);
    }

    LinearFrontBuffer vbc2Target(int fps) {
        return linearTarget == null ? null : linearTarget.forStream(fps);
    }

    public Surface decoderSurface(Surface direct) {
        FrontBufferSink sink = front;
        return sink == null ? direct : sink.inputSurface();
    }

    public boolean usesFrontBuffer() {
        return front != null;
    }

    public void stopDrawing() {
        FrontBufferSink sink = front;
        if (sink != null) sink.stopDrawing();
    }

    public void closeFrontBuffer(boolean fallback) {
        FrontBufferSink sink = front;
        front = null;
        if (sink != null) sink.close(fallback);
    }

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
     * In shared-buffer mode, release directly to the texture. With no SF target,
     * the normal present policy and phase lock report are both inapplicable.
     *
     * @return false if the texture already had a pending frame
     * @throws IllegalStateException from MediaCodec, for the renderer's recovery
     */
    public boolean release(MediaCodec codec, int index, long ptsUs, FrameTrace trace) {
        FrontBufferSink sink = front;
        if (sink != null) {
            long releaseNs = System.nanoTime();
            if (!sink.offer(releaseNs)) {
                codec.releaseOutputBuffer(index, false);
                return false;
            }
            codec.releaseOutputBuffer(index, releaseNs);
            if (trace != null) trace.onRelease(ptsUs, releaseNs, 0);
            return true;
        }
        long hostNs = hostTimes.hostTimeNs(ptsUs);
        long readyNs = System.nanoTime();
        long targetNs = hostNs < 0 ? 0 : policy.targetFor(readyNs, hostNs);
        codec.releaseOutputBuffer(index, targetNs != 0 ? targetNs : System.nanoTime());
        phaseLock.onFrame(policy, readyNs, SystemClock.uptimeMillis());
        if (trace != null) trace.onRelease(ptsUs, System.nanoTime(), targetNs);
        return true;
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
}
