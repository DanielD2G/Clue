package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PcPresenceTest {
    @Test
    public void aPcIsOfflineAfterTwoFailedPollsInARow() {
        assertFalse(PcPresence.offlineAfter(1));
        assertTrue(PcPresence.offlineAfter(2));
        assertTrue(PcPresence.offlineAfter(5));
    }

    @Test
    public void aPcNotShownOnlineIsOfflineAfterOneFailedPoll() {
        // Opening the app with the PC asleep: its state is unknown, and the first failure says so,
        // instead of showing it online for a second poll timeout
        assertTrue(PcPresence.offlineAfter(1, false));
        // A PC shown online still needs the confirming poll, so a lost packet doesn't flip it
        assertFalse(PcPresence.offlineAfter(1, true));
        assertTrue(PcPresence.offlineAfter(2, true));
    }

    @Test
    public void aFirstFailureIsConfirmedAtOnce() {
        // The confirming poll goes out right away, so a PC that went to sleep shows asleep
        // within two poll timeouts instead of four timeouts and three poll periods
        assertEquals(0, PcPresence.delayAfterPoll(1));
    }

    @Test
    public void otherwiseThePollPeriodIsKept() {
        assertEquals(PcPresence.POLL_PERIOD_MS, PcPresence.delayAfterPoll(0));
        // Already offline: no tight loop of failing polls
        assertEquals(PcPresence.POLL_PERIOD_MS, PcPresence.delayAfterPoll(2));
        assertEquals(PcPresence.POLL_PERIOD_MS, PcPresence.delayAfterPoll(7));
    }

    @Test
    public void onlyTheFirstPollOfAnOnlinePcGetsTheLongTimeouts() {
        assertTrue(PcPresence.likelyOnline(true, true, 0));
        // The confirming poll after a failure uses the short timeouts
        assertFalse(PcPresence.likelyOnline(true, true, 1));
        assertFalse(PcPresence.likelyOnline(false, true, 0));
        assertFalse(PcPresence.likelyOnline(true, false, 0));
    }

    @Test
    public void aPcGoingAwayIsHeldOfflineForTheWindowOnly() {
        long until = PcPresence.leavingUntil(1_000);
        assertEquals(1_000 + PcPresence.LEAVING_MS, until);
        assertTrue(PcPresence.isLeaving(1_001, until));
        assertTrue(PcPresence.isLeaving(until - 1, until));
        assertFalse(PcPresence.isLeaving(until, until));
        assertFalse(PcPresence.isLeaving(5_000, PcPresence.NOT_LEAVING));
    }

    @Test
    public void answersWhileAPcGoesAwayAreIgnored() {
        PcPresence.Departures d = new PcPresence.Departures();
        d.leaving("pc", 1_000);
        // The PC still answers for a few seconds on its way to sleep
        assertTrue(d.holdOffline("pc", 2_000));
        assertTrue(d.holdOffline("PC", 3_000)); // UUIDs compare without case
        assertFalse(d.holdOffline("other", 2_000));
    }

    @Test
    public void aFailedPollEndsTheHold() {
        PcPresence.Departures d = new PcPresence.Departures();
        d.leaving("pc", 1_000);
        d.unreachable("pc");
        // It went away: its next answer is the PC back
        assertFalse(d.holdOffline("pc", 2_000));
    }

    @Test
    public void aWakeEndsTheHold() {
        PcPresence.Departures d = new PcPresence.Departures();
        d.leaving("pc", 1_000);
        d.clear("pc");
        assertFalse(d.holdOffline("pc", 2_000));
    }

    @Test
    public void theHoldEndsOnItsOwnAfterTheWindow() {
        PcPresence.Departures d = new PcPresence.Departures();
        d.leaving("pc", 1_000);
        // Restart refused, or a sleep the PC never did: the answers count again
        assertFalse(d.holdOffline("pc", 1_000 + PcPresence.LEAVING_MS));
        assertFalse(d.holdOffline("pc", 2_000)); // and the expired entry is gone
    }
}
