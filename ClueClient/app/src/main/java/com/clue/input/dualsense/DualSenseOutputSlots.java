package com.clue.input.dualsense;

/**
 * What waits to be written to a DualSense: one slot per kind of output (trigger effects, light
 * bar, player lights, rumble). A newer value replaces an unsent older one, so at most four reports
 * are ever pending and a slow pad drops stale feedback instead of building a backlog.
 *
 * Producers (the control stream's callback thread, the controller handler) only copy a few bytes
 * under {@link #lock}. The driver's output thread waits here and writes the report outside the
 * lock. The driver's input thread never touches this class, so a slow or stuck USB write can
 * never hold a controller input report back.
 *
 * Nothing allocates after construction.
 */
final class DualSenseOutputSlots {
    private final Object lock = new Object();
    private boolean stopped;

    private int triggerSides;
    private byte triggerTypeLeft, triggerTypeRight;
    private final byte[] triggerLeft = new byte[DualSenseReport.EFFECT_SIZE];
    private final byte[] triggerRight = new byte[DualSenseReport.EFFECT_SIZE];

    private boolean ledPending;
    private byte ledRed, ledGreen, ledBlue;

    private boolean playerPending;
    private int playerNumber;

    private boolean rumblePending;
    private short rumbleLow, rumbleHigh;

    /**
     * Keeps the host's trigger effects (control message 0x5503). Flags 0x08 and 0x04 name the left
     * and right trigger; an effect for one trigger replaces an unsent one for the same trigger and
     * leaves the other trigger's. Returns false, keeping nothing, for flags that name no trigger or
     * an effect of the wrong size. The arrays are copied before this returns.
     */
    boolean offerTriggers(int eventFlags, byte typeLeft, byte typeRight, byte[] left, byte[] right) {
        int sides = eventFlags & (DualSenseReport.LEFT_TRIGGER | DualSenseReport.RIGHT_TRIGGER);
        boolean leftValid = left != null && left.length >= DualSenseReport.EFFECT_SIZE;
        boolean rightValid = right != null && right.length >= DualSenseReport.EFFECT_SIZE;
        if (sides == 0 || ((sides & DualSenseReport.LEFT_TRIGGER) != 0 && !leftValid) ||
                ((sides & DualSenseReport.RIGHT_TRIGGER) != 0 && !rightValid)) {
            return false;
        }
        synchronized (lock) {
            if (stopped) {
                return false;
            }
            if ((sides & DualSenseReport.LEFT_TRIGGER) != 0) {
                triggerTypeLeft = typeLeft;
                System.arraycopy(left, 0, triggerLeft, 0, DualSenseReport.EFFECT_SIZE);
            }
            if ((sides & DualSenseReport.RIGHT_TRIGGER) != 0) {
                triggerTypeRight = typeRight;
                System.arraycopy(right, 0, triggerRight, 0, DualSenseReport.EFFECT_SIZE);
            }
            triggerSides |= sides;
            lock.notifyAll();
        }
        return true;
    }

    void offerLed(byte r, byte g, byte b) {
        synchronized (lock) {
            if (!stopped) {
                ledRed = r;
                ledGreen = g;
                ledBlue = b;
                ledPending = true;
                lock.notifyAll();
            }
        }
    }

    void offerPlayer(int number) {
        synchronized (lock) {
            if (!stopped) {
                playerNumber = number;
                playerPending = true;
                lock.notifyAll();
            }
        }
    }

    void offerRumble(short low, short high) {
        synchronized (lock) {
            if (!stopped) {
                rumbleLow = low;
                rumbleHigh = high;
                rumblePending = true;
                lock.notifyAll();
            }
        }
    }

    /** Wakes the output thread for good; later offers are dropped. */
    void stop() {
        synchronized (lock) {
            stopped = true;
            lock.notifyAll();
        }
    }

    /**
     * Waits until something is pending, then writes the next report into {@code report}. Trigger
     * effects go first, then the light bar, the player lights and rumble. Returns false once
     * stopped.
     */
    boolean awaitNext(DualSenseReport.Output output, byte[] report) throws InterruptedException {
        synchronized (lock) {
            while (true) {
                if (stopped) {
                    return false;
                }
                if (takeLocked(output, report)) {
                    return true;
                }
                lock.wait();
            }
        }
    }

    /** Like {@link #awaitNext} without waiting: false when nothing is pending or once stopped. */
    boolean pollNext(DualSenseReport.Output output, byte[] report) {
        synchronized (lock) {
            return !stopped && takeLocked(output, report);
        }
    }

    private boolean takeLocked(DualSenseReport.Output output, byte[] report) {
        while (triggerSides != 0) {
            int sides = triggerSides;
            triggerSides = 0;
            if (output.adaptiveTriggers(report, sides, triggerTypeLeft, triggerTypeRight, triggerLeft, triggerRight)) {
                return true;
            }
        }
        if (ledPending) {
            ledPending = false;
            output.led(report, ledRed, ledGreen, ledBlue);
            return true;
        }
        if (playerPending) {
            playerPending = false;
            output.player(report, playerNumber);
            return true;
        }
        if (rumblePending) {
            rumblePending = false;
            output.rumble(report, rumbleLow, rumbleHigh);
            return true;
        }
        return false;
    }
}
