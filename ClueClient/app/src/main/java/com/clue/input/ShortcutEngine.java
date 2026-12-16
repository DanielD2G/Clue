package com.clue.input;

/**
 * Watches one controller's buttons for the shortcuts ({@link Shortcut}, indexed by action, see
 * {@link Shortcuts}). Fed the buttons held each time they change; a Together shortcut fires from
 * {@link #update}, a hold from {@link #expire} when its timer runs out. The buttons themselves are
 * never held back: the caller sends them to the PC as they come, and only acts on what fires.
 *
 * <ul>
 *   <li>A shortcut's set matches only while it is exactly the buttons held, so overlapping sets
 *   (Start alone, Start + Select + LB + RB) never both fire.</li>
 *   <li>Once a shortcut fires, nothing else fires until the buttons change.</li>
 *   <li>Of the holds the buttons arm, the one that ends first runs the timer.</li>
 * </ul>
 *
 * Nothing allocates. An unchanged mask returns at once. {@link #update} runs on the pad's input
 * thread, {@link #expire} on the timer's; both are synchronized, and each holds the lock for a few
 * comparisons only (the timer calls are a Handler post or removal), so the input thread never waits
 * on anything longer. Plain Java, JUnit-tested.
 */
public final class ShortcutEngine {
    /** The single timer of one engine; the caller posts one prebuilt Runnable that calls {@link #expire}. */
    public interface Timer {
        /** Run at {@code uptimeMs} (replacing any pending run). */
        void schedule(long uptimeMs);

        void cancel();
    }

    public static final int NONE = -1;
    private static final long NEVER = Long.MIN_VALUE;

    private final Timer timer;
    private Shortcut[] shortcuts = new Shortcut[0];
    private long[] releasedAt = new long[0]; // per action: when its set stopped being held

    private int mask;
    private boolean used;            // a shortcut fired since the buttons last changed
    private int pending = NONE;      // the hold whose timer runs
    private long deadline;

    public ShortcutEngine(Timer timer) {
        this.timer = timer;
    }

    /** The shortcuts by action (null entries unassigned). Set up once, before input comes. */
    public synchronized void configure(Shortcut[] byAction) {
        shortcuts = byAction != null ? byAction : new Shortcut[0];
        releasedAt = new long[shortcuts.length];
        java.util.Arrays.fill(releasedAt, NEVER);
        cancelPending();
        mask = 0;
        used = false;
    }

    /** The buttons last fed. */
    public synchronized int mask() {
        return mask;
    }

    /**
     * The buttons held now ({@link Shortcut} bits; others are ignored), at {@code now} (uptime ms).
     * Returns the action of a Together shortcut that fires, or {@link #NONE}.
     */
    public synchronized int update(int buttons, long now) {
        buttons &= Shortcut.BUTTONS;
        if (buttons == mask) {
            return NONE;
        }
        int was = mask;
        mask = buttons;
        used = false;
        cancelPending();

        int fire = NONE;
        int hold = NONE;
        long holdAt = Long.MAX_VALUE;
        for (int i = 0; i < shortcuts.length; i++) {
            Shortcut s = shortcuts[i];
            if (s == null) {
                continue;
            }
            if (was == s.buttons) {
                releasedAt[i] = now; // the set was held and now isn't: a tap's release
            }
            if (buttons != s.buttons) {
                continue;
            }
            switch (s.gesture) {
                case Shortcut.TOGETHER:
                    if (fire == NONE) {
                        fire = i;
                    }
                    break;
                case Shortcut.TAP_HOLD:
                    if (releasedAt[i] == NEVER || now - releasedAt[i] > Shortcut.TAP_GAP_MS) {
                        break;
                    }
                    // fall through: the second press of a tap
                case Shortcut.HOLD:
                    if (now + s.holdMs < holdAt) {
                        hold = i;
                        holdAt = now + s.holdMs;
                    }
                    break;
                default:
                    break;
            }
        }
        if (fire != NONE) {
            used = true;
            return fire;
        }
        if (hold != NONE) {
            pending = hold;
            deadline = holdAt;
            timer.schedule(holdAt);
        }
        return NONE;
    }

    /**
     * The timer ran, at {@code now}: the action of the hold that ends, or {@link #NONE} when the
     * buttons changed since (or the timer came early, and is set again).
     */
    public synchronized int expire(long now) {
        if (pending == NONE || used) {
            return NONE;
        }
        if (now < deadline) {
            timer.schedule(deadline);
            return NONE;
        }
        int action = pending;
        pending = NONE;
        used = true;
        return action;
    }

    /** Forget the buttons and any hold (the pad went to another window, or away). */
    public synchronized void reset() {
        cancelPending();
        mask = 0;
        used = false;
        java.util.Arrays.fill(releasedAt, NEVER);
    }

    private void cancelPending() {
        if (pending != NONE) {
            pending = NONE;
            timer.cancel();
        }
    }
}
