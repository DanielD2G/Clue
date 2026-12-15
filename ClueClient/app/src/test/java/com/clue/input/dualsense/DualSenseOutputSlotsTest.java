package com.clue.input.dualsense;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class DualSenseOutputSlotsTest {
    private final DualSenseOutputSlots slots = new DualSenseOutputSlots();
    private final DualSenseReport.Output output = new DualSenseReport.Output(true);
    private final byte[] report = new byte[DualSenseReport.OUTPUT_SIZE];

    private static byte[] effect(int first) {
        byte[] e = new byte[DualSenseReport.EFFECT_SIZE];
        e[0] = (byte)first;
        return e;
    }

    @Test
    public void nothingPendingWritesNothing() {
        assertFalse(slots.pollNext(output, report));
    }

    @Test
    public void newerValuesReplaceUnsentOnes() {
        slots.offerRumble((short)0x1000, (short)0x1000);
        slots.offerRumble((short)0x2000, (short)0x3000);
        slots.offerLed((byte)1, (byte)1, (byte)1);
        slots.offerLed((byte)9, (byte)8, (byte)7);

        assertTrue(slots.pollNext(output, report));
        assertEquals(9, report[45]); // the light bar, only its newest colour
        assertTrue(slots.pollNext(output, report));
        assertEquals(0x30, report[3]); // rumble, only its newest value
        assertEquals(0x20, report[4]);
        assertFalse(slots.pollNext(output, report)); // two writes, not four
    }

    @Test
    public void triggerEffectsGoFirstAndMergeBySide() {
        slots.offerRumble((short)1, (short)1);
        assertTrue(slots.offerTriggers(DualSenseReport.LEFT_TRIGGER, (byte)0x21, (byte)0, effect(1), null));
        assertTrue(slots.offerTriggers(DualSenseReport.RIGHT_TRIGGER, (byte)0, (byte)0x26, null, effect(2)));
        assertTrue(slots.offerTriggers(DualSenseReport.LEFT_TRIGGER, (byte)0x22, (byte)0, effect(3), null));

        assertTrue(slots.pollNext(output, report));
        assertEquals(0x0C | 0x02, report[1]); // one report for both triggers
        assertEquals(0x22, report[22]); // the newest left effect
        assertEquals(3, report[23]);
        assertEquals(0x26, report[11]); // the right effect kept
        assertEquals(2, report[12]);

        assertTrue(slots.pollNext(output, report));
        assertEquals(0x02, report[1]); // then rumble, with no trigger flags
        assertFalse(slots.pollNext(output, report));
    }

    @Test
    public void effectsAreCopied() {
        byte[] left = effect(4);
        assertTrue(slots.offerTriggers(DualSenseReport.LEFT_TRIGGER, (byte)1, (byte)0, left, null));
        left[0] = 99; // the native side reuses its array after the callback
        assertTrue(slots.pollNext(output, report));
        assertEquals(4, report[23]);
    }

    @Test
    public void rejectsMalformedEffects() {
        assertFalse(slots.offerTriggers(0, (byte)0, (byte)0, effect(1), effect(1)));
        assertFalse(slots.offerTriggers(DualSenseReport.LEFT_TRIGGER, (byte)0, (byte)0, new byte[3], null));
        assertFalse(slots.offerTriggers(DualSenseReport.RIGHT_TRIGGER, (byte)0, (byte)0, null, null));
        assertFalse(slots.pollNext(output, report));
    }

    @Test
    public void stopDropsEverythingAndWakesTheWriter() throws Exception {
        CountDownLatch waiting = new CountDownLatch(1);
        AtomicBoolean result = new AtomicBoolean(true);
        Thread writer = new Thread(() -> {
            waiting.countDown();
            try {
                result.set(slots.awaitNext(output, new byte[DualSenseReport.OUTPUT_SIZE]));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        writer.start();
        assertTrue(waiting.await(1, TimeUnit.SECONDS));
        slots.stop();
        writer.join(1000);
        assertFalse(writer.isAlive());
        assertFalse(result.get());

        slots.offerRumble((short)1, (short)1);
        assertFalse(slots.offerTriggers(DualSenseReport.LEFT_TRIGGER, (byte)0, (byte)0, effect(1), null));
        assertFalse(slots.pollNext(output, report));
    }

    @Test
    public void awaitWakesOnAnOffer() throws Exception {
        AtomicBoolean result = new AtomicBoolean();
        byte[] written = new byte[DualSenseReport.OUTPUT_SIZE];
        Thread writer = new Thread(() -> {
            try {
                result.set(slots.awaitNext(output, written));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        writer.start();
        slots.offerLed((byte)5, (byte)6, (byte)7);
        writer.join(1000);
        assertFalse(writer.isAlive());
        assertTrue(result.get());
        assertEquals(5, written[45]);
    }
}
