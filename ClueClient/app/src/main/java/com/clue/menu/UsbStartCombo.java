package com.clue.menu;

/**
 * {@link ControllerMenuCombo} for a pad on Clue's USB driver, which reports whole states instead of
 * key events: the caller passes Start's edges. Owned by the pad's input thread; no allocation.
 */
public final class UsbStartCombo {
    private long downTime;
    private long upTime;
    private boolean pending;

    /** Start went down at {@code now} (ms). */
    public void down(long now) {
        downTime = now;
        pending = ControllerMenuCombo.isBackMenuPending(now, upTime);
    }

    /** Start went up at {@code now} (ms): whether this release opens the game menu. */
    public boolean up(long now, int longPressMs) {
        upTime = now;
        boolean open = pending && ControllerMenuCombo.isLongPress(now, downTime, longPressMs);
        pending = false;
        return open;
    }
}
