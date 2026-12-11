package com.clue.net;

import com.limelight.LimeLog;

/**
 * Automatic reconnect into the running game, for one Game activity. The host keeps the game and
 * its display when the link drops, so a stream that showed video and ended with a transport
 * failure is resumed in place: same activity and surface, same NvConnection with a fresh RI key,
 * a fresh decoder renderer (one that was stopped cannot start again). Attempts follow
 * {@link ReconnectPolicy} and only resume the app that was streaming. Input is not sent while the
 * stream is down, because the native send calls refuse it without a connection, so nothing queued
 * replays late on the PC.
 *
 * <p>This class owns the state and the timing. {@link Host} is the activity: it shows the screens,
 * stops the dead stream and starts each attempt. State is UI thread only, except the volatiles.
 */
public final class Reconnector {

    /** The Game activity, as the reconnect flow needs it. */
    public interface Host {
        /** Any thread: whether reconnecting is turned on in the settings. */
        boolean autoReconnectEnabled();

        /** Any thread: whether the failure dialog is already up. */
        boolean failureDialogShown();

        /** Any thread: whether the activity is finishing. */
        boolean isFinishing();

        /** Any thread: whether the current decoder renderer has received video. */
        boolean rendererReceivedVideo();

        /** UI thread: whether a connection object exists to resume. */
        boolean hasConnection();

        /** UI thread: whether the stream surface exists, so an attempt can render. */
        boolean surfaceReady();

        /** UI thread: the stream counts as down from now on (connected and connecting false). */
        void onStreamDown();

        /** UI thread: shows the reconnect screen, or updates it with the attempt number. */
        void showReconnecting(int attempt, int maxAttempts);

        /** Background thread: stops the dead stream. */
        void stopDeadStream();

        /** UI thread: builds a fresh renderer and starts the connection again. */
        void startAttempt();

        /** UI thread: whether the last start failed because the host had nothing to resume. */
        boolean lastStartNotResumable();

        /** Any thread: runs {@code r} on the UI thread. */
        void runOnUiThread(Runnable r);
    }

    /** Delayed runs on the UI thread; an android Handler in the app, a fake in tests. */
    public interface Scheduler {
        void postDelayed(Runnable r, long delayMs);

        void cancel(Runnable r);
    }

    /** Milliseconds since boot, including deep sleep; SystemClock.elapsedRealtime in the app. */
    public interface Clock {
        long elapsedRealtimeMs();
    }

    /** What {@link #attemptFailed} decided. */
    public enum AttemptResult {
        /** Not reconnecting any more, or the failure dialog is up: nothing to do. */
        IGNORED,
        /** Another attempt is scheduled. */
        RETRYING,
        /** The budget is spent: show the error. */
        GAVE_UP,
        /** The host had no game to resume: show that. */
        GAVE_UP_NOT_RESUMABLE
    }

    private final Host host;
    private final Scheduler scheduler;
    private final Clock clock;
    private final ReconnectPolicy policy = new ReconnectPolicy();
    private final Runnable attempt = this::startAttempt;

    private volatile boolean reconnecting; // from a drop until a stream starts again or we give up
    private volatile boolean videoShown;   // a connection of this activity showed video
    private long connectedAtMs = -1;       // elapsedRealtime when the current stream started

    public Reconnector(Host host, Scheduler scheduler, Clock clock) {
        this.host = host;
        this.scheduler = scheduler;
        this.clock = clock;
    }

    /** Any thread: true from a drop until a stream starts again or the reconnect ends. */
    public boolean isReconnecting() {
        return reconnecting;
    }

    /** Attempts spent in the current window. */
    public int attempts() {
        return policy.attempts();
    }

    /** Any thread: whether this drop is the kind that may reconnect (the budget is checked later). */
    public boolean mayReconnect(int errorCode) {
        if (!host.autoReconnectEnabled() || host.failureDialogShown() || host.isFinishing()) {
            return false;
        }
        boolean video = videoShown || host.rendererReceivedVideo();
        return ReconnectPolicy.isRetryable(errorCode, video);
    }

    /** UI thread: starts reconnecting after a drop; false when the budget is spent. */
    public boolean begin(int errorCode) {
        if (host.failureDialogShown() || host.isFinishing() || !host.hasConnection()) {
            return false;
        }
        final long delayMs = policy.nextDelayMs(clock.elapsedRealtimeMs(), connectedAtMs);
        if (delayMs < 0) {
            LimeLog.warning("Reconnect: budget spent, giving up on error " + errorCode);
            return false;
        }
        LimeLog.warning("Reconnect: connection lost (error " + errorCode + "), attempt " +
                policy.attempts() + " of " + ReconnectPolicy.MAX_ATTEMPTS + " in " + delayMs + " ms");
        videoShown = true;
        reconnecting = true;
        connectedAtMs = -1;
        host.onStreamDown();

        host.showReconnecting(policy.attempts(), ReconnectPolicy.MAX_ATTEMPTS);

        // Stop the dead stream off the UI thread, then wait out the delay
        new Thread(() -> {
            host.stopDeadStream();
            host.runOnUiThread(() -> {
                if (reconnecting) {
                    scheduler.postDelayed(attempt, delayMs);
                }
            });
        }, "clue reconnect stop").start();
        return true;
    }

    /** UI thread: one reconnect attempt, after the delay. */
    private void startAttempt() {
        if (!reconnecting || host.failureDialogShown() || host.isFinishing() || !host.surfaceReady()) {
            return;
        }
        LimeLog.info("Reconnect: attempt " + policy.attempts() + " starting");
        host.startAttempt();
    }

    /**
     * UI thread: a reconnect attempt failed before its stream started. Schedules the next attempt
     * while the budget lasts. On a give-up result the caller shows the error and calls
     * {@link #stop()} through its own stop path.
     */
    public AttemptResult attemptFailed(String stage, int errorCode) {
        if (!reconnecting || host.failureDialogShown()) {
            return AttemptResult.IGNORED;
        }
        boolean notResumable = host.lastStartNotResumable();
        LimeLog.warning("Reconnect: attempt " + policy.attempts() + " failed at " + stage +
                " (error " + errorCode + (notResumable ? ", nothing to resume" : "") + ")");
        if (notResumable) {
            return AttemptResult.GAVE_UP_NOT_RESUMABLE;
        }
        long delayMs = policy.nextDelayMs(clock.elapsedRealtimeMs(), -1);
        if (delayMs < 0) {
            return AttemptResult.GAVE_UP;
        }
        host.showReconnecting(policy.attempts(), ReconnectPolicy.MAX_ATTEMPTS);
        scheduler.postDelayed(attempt, delayMs);
        return AttemptResult.RETRYING;
    }

    /** UI thread: a stream started, first or resumed. */
    public void onStreamStarted() {
        connectedAtMs = clock.elapsedRealtimeMs();
        if (reconnecting) {
            reconnecting = false;
            LimeLog.info("Reconnect: stream resumed after " + policy.attempts() + " attempt(s)");
        }
    }

    /** UI thread: the stream is being stopped for good; drops a pending attempt. */
    public void stop() {
        scheduler.cancel(attempt);
        reconnecting = false;
    }
}
