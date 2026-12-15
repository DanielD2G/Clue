package com.clue.audio;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;

public class MicrophoneTest {

    @Test
    public void stopWaitsAShortBoundedTime() {
        assertTrue(Microphone.STOP_WAIT_MS > 0 && Microphone.STOP_WAIT_MS <= 500);
    }

    @Test
    public void joinGivesUpOnAStuckThread() throws InterruptedException {
        // A capture thread stuck in a read that never returns
        CountDownLatch release = new CountDownLatch(1);
        Thread stuck = new Thread(() -> {
            try {
                release.await();
            } catch (InterruptedException ignored) {
            }
        });
        stuck.start();
        long start = System.nanoTime();
        assertFalse(Microphone.joinWithin(stuck, 100));
        long waitedMs = (System.nanoTime() - start) / 1_000_000L;
        assertTrue("waited " + waitedMs + " ms", waitedMs >= 90 && waitedMs < 1000);
        release.countDown();
        stuck.join();
    }

    @Test
    public void joinReturnsAsSoonAsTheThreadEnds() {
        Thread quick = new Thread(() -> { });
        quick.start();
        assertTrue(Microphone.joinWithin(quick, 5000));
    }

    @Test
    public void anInterruptDoesNotCutTheWaitShortAndIsKept() {
        CountDownLatch release = new CountDownLatch(1);
        Thread stuck = new Thread(() -> {
            try {
                release.await();
            } catch (InterruptedException ignored) {
            }
        });
        stuck.start();
        Thread.currentThread().interrupt();
        long start = System.nanoTime();
        assertFalse(Microphone.joinWithin(stuck, 100));
        assertTrue((System.nanoTime() - start) / 1_000_000L >= 90);
        assertTrue(Thread.interrupted()); // kept for the caller, and cleared here
        release.countDown();
    }
}
