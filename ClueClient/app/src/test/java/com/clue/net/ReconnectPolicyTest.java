package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ReconnectPolicyTest {
    @Test
    public void delaysFollowTheBudgetThenStop() {
        ReconnectPolicy p = new ReconnectPolicy();
        long now = 1_000_000;
        long[] expected = {1000, 2000, 4000, 8000, 12000};
        for (int i = 0; i < expected.length; i++) {
            long delay = p.nextDelayMs(now, -1);
            assertEquals(expected[i], delay);
            assertEquals(i + 1, p.attempts());
            now += delay + 500; // the attempt itself takes a moment and fails
        }
        assertEquals(-1, p.nextDelayMs(now, -1));
        assertEquals(ReconnectPolicy.MAX_ATTEMPTS, p.attempts());
    }

    @Test
    public void noAttemptMayEndOutsideTheWindow() {
        ReconnectPolicy p = new ReconnectPolicy();
        long start = 10_000;
        assertEquals(1000, p.nextDelayMs(start, -1));
        // 55 s later, the next 2 s delay would end at 57 s: still inside
        assertEquals(2000, p.nextDelayMs(start + 55_000, -1));
        // at 57 s, the next 4 s delay would end at 61 s: outside the minute
        assertEquals(-1, p.nextDelayMs(start + 57_000, -1));
    }

    @Test
    public void aStableConnectionGetsAFreshBudget() {
        ReconnectPolicy p = new ReconnectPolicy();
        long now = 0;
        p.nextDelayMs(now, -1);
        p.nextDelayMs(now + 2000, -1);
        assertEquals(2, p.attempts());
        // the reconnect worked at 5 s and the stream stayed up for 30 s
        long connectedAt = 5000;
        now = connectedAt + ReconnectPolicy.STABLE_MS;
        assertEquals(1000, p.nextDelayMs(now, connectedAt));
        assertEquals(1, p.attempts());
    }

    @Test
    public void aShortLivedConnectionKeepsSpendingTheSameBudget() {
        ReconnectPolicy p = new ReconnectPolicy();
        long now = 0;
        assertEquals(1000, p.nextDelayMs(now, -1));
        // reconnected at 2 s, dropped again at 10 s: not stable, so the budget continues
        assertEquals(2000, p.nextDelayMs(10_000, 2000));
        assertEquals(2, p.attempts());
    }

    @Test
    public void aClockGoingBackwardsGivesUp() {
        ReconnectPolicy p = new ReconnectPolicy();
        p.nextDelayMs(50_000, -1);
        assertEquals(-1, p.nextDelayMs(40_000, -1));
    }

    @Test
    public void onlyTransportFailuresAfterVideoRetry() {
        // quiet media path
        assertTrue(ReconnectPolicy.isRetryable(-100, true));
        assertTrue(ReconnectPolicy.isRetryable(-101, true));
        assertTrue(ReconnectPolicy.isRetryable(-102, true));
        // ENet disconnect and socket errors
        assertTrue(ReconnectPolicy.isRetryable(-1, true));
        assertTrue(ReconnectPolicy.isRetryable(101, true)); // ENETUNREACH
        assertTrue(ReconnectPolicy.isRetryable(110, true)); // ETIMEDOUT
        // graceful end, protected content, conversion failure, host termination reasons
        assertFalse(ReconnectPolicy.isRetryable(0, true));
        assertFalse(ReconnectPolicy.isRetryable(-103, true));
        assertFalse(ReconnectPolicy.isRetryable(-104, true));
        assertFalse(ReconnectPolicy.isRetryable(0x800e9403, true));
        // a stream that never showed video does not retry, whatever the code
        assertFalse(ReconnectPolicy.isRetryable(-100, false));
        assertFalse(ReconnectPolicy.isRetryable(101, false));
    }
}
