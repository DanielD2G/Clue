package com.clue.video;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class Vbc2CadenceTest {
    @Test
    public void slowerPanelConsumesLatestDecodedFrameAndFlushesTheLastOne() {
        Vbc2Cadence cadence = new Vbc2Cadence();
        cadence.setSourceRate(165);
        cadence.setDisplayRate(120.00001f);
        long t = 1_000_000_000L;
        int next = 0, newest = -1, last = -1, posts = 0;
        // Simulate the render loop. Every arriving delta is decoded. The latest
        // output is posted on expiry even when the source stops changing.
        while (next < 165 || newest != last) {
            long arrival = next < 165 ? 1_000_000_000L + next * 1_000_000_000L / 165 : Long.MAX_VALUE;
            long deadline = newest != last ? t + cadence.remainingNs(t) : Long.MAX_VALUE;
            if (arrival <= deadline) {
                t = arrival;
                newest = next++;
            } else {
                t = deadline;
            }
            if (cadence.remainingNs(t) == 0) {
                cadence.posted(t, t + 1_000_000L);
                last = newest;
                posts++;
            }
        }
        assertEquals(165, next);
        assertEquals(164, last);
        assertEquals(121, posts);
        assertEquals(2_000_000_000L, t, 100);
    }

    @Test
    public void matchingPanelDoesNotHoldFramesAfterModeChange() {
        Vbc2Cadence cadence = new Vbc2Cadence();
        cadence.setSourceRate(165);
        cadence.setDisplayRate(120f);
        cadence.posted(2_000_000_000L, 2_000_000_000L + 1_000_000L);
        assertEquals(8_333_333L, cadence.remainingNs(2_000_000_000L));
        cadence.setDisplayRate(165f);
        assertEquals(0, cadence.remainingNs(2_000_000_000L));
        cadence.posted(2_000_000_001L, 2_000_000_001L + 1_000_000L);
        assertEquals(0, cadence.remainingNs(2_000_000_002L));
    }

    @Test
    public void blockedWindowGetsOneRefreshToDrainEvenAt165Hz() {
        Vbc2Cadence cadence = new Vbc2Cadence();
        cadence.setSourceRate(165);
        cadence.setDisplayRate(165);
        cadence.posted(1_000_000_000L, 1_005_000_000L);
        assertEquals(6_060_606L, cadence.remainingNs(1_005_000_000L));
        assertEquals(0, cadence.remainingNs(1_011_060_606L));
        cadence.posted(1_011_060_606L, 1_012_000_000L);
        assertEquals(0, cadence.remainingNs(1_012_000_000L));
    }

    @Test
    public void negotiatedSourceRateControlsPacing() {
        Vbc2Cadence cadence = new Vbc2Cadence();
        cadence.setSourceRate(60);
        cadence.setDisplayRate(90);
        cadence.posted(1_000_000_000L, 1_001_000_000L);
        assertEquals(0, cadence.remainingNs(1_001_000_000L));
        cadence.setDisplayRate(30);
        cadence.posted(2_000_000_000L, 2_001_000_000L);
        assertEquals(32_333_333L, cadence.remainingNs(2_001_000_000L));
    }

    @Test
    public void latePostsDoNotAccumulateAfterIdle() {
        Vbc2Cadence cadence = new Vbc2Cadence();
        cadence.setSourceRate(165);
        cadence.setDisplayRate(120f);
        cadence.posted(1_000_000_000L, 1_000_000_000L + 1_000_000L);
        assertEquals(0, cadence.remainingNs(3_000_000_000L));
        cadence.posted(3_000_000_000L, 3_000_000_000L + 1_000_000L);
        assertEquals(8_333_333L, cadence.remainingNs(3_000_000_000L));
    }
}
