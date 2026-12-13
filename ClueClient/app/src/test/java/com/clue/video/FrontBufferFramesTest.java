package com.clue.video;

import static com.clue.video.FrontBufferFrames.supports;
import static org.junit.Assert.*;

import org.junit.Test;

public class FrontBufferFramesTest {
    @Test
    public void fullScreenSdrUsesFrontBufferOnEveryStream() {
        assertTrue(supports(true, false));
        assertFalse(supports(false, false));
        assertFalse(supports(true, true));
        assertTrue(supports(true, false));
    }

    @Test
    public void neverHasTwoPendingOrClearsTheSlotOnAStaleCallback() {
        FrontBufferFrames frames = new FrontBufferFrames();
        assertFalse(frames.acquired(0));
        assertTrue(frames.offer(101));
        assertFalse(frames.offer(102));
        assertFalse(frames.acquired(102));
        assertTrue(frames.acquired(101));
        assertTrue(frames.offer(103));
        assertFalse(frames.acquired(101));
        assertFalse(frames.offer(104));
        assertTrue(frames.acquired(103));
        assertEquals(2, frames.dropped());
    }

    @Test
    public void stallDetectionDoesNotDependOnTheNumberOfDroppedOutputs() {
        FrontBufferFrames frames = new FrontBufferFrames();
        long t = 1_000_000_000L;
        assertFalse(frames.stalled(t));
        assertTrue(frames.offer(t));
        assertFalse(frames.offer(t + 99_000_000L));
        assertFalse(frames.stalled(t + 99_999_999L));
        assertTrue(frames.stalled(t + 100_000_000L));
        assertTrue(frames.acquired(t));
        assertFalse(frames.stalled(t + 500_000_000L));
    }
}
