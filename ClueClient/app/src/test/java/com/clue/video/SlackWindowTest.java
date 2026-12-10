/*
 * The window cases follow client/protocol/core/src/phase_lock/tests.rs in Rubylight,
 * https://github.com/RamazanKara/Rubylight
 * Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
 * Modified for Clue: translated from Rust to Java, plus tests of the half-second cadence.
 */
package com.clue.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SlackWindowTest {
    private static final long PERIOD = 8_333_333L; // 120.00 Hz
    private static final long SIXTY = 16_666_667L;

    @Test
    public void reportsTheEarlyEdge() {
        SlackWindow w = new SlackWindow();
        for (int i = 0; i < 100; i++) {
            w.push(3_000_000L + i * 10_000L, PERIOD); // 3.00 to 3.99 ms
        }
        assertTrue(w.report(10));
        assertEquals(100, w.frames);
        assertEquals(PERIOD, w.reportPeriodNs);
        assertTrue(String.valueOf(w.leadNs), Math.abs(w.leadNs - 3_100_000L) <= 20_000L);
        assertTrue(String.valueOf(w.spreadNs), Math.abs(w.spreadNs - 800_000L) <= 20_000L);
        assertEquals(0, w.size());
        assertFalse("the window starts over after a report", w.report(1));
    }

    @Test
    public void aClusterStraddlingTheLatchReadsAsSlightlyLate() {
        // Half the frames make the latch with 0.2 ms to spare, half miss it by 0.2 ms
        SlackWindow w = new SlackWindow();
        for (int i = 0; i < 50; i++) {
            w.push(200_000L + i, PERIOD);
            w.push(PERIOD - 200_000L - i, PERIOD);
        }
        assertTrue(w.report(10));
        assertTrue(String.valueOf(w.leadNs), w.leadNs < 0 && w.leadNs > -300_000L);
        assertTrue(String.valueOf(w.spreadNs), w.spreadNs < 500_000L);
    }

    @Test
    public void aRefreshRateChangeRestartsTheWindow() {
        SlackWindow w = new SlackWindow();
        w.push(1_000_000L, PERIOD);
        w.push(1_000_000L, SIXTY);
        assertEquals(1, w.size());
        assertTrue(w.report(1));
        assertEquals(SIXTY, w.reportPeriodNs);
    }

    @Test
    public void ignoresFramesWithoutAPeriodAndBeyondCapacity() {
        SlackWindow w = new SlackWindow();
        w.push(1_000_000L, 0);
        assertEquals(0, w.size());
        for (int i = 0; i < SlackWindow.CAPACITY + 10; i++) {
            w.push(1_000_000L, PERIOD);
        }
        assertEquals(SlackWindow.CAPACITY, w.size());
    }

    private static void fill(SlackWindow w, long period) {
        for (int i = 0; i < 30; i++) {
            w.push(2_000_000L + (i % 10) * 400_000L, period);
        }
    }

    @Test
    public void theExtraRoomNeedsAFrameForNearlyEveryRefresh() {
        SlackWindow w = new SlackWindow();
        fill(w, SIXTY);
        assertTrue(w.report(10));
        long plainLead = w.leadNs, plainSpread = w.spreadNs;
        int plainFrames = w.frames;

        // 30 frames in half a second on a 60 Hz screen: one per refresh
        fill(w, SIXTY);
        assertTrue(w.reportOver(10, 500_000_000L));
        assertEquals(plainLead - plainSpread / 4, w.leadNs);
        assertEquals(plainSpread, w.spreadNs);
        assertEquals(plainFrames, w.frames);

        // The same frames on a 120 Hz screen are one per two refreshes: no extra room
        fill(w, PERIOD);
        assertTrue(w.reportOver(10, 500_000_000L));
        long halfLead = w.leadNs;
        fill(w, PERIOD);
        assertTrue(w.report(10));
        assertEquals(w.leadNs, halfLead);

        // Unknown elapsed time: the plain report
        fill(w, SIXTY);
        assertTrue(w.reportOver(10, 0));
        assertEquals(plainLead, w.leadNs);
    }

    @Test
    public void theExtraRoomKeepsAWideClusterInsideHalfARefresh() {
        SlackWindow a = new SlackWindow(), b = new SlackWindow();
        for (int i = 0; i < 30; i++) {
            a.push(1_000_000L + (i % 10) * 900_000L, SIXTY);
            b.push(1_000_000L + (i % 10) * 900_000L, SIXTY);
        }
        assertTrue(a.report(10));
        assertTrue(b.reportOver(10, 500_000_000L));
        assertTrue(a.spreadNs >= 7_000_000L);
        assertEquals(a.leadNs, b.leadNs);
    }

    @Test
    public void offersAReportEveryHalfSecondFromTenFrames() {
        SlackWindow w = new SlackWindow();
        long now = 1000;
        // 9 frames in the first half second (8 before the deadline): not enough
        for (int i = 0; i < 8; i++) {
            assertFalse(w.offer(2_000_000L, PERIOD, now));
            now += 50;
        }
        assertFalse("too few frames", w.offer(2_000_000L, PERIOD, 1500));
        // A full half second at 120 fps
        now = 1500;
        boolean ready = false;
        for (int i = 0; i < 70 && !ready; i++) {
            now += 8;
            ready = w.offer(2_000_000L + (i % 4) * 100_000L, PERIOD, now);
        }
        assertTrue(ready);
        assertTrue(now >= 2000);
        assertTrue(w.frames >= 10);
        assertEquals(PERIOD, w.reportPeriodNs);
    }

    @Test
    public void wrapsIntoHalfAPeriodEitherSide() {
        assertEquals(0, SlackWindow.wrapHalf(PERIOD, PERIOD));
        assertEquals(PERIOD / 2, SlackWindow.wrapHalf(PERIOD / 2, PERIOD));
        assertEquals(-(PERIOD / 2), SlackWindow.wrapHalf(PERIOD / 2 + 1, PERIOD));
        assertEquals(-1, SlackWindow.wrapHalf(-1, PERIOD));
        assertEquals(1_500_000L, SlackWindow.targetNs(1_500_000L, 1_000_000L, PERIOD));
        assertEquals(PERIOD / 3, SlackWindow.targetNs(1_500_000L, 20_000_000L, PERIOD));
    }
}
