package com.clue.perf;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.R;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class DecoderHintsTest {

    /** Records every call; can be told to throw on reports. */
    private static final class FakeSession implements DecoderHints.Session {
        final List<Long> reports = Collections.synchronizedList(new ArrayList<>());
        final List<int[]> threadSets = Collections.synchronizedList(new ArrayList<>());
        volatile boolean throwOnReport;
        volatile RuntimeException threadsError;
        final CountDownLatch closed = new CountDownLatch(1);
        final CountDownLatch firstReport = new CountDownLatch(1);

        @Override
        public void reportActualWorkDuration(long ns) {
            if (throwOnReport) {
                throw new IllegalArgumentException("bad duration");
            }
            reports.add(ns);
            firstReport.countDown();
        }

        @Override
        public void setThreads(int[] tids) {
            if (threadsError != null) {
                throw threadsError;
            }
            threadSets.add(tids);
        }

        @Override
        public void close() {
            closed.countDown();
        }
    }

    // ---- The gate and the target ------------------------------------------------------------

    @Test
    public void startsOnlyWithTheSettingOnApi31AndAKnownRate() {
        assertTrue(DecoderHints.shouldStart(true, 31, 60));
        assertTrue(DecoderHints.shouldStart(true, 36, 165));
        assertFalse("setting off", DecoderHints.shouldStart(false, 36, 120));
        assertFalse("Android 11", DecoderHints.shouldStart(true, 30, 120));
        assertFalse("no frame rate", DecoderHints.shouldStart(true, 36, 0));
        assertFalse("bad frame rate", DecoderHints.shouldStart(true, 36, -1));
    }

    @Test
    public void offByDefault() {
        assertFalse(DecoderHints.DEFAULT);
        assertEquals("checkbox_clue_adpf_hints", DecoderHints.PREF);
    }

    @Test
    public void unavailableBelowAndroid12() {
        assertEquals(R.string.clue_settings_adpf_hints_unsupported, DecoderHints.unavailableReason(30));
        assertEquals(0, DecoderHints.unavailableReason(31));
    }

    @Test
    public void targetIsOneStreamFrame() {
        assertEquals(16_666_666L, DecoderHints.targetDurationNs(60));
        assertEquals(8_333_333L, DecoderHints.targetDurationNs(120));
        assertEquals(6_060_606L, DecoderHints.targetDurationNs(165));
        assertEquals(0L, DecoderHints.targetDurationNs(0));
        assertEquals(0L, DecoderHints.targetDurationNs(-5));
    }

    @Test
    public void threadListDropsZeroesAndRepeats() {
        assertArrayEquals(new int[]{7}, DecoderHints.threadList(7, 0, 0));
        assertArrayEquals(new int[]{7}, DecoderHints.threadList(7, 7, 7));
        assertArrayEquals(new int[]{7, 8}, DecoderHints.threadList(7, 8, 8));
        assertArrayEquals(new int[]{7, 8}, DecoderHints.threadList(7, 0, 8));
        assertArrayEquals(new int[]{7, 8, 9}, DecoderHints.threadList(7, 8, 9));
    }

    // ---- The owner thread -------------------------------------------------------------------

    @Test
    public void reportsReachTheSessionWithTheFrameTarget() throws Exception {
        FakeSession session = new FakeSession();
        long[] created = new long[2];
        DecoderHints hints = new DecoderHints((tids, target) -> {
            created[0] = tids[0];
            created[1] = target;
            return session;
        }, 42, 120, 36);
        assertTrue(hints.isActive());
        hints.reportWorkDuration(3_000_000L);
        assertTrue(session.firstReport.await(2, TimeUnit.SECONDS));
        hints.close();
        assertEquals(42, created[0]);
        assertEquals(8_333_333L, created[1]);
        assertEquals(Long.valueOf(3_000_000L), session.reports.get(0));
        assertTrue(session.closed.await(0, TimeUnit.SECONDS));
        assertFalse(hints.isActive());
    }

    @Test
    public void nonPositiveDurationIsReportedAsOneNanosecond() throws Exception {
        FakeSession session = new FakeSession();
        DecoderHints hints = new DecoderHints((tids, target) -> session, 1, 60, 36);
        hints.reportWorkDuration(0);
        assertTrue(session.firstReport.await(2, TimeUnit.SECONDS));
        hints.close();
        assertEquals(Long.valueOf(1L), session.reports.get(0));
    }

    @Test
    public void failedCreationIsANoOp() {
        DecoderHints hints = new DecoderHints((tids, target) -> {
            throw new UnsupportedOperationException("no ADPF");
        }, 1, 60, 36);
        hints.close();
        assertFalse(hints.isActive());
        // Nothing may throw after a failed start.
        hints.reportWorkDuration(1000);
        hints.setSubmitThreads(2, 3);
        hints.close();
    }

    @Test
    public void nullSessionIsANoOp() {
        DecoderHints hints = new DecoderHints((tids, target) -> null, 1, 60, 36);
        hints.close();
        assertFalse(hints.isActive());
        hints.reportWorkDuration(1000);
    }

    @Test
    public void throwingSessionNeverReachesTheCaller() throws Exception {
        FakeSession session = new FakeSession();
        session.throwOnReport = true;
        session.threadsError = new SecurityException("not allowed");
        DecoderHints hints = new DecoderHints((tids, target) -> session, 1, 60, 36);
        for (int i = 0; i < 50; i++) {
            hints.reportWorkDuration(1000);
            hints.setSubmitThreads(2, 0);
        }
        hints.close();
        assertTrue(session.closed.await(0, TimeUnit.SECONDS));
        assertEquals(0, session.reports.size());
    }

    @Test
    public void submitThreadsAreSetOncePerSet() throws Exception {
        FakeSession session = new FakeSession();
        DecoderHints hints = new DecoderHints((tids, target) -> session, 10, 60, 34);
        hints.setSubmitThreads(11, 12);
        hints.setSubmitThreads(11, 12);
        hints.setSubmitThreads(11, 12);
        hints.reportWorkDuration(5);
        assertTrue(session.firstReport.await(2, TimeUnit.SECONDS));
        hints.close();
        assertEquals(1, session.threadSets.size());
        assertArrayEquals(new int[]{10, 11, 12}, session.threadSets.get(0));
    }

    @Test
    public void beforeApi34ANewSessionReplacesTheOld() throws Exception {
        FakeSession first = new FakeSession();
        FakeSession second = new FakeSession();
        List<int[]> created = Collections.synchronizedList(new ArrayList<>());
        DecoderHints hints = new DecoderHints((tids, target) -> {
            created.add(tids);
            return created.size() == 1 ? first : second;
        }, 10, 60, 33);
        hints.setSubmitThreads(11, 0);
        hints.reportWorkDuration(5);
        assertTrue(second.firstReport.await(2, TimeUnit.SECONDS));
        hints.close();
        assertEquals(2, created.size());
        assertArrayEquals(new int[]{10, 11}, created.get(1));
        assertTrue("old session closed", first.closed.await(0, TimeUnit.SECONDS));
        assertTrue("new session closed", second.closed.await(0, TimeUnit.SECONDS));
        assertEquals(0, first.threadSets.size());
    }

    @Test
    public void submitWorkSumsUntilTakenAndTracksTheLatestSecondThread() {
        DecoderHints.SubmitWork work = new DecoderHints.SubmitWork();
        work.add(5, 100);
        work.add(6, 50);
        work.add(5, -3); // a clock step back is not work
        work.add(7, 10); // a third thread replaces the second
        assertEquals(5, work.threadId());
        assertEquals(7, work.secondThreadId());
        assertEquals(160, work.take());
        assertEquals(0, work.take());
    }
}
