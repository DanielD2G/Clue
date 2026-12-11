package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class ReconnectorTest {
    private static final int NO_VIDEO_TRAFFIC = -100;
    private static final int GRACEFUL = 0;

    /** Records what the reconnect flow asked of the activity. */
    private static final class FakeHost implements Reconnector.Host {
        boolean autoReconnect = true;
        boolean failureDialog;
        boolean finishing;
        boolean receivedVideo = true;
        boolean connection = true;
        boolean surface = true;
        boolean notResumable;
        int streamDowns;
        int deadStreamStops;
        int attemptsStarted;
        int lastShownAttempt;
        final CountDownLatch backOnUi = new CountDownLatch(1);

        @Override public boolean autoReconnectEnabled() { return autoReconnect; }
        @Override public boolean failureDialogShown() { return failureDialog; }
        @Override public boolean isFinishing() { return finishing; }
        @Override public boolean rendererReceivedVideo() { return receivedVideo; }
        @Override public boolean hasConnection() { return connection; }
        @Override public boolean surfaceReady() { return surface; }
        @Override public void onStreamDown() { streamDowns++; }
        @Override public void showReconnecting(int attempt, int maxAttempts) { lastShownAttempt = attempt; }
        @Override public void stopDeadStream() { deadStreamStops++; }
        @Override public void startAttempt() { attemptsStarted++; }
        @Override public boolean lastStartNotResumable() { return notResumable; }

        @Override
        public synchronized void runOnUiThread(Runnable r) {
            r.run();
            backOnUi.countDown();
        }
    }

    /** Holds the one pending delayed run, as the activity's Handler would. */
    private static final class FakeScheduler implements Reconnector.Scheduler {
        Runnable pending;
        long pendingDelayMs = -1;

        @Override
        public synchronized void postDelayed(Runnable r, long delayMs) {
            pending = r;
            pendingDelayMs = delayMs;
        }

        @Override
        public synchronized void cancel(Runnable r) {
            if (pending == r) {
                pending = null;
            }
        }

        void runPending() {
            Runnable r = pending;
            pending = null;
            r.run();
        }
    }

    private FakeHost host;
    private FakeScheduler scheduler;
    private long nowMs;
    private Reconnector reconnector;

    @Before
    public void setUp() {
        host = new FakeHost();
        scheduler = new FakeScheduler();
        nowMs = 100_000;
        reconnector = new Reconnector(host, scheduler, () -> nowMs);
    }

    private void beginAndWait() throws InterruptedException {
        assertTrue(reconnector.begin(NO_VIDEO_TRAFFIC));
        assertTrue(host.backOnUi.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void onlyRetryableDropsAfterVideoMayReconnect() {
        assertTrue(reconnector.mayReconnect(NO_VIDEO_TRAFFIC));
        assertFalse(reconnector.mayReconnect(GRACEFUL));

        host.receivedVideo = false;
        assertFalse(reconnector.mayReconnect(NO_VIDEO_TRAFFIC));
    }

    @Test
    public void settingsDialogAndFinishingBlockReconnect() {
        host.autoReconnect = false;
        assertFalse(reconnector.mayReconnect(NO_VIDEO_TRAFFIC));
        host.autoReconnect = true;
        host.failureDialog = true;
        assertFalse(reconnector.mayReconnect(NO_VIDEO_TRAFFIC));
        host.failureDialog = false;
        host.finishing = true;
        assertFalse(reconnector.mayReconnect(NO_VIDEO_TRAFFIC));
    }

    @Test
    public void beginStopsTheDeadStreamThenSchedulesTheFirstAttempt() throws InterruptedException {
        beginAndWait();
        assertTrue(reconnector.isReconnecting());
        assertEquals(1, host.streamDowns);
        assertEquals(1, host.deadStreamStops);
        assertEquals(1, host.lastShownAttempt);
        assertEquals(1000, scheduler.pendingDelayMs);

        scheduler.runPending();
        assertEquals(1, host.attemptsStarted);
    }

    @Test
    public void videoShownOnceKeepsLaterDropsRetryable() throws InterruptedException {
        beginAndWait();
        // The fresh renderer of an attempt has no video yet; the activity already showed some
        host.receivedVideo = false;
        assertTrue(reconnector.mayReconnect(NO_VIDEO_TRAFFIC));
    }

    @Test
    public void beginWithoutAConnectionDoesNothing() {
        host.connection = false;
        assertFalse(reconnector.begin(NO_VIDEO_TRAFFIC));
        assertFalse(reconnector.isReconnecting());
        assertEquals(0, host.streamDowns);
    }

    @Test
    public void attemptWaitsForTheSurface() throws InterruptedException {
        beginAndWait();
        host.surface = false;
        scheduler.runPending();
        assertEquals(0, host.attemptsStarted);
    }

    @Test
    public void failedAttemptsRetryUntilTheBudgetIsSpent() throws InterruptedException {
        beginAndWait();
        for (int attempt = 2; attempt <= ReconnectPolicy.MAX_ATTEMPTS; attempt++) {
            scheduler.runPending();
            assertEquals(Reconnector.AttemptResult.RETRYING, reconnector.attemptFailed("RTSP", -1));
            assertEquals(attempt, host.lastShownAttempt);
        }
        scheduler.runPending();
        assertEquals(Reconnector.AttemptResult.GAVE_UP, reconnector.attemptFailed("RTSP", -1));
        assertNull(scheduler.pending);
    }

    @Test
    public void nothingToResumeGivesUpAtOnce() throws InterruptedException {
        beginAndWait();
        scheduler.runPending();
        host.notResumable = true;
        assertEquals(Reconnector.AttemptResult.GAVE_UP_NOT_RESUMABLE, reconnector.attemptFailed("launch", 0));
        assertNull(scheduler.pending);
    }

    @Test
    public void failureAfterTheReconnectEndedIsIgnored() throws InterruptedException {
        assertEquals(Reconnector.AttemptResult.IGNORED, reconnector.attemptFailed("RTSP", -1));
        beginAndWait();
        host.failureDialog = true;
        assertEquals(Reconnector.AttemptResult.IGNORED, reconnector.attemptFailed("RTSP", -1));
    }

    @Test
    public void stopDropsThePendingAttempt() throws InterruptedException {
        beginAndWait();
        reconnector.stop();
        assertFalse(reconnector.isReconnecting());
        assertNull(scheduler.pending);
    }

    @Test
    public void aResumedStreamEndsTheReconnect() throws InterruptedException {
        beginAndWait();
        scheduler.runPending();
        reconnector.onStreamStarted();
        assertFalse(reconnector.isReconnecting());
        assertEquals(1, reconnector.attempts());
    }

    @Test
    public void aStableStreamGetsAFreshBudget() throws InterruptedException {
        beginAndWait();
        scheduler.runPending();
        reconnector.onStreamStarted();
        nowMs += ReconnectPolicy.STABLE_MS;
        // The next drop starts counting again from the first delay
        FakeHost sameHost = host;
        sameHost.lastShownAttempt = 0;
        assertTrue(reconnector.begin(NO_VIDEO_TRAFFIC));
        assertEquals(1, sameHost.lastShownAttempt);
    }
}
