package com.clue.net;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;

import com.limelight.LimeLog;

/**
 * Polls the host's readings ({@link HostMetrics}) while the frame meter shows them, on a
 * background-priority thread of its own: never a stream thread, and never more than one request
 * in flight. It runs only while it has a source (the host of the current stream advertised the
 * readings) and is wanted (the meter is visible in its full style), and stops for the rest of the
 * stream when the host says to (see {@link HostMetrics#nextDelayMs}).
 *
 * <p>{@link #setSource} and {@link #setWanted} are for the UI thread; the sink is called on the
 * poller's thread.
 */
public final class HostMetricsPoller {
    /** The host's {@code GET /api/hardware-metrics}; throws when it could not be asked. */
    public interface Source {
        HostUpdateFollower.Answer get() throws java.io.IOException;
    }

    /** Poller thread: the latest sample, or null when the readings are unavailable. */
    public interface Sink {
        void onHostMetrics(HostMetrics metrics);
    }

    private final Sink sink;
    private Source source;
    private boolean wanted;
    private volatile boolean stoppedByHost; // set on the poller thread
    private HandlerThread thread;
    private Handler handler;
    private int generation; // guarded by this: a run that is no longer current drops its result
    private int failures;

    public HostMetricsPoller(Sink sink) {
        this.sink = sink;
    }

    /** A new stream's source, or null when its host offers no readings (or the stream stopped). */
    public void setSource(Source source) {
        this.source = source;
        stoppedByHost = false;
        restart();
    }

    /** Whether the readings are on screen. */
    public void setWanted(boolean wanted) {
        if (this.wanted == wanted) {
            return;
        }
        this.wanted = wanted;
        restart();
    }

    private void restart() {
        stop();
        if (wanted && source != null && !stoppedByHost) {
            start(source);
        }
    }

    private void start(final Source from) {
        final int run;
        synchronized (this) {
            run = ++generation;
            failures = 0;
        }
        thread = new HandlerThread("Clue host metrics", Process.THREAD_PRIORITY_BACKGROUND);
        thread.start();
        final Handler h = new Handler(thread.getLooper());
        handler = h;
        h.post(new Runnable() {
            @Override
            public void run() {
                int code;
                HostMetrics sample = null;
                try {
                    HostUpdateFollower.Answer a = from.get();
                    code = a != null ? a.code : 0;
                    if (code == 200) {
                        sample = HostMetrics.parse(a.body);
                    }
                } catch (java.io.IOException | RuntimeException e) {
                    code = 0;
                }
                long delay;
                synchronized (HostMetricsPoller.this) {
                    if (run != generation) {
                        return;
                    }
                    failures = sample != null ? 0 : failures + 1;
                    delay = HostMetrics.nextDelayMs(code, sample, failures);
                    // Under the lock, so a run that stop() ended never shows a late sample
                    sink.onHostMetrics(sample);
                }
                if (delay == HostMetrics.STOP) {
                    LimeLog.info("Host metrics: stopped after HTTP " + code);
                    stoppedByHost = true;
                    android.os.Looper.myLooper().quitSafely(); // nothing more to do on this thread
                    return;
                }
                h.postDelayed(this, delay);
            }
        });
    }

    private void stop() {
        synchronized (this) {
            generation++;
        }
        if (thread != null) {
            handler.removeCallbacksAndMessages(null);
            thread.quitSafely();
            thread = null;
            handler = null;
            sink.onHostMetrics(null);
        }
    }
}
