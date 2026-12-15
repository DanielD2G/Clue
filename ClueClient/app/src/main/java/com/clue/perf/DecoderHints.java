/*
 * Translated from Rubylight's Nightjar client,
 * client/app/src/main/java/com/limelight/binding/video/DecoderPerformanceHints.java
 * (DecoderPerformanceHints, SubmitWork, threadList), https://github.com/RamazanKara/Rubylight
 * Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
 * Modified for Clue: the Android session sits behind a small interface (AdpfSession) so the owner
 * thread runs in JVM tests, the gate and the target math are pure functions, the debug switches
 * are gone (CPU time and the submit threads are always used), the target is fixed for the stream,
 * at most two submit threads join, and a stream logs one summary line when the session closes.
 */
package com.clue.perf;

import com.limelight.LimeLog;
import com.limelight.R;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * CLUE: Android ADPF performance hints for the video path (setting {@link #PREF}, off by default).
 * Tells the system that the thread that releases decoded frames and the thread that submits
 * decode units have a deadline of one stream frame, and reports how much CPU time each frame took,
 * so the CPU governor keeps their clocks up instead of dropping them between frames.
 *
 * <p>Android requires callers to serialize every use of a hint session. All session work
 * (creation, reports, target changes, thread sets and close) runs on one owner thread; the video
 * threads only drop the latest value in a mailbox under this object's own short lock and return.
 * A pending report is replaced by a newer one, never summed. Nothing here throws into the caller:
 * every session call is caught on the owner thread.
 *
 * <p>This class never touches the presenter or its locks: callers report after the frame is
 * released, outside anything the presenter holds.
 */
public final class DecoderHints implements AutoCloseable {
    /** The setting, a CheckBoxPreference in res/xml/preferences.xml; also the measurement knob. */
    public static final String PREF = "checkbox_clue_adpf_hints";
    public static final boolean DEFAULT = false;
    /** PerformanceHintManager arrived in Android 12 (API 31). */
    public static final int MIN_SDK = 31;
    /** Session.setThreads() arrived in Android 14 (API 34); before that a new session replaces the old one. */
    public static final int SET_THREADS_SDK = 34;

    private static final long CLOSE_JOIN_TIMEOUT_MS = 1_000L;
    private static final long REFUSED_THREADS_RETRY_NS = 1_000_000_000L;

    /** One ADPF hint session. Called only on the owner thread; any method may throw. */
    interface Session {
        void reportActualWorkDuration(long ns);

        /** Replaces the session's threads (API 34+). */
        void setThreads(int[] tids);

        void close();
    }

    /** Creates a session, or returns null; called only on the owner thread and may throw. */
    interface SessionFactory {
        Session create(int[] tids, long targetNs);
    }

    // ---- Pure rules ---------------------------------------------------------------------------

    /** Whether a session should be opened at all: setting on, API 31+, and a known frame rate. */
    public static boolean shouldStart(boolean enabled, int sdkInt, int frameRate) {
        return enabled && sdkInt >= MIN_SDK && frameRate > 0;
    }

    /** Why the setting cannot be used on this device, or 0 when it can. */
    public static int unavailableReason(int sdkInt) {
        return sdkInt >= MIN_SDK ? 0 : R.string.clue_settings_adpf_hints_unsupported;
    }

    /** The per-frame deadline: one stream frame interval, 0 when the rate is unknown. */
    public static long targetDurationNs(int frameRate) {
        return frameRate > 0 ? 1_000_000_000L / frameRate : 0;
    }

    /** The creating thread, then each submit thread once (none is 0 or a repeat). */
    static int[] threadList(int own, int first, int second) {
        int n = 1;
        int[] out = {own, 0, 0};
        if (first != 0 && first != own) out[n++] = first;
        if (second != 0 && second != own && second != first) out[n++] = second;
        return Arrays.copyOf(out, n);
    }

    // ---- Instance -----------------------------------------------------------------------------

    private final Object lock = new Object();
    private final SessionFactory factory;
    private final int ownTid;
    private final int sdkInt;
    private final Thread owner;
    // The stream's frame rate is fixed for its whole life, so the target never changes.
    private final long targetNs;
    private volatile boolean active;

    // Mailbox, guarded by lock.
    private boolean hasReport;
    private long reportNs;
    private boolean hasThreads;
    private int pendingFirst, pendingSecond;
    private boolean closeRequested;
    // The last submit thread set asked for (even when refused), so it is sent once.
    private int askedFirst, askedSecond;
    private boolean askedRefused;
    private long retryAtNs;

    // Owner thread only.
    private long reports;
    private long reportedNs;

    /**
     * Starts the owner thread, which opens the session for {@code ownTid}. Package-private: the
     * renderer uses {@link AndroidHints#start}; tests pass a fake factory.
     */
    DecoderHints(SessionFactory factory, int ownTid, int frameRate, int sdkInt) {
        this.factory = factory;
        this.ownTid = ownTid;
        this.sdkInt = sdkInt;
        this.targetNs = targetDurationNs(frameRate);
        Thread t = new Thread(this::ownerLoop, "Video - ADPF hints");
        t.setDaemon(true);
        this.owner = t;
        active = true;
        t.start();
    }

    /** True while the session is planned or open; callers skip the CPU time reads when false. */
    public boolean isActive() {
        return active;
    }

    /** Queues one frame's work; the latest value replaces a pending one. Never blocks for long. */
    public void reportWorkDuration(long durationNs) {
        if (!active) {
            return;
        }
        synchronized (lock) {
            if (closeRequested) {
                return;
            }
            reportNs = Math.max(1, durationNs);
            hasReport = true;
            lock.notifyAll();
        }
    }

    /**
     * Adds the threads that submit decode units to the session. The same set is a no-op, except a
     * set the system refused (app not in the foreground), which is asked again once a second.
     */
    public void setSubmitThreads(int first, int second) {
        if (!active || (first == 0 && second == 0)) {
            return;
        }
        synchronized (lock) {
            if (closeRequested) {
                return;
            }
            boolean same = first == askedFirst && second == askedSecond;
            if (same && (!askedRefused || System.nanoTime() < retryAtNs)) {
                return;
            }
            askedFirst = first;
            askedSecond = second;
            askedRefused = false;
            pendingFirst = first;
            pendingSecond = second;
            hasThreads = true;
            lock.notifyAll();
        }
    }

    /** Asks the owner to close the session and exit, without waiting. */
    public void closeAsync() {
        synchronized (lock) {
            active = false;
            closeRequested = true;
            lock.notifyAll();
        }
    }

    /** Bounded wait for the owner to close the session, after {@link #closeAsync()}. */
    public void awaitClosed() {
        if (owner == Thread.currentThread()) {
            return;
        }
        long deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CLOSE_JOIN_TIMEOUT_MS);
        boolean interrupted = false;
        while (owner.isAlive()) {
            long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime());
            if (remainingMs <= 0) {
                LimeLog.warning("ADPF hints: owner thread did not stop in time");
                owner.interrupt();
                break;
            }
            try {
                owner.join(remainingMs);
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        closeAsync();
        awaitClosed();
    }

    /** Frames reported to the session so far; read after {@link #close()}. */
    long reportsForTest() {
        return reports;
    }

    private void ownerLoop() {
        Session session = null;
        try {
            try {
                session = factory.create(new int[]{ownTid}, targetNs);
            } catch (RuntimeException e) {
                LimeLog.warning("ADPF hints: session creation failed: " + e);
            }
            if (session == null) {
                LimeLog.info("ADPF hints: no session, hints stay off for this stream");
                return;
            }
            LimeLog.info("ADPF hints: session open for thread " + ownTid + ", target " + targetNs + " ns");
            for (;;) {
                boolean doThreads = false, doReport = false;
                int first = 0, second = 0;
                long ns = 0;
                synchronized (lock) {
                    while (!hasThreads && !hasReport && !closeRequested) {
                        try {
                            lock.wait();
                        } catch (InterruptedException e) {
                            // Only close wakes this thread for good; re-check the flags.
                        }
                    }
                    if (closeRequested) {
                        break;
                    }
                    if (hasThreads) {
                        doThreads = true;
                        first = pendingFirst;
                        second = pendingSecond;
                        hasThreads = false;
                    } else {
                        doReport = true;
                        ns = reportNs;
                        hasReport = false;
                    }
                }
                if (doThreads) {
                    session = applyThreads(session, first, second);
                } else if (doReport) {
                    try {
                        session.reportActualWorkDuration(ns);
                        reports++;
                        reportedNs += ns;
                    } catch (RuntimeException e) {
                        LimeLog.warning("ADPF hints: report failed: " + e);
                    }
                }
            }
        } finally {
            active = false;
            if (session != null) {
                try {
                    session.close();
                } catch (RuntimeException e) {
                    LimeLog.warning("ADPF hints: session close failed: " + e);
                }
                LimeLog.info("ADPF hints: closed after " + reports + " reports, mean work " +
                        (reports > 0 ? reportedNs / reports / 1000 : 0) + " us of " + targetNs / 1000 + " us");
            }
        }
    }

    private Session applyThreads(Session session, int first, int second) {
        int[] tids = threadList(ownTid, first, second);
        if (sdkInt >= SET_THREADS_SDK) {
            try {
                session.setThreads(tids);
                LimeLog.info("ADPF hints: threads " + Arrays.toString(tids));
            } catch (IllegalStateException e) {
                // Not in the foreground (picture-in-picture): ask again later.
                synchronized (lock) {
                    if (askedFirst == first && askedSecond == second) {
                        askedRefused = true;
                        retryAtNs = System.nanoTime() + REFUSED_THREADS_RETRY_NS;
                    }
                }
            } catch (RuntimeException e) {
                LimeLog.warning("ADPF hints: threads " + Arrays.toString(tids) + " refused: " + e);
            }
            return session;
        }
        Session replacement = null;
        try {
            replacement = factory.create(tids, targetNs);
        } catch (RuntimeException e) {
            LimeLog.warning("ADPF hints: could not add threads " + Arrays.toString(tids) + ": " + e);
        }
        if (replacement == null) {
            return session;
        }
        try {
            session.close();
        } catch (RuntimeException e) {
            LimeLog.warning("ADPF hints: session close failed: " + e);
        }
        LimeLog.info("ADPF hints: threads " + Arrays.toString(tids));
        return replacement;
    }

    /**
     * The submit side's CPU time since the renderer last reported, so each frame's report covers
     * both threads. CPU time, not wall time: the submit thread waits for input buffers, and that
     * wait is not work for ADPF.
     */
    public static final class SubmitWork {
        private final AtomicLong unreportedNs = new AtomicLong();
        private volatile int threadId;
        private volatile int threadId2;

        /** On a submit thread, after a decode unit: its thread id and the CPU time it took. */
        public void add(int tid, long cpuNs) {
            if (tid != threadId && tid != threadId2) {
                synchronized (this) {
                    if (tid != threadId && tid != threadId2) {
                        if (threadId == 0) {
                            threadId = tid;
                        } else {
                            threadId2 = tid;
                        }
                    }
                }
            }
            if (cpuNs > 0) {
                unreportedNs.addAndGet(cpuNs);
            }
        }

        /** On the reporting thread: the submit time since the last take. */
        public long take() {
            return unreportedNs.getAndSet(0);
        }

        public int threadId() {
            return threadId;
        }

        public int secondThreadId() {
            return threadId2;
        }
    }
}
