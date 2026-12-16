package com.clue.perf;

import android.content.Context;
import android.os.Debug;
import android.os.Process;

/**
 * CLUE: the renderer's side of the ADPF hints ({@link DecoderHints}): one per stream, shared by the
 * submit thread (decode units in) and the thread that releases decoded frames (sync renderer
 * thread or, in async mode, the Choreographer thread). When the setting is off or no session
 * opened, every call is a field read and a return. Call {@link #frameEnd} after the presenter has
 * released the frame, outside any presenter lock.
 */
public final class VideoHints {
    private final Context context;
    private final boolean enabled;
    private final DecoderHints.SubmitWork submitWork = new DecoderHints.SubmitWork();
    // True while a session is open; the submit thread reads it to skip its CPU time reads.
    private volatile boolean live;

    public VideoHints(Context context, boolean enabled) {
        this.context = context;
        this.enabled = enabled;
    }

    /** On the releasing thread: opens hints for it, or returns null. Never throws. */
    public DecoderHints open(int frameRate) {
        if (!enabled) {
            return null;
        }
        DecoderHints hints = AndroidHints.start(context, true, frameRate);
        live = hints != null;
        return hints;
    }

    /** On the releasing thread, when it stops. Waits at most a second for the session to close. */
    public void close(DecoderHints hints) {
        live = false;
        if (hints != null) {
            hints.close();
        }
    }

    /** On the submit thread, before a decode unit: a CPU time stamp, or -1 when hints are off. */
    public long submitStart() {
        return live ? Debug.threadCpuTimeNanos() : -1;
    }

    /** On the submit thread, after the decode unit, with what {@link #submitStart} returned. */
    public void submitEnd(long startCpuNs) {
        if (startCpuNs >= 0) {
            submitWork.add(Process.myTid(), Debug.threadCpuTimeNanos() - startCpuNs);
        }
    }

    /** On the releasing thread, when a decoded frame arrives: a CPU time stamp, or -1. */
    public static long frameStart(DecoderHints hints) {
        return hints != null && hints.isActive() ? Debug.threadCpuTimeNanos() : -1;
    }

    /** On the releasing thread, after the frame was released: reports this frame's work. */
    public void frameEnd(DecoderHints hints, long startCpuNs) {
        if (startCpuNs < 0 || hints == null) {
            return;
        }
        long workNs = Debug.threadCpuTimeNanos() - startCpuNs;
        hints.setSubmitThreads(submitWork.threadId(), submitWork.secondThreadId());
        hints.reportWorkDuration(workNs + submitWork.take());
    }
}
