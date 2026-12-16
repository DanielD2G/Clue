package com.clue.menu;

import android.app.Dialog;
import android.graphics.Rect;
import android.os.Handler;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;

/**
 * The game menu for pads on Clue's USB driver (com.clue.input.dualsense). Android never sees those
 * pads, so the menu's window gets no key events from them: {@code ControllerHandler} sends their
 * key edges here ({@link PadMenuKeys}), and this class gives the menu the key events an Android
 * pad would, on the UI thread, the way Android's input pipeline does:
 * <ul>
 *   <li>D-pad keys (and the left stick) first leave touch mode, then move the focus when no view
 *   takes them, and a held direction repeats after Android's key repeat timeout;</li>
 *   <li>A and B fall back to D-pad centre and Back when nothing takes them, as Android's generic
 *   key map does;</li>
 *   <li>Start, LB and RB go as they are (the menu closes on Start and changes tabs on LB / RB).</li>
 * </ul>
 * {@link #open} is read by the driver threads on every report; GameMenu keeps it current.
 */
public final class PadMenu {
    /** What the menu offers: implemented by GameMenu, called on the UI thread. */
    public interface Host {
        boolean isMenuOpen();

        /** The window the pad's keys go to: a confirmation over the menu, or the menu; null when closed. */
        Dialog padKeyTarget();
    }

    private static final int[] KEY_CODES = {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
    };
    // Android's Generic.kcm fallbacks for a key no window takes (0: none)
    private static final int[] FALLBACK_CODES = {
            0, 0, 0, 0, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, 0, 0, 0,
    };
    private static final int[] FOCUS_DIRECTIONS = {
            View.FOCUS_UP, View.FOCUS_DOWN, View.FOCUS_LEFT, View.FOCUS_RIGHT,
    };

    /**
     * Whether the pads drive the menu. The driver threads read it for every report; GameMenu sets
     * it on the UI thread, and a pad's menu shortcut sets it as it asks for the menu, so the reports
     * that follow go nowhere while the menu is being built.
     */
    public volatile boolean open;

    private final Handler main;
    private Host host; // UI thread

    // Key edges from the driver threads, drained on the UI thread. Bounded: a full queue drops.
    private final Object lock = new Object();
    private final int[] queue = new int[64];
    private int queueHead, queueSize;
    private boolean drainPosted;
    private final Runnable drain = this::drain;

    // UI thread
    private final long[] downTimes = new long[PadMenuKeys.COUNT];
    private int fallbackDown; // keys whose press went out as their fallback
    private int repeatKey = -1;
    private int repeatCount;
    private final Runnable repeat = this::repeat;
    private final Rect focusRect = new Rect();

    public PadMenu(Handler main) {
        this.main = main;
    }

    /** UI thread: GameMenu, once. */
    public void setHost(Host host) {
        this.host = host;
        syncOpen();
    }

    /** UI thread: the menu opened, closed, or was asked for; takes its state from the host. */
    public void syncOpen() {
        open = host != null && host.isMenuOpen();
        if (!open) {
            stopRepeat();
            fallbackDown = 0;
        }
    }

    /**
     * A driver thread: keys pressed and released by one report (PadMenuKeys masks). Releases go
     * first, so a roll from one direction to the next repeats the new one. No allocation.
     */
    public void post(int pressed, int released) {
        synchronized (lock) {
            for (int i = 0; i < PadMenuKeys.COUNT; i++) {
                if ((released & (1 << i)) != 0) {
                    enqueue(i << 1);
                }
            }
            for (int i = 0; i < PadMenuKeys.COUNT; i++) {
                if ((pressed & (1 << i)) != 0) {
                    enqueue((i << 1) | 1);
                }
            }
            if (!drainPosted && queueSize > 0) {
                drainPosted = true;
                main.post(drain);
            }
        }
    }

    private void enqueue(int event) {
        if (queueSize < queue.length) {
            queue[(queueHead + queueSize) % queue.length] = event;
            queueSize++;
        }
    }

    private void drain() {
        while (true) {
            int event;
            synchronized (lock) {
                if (queueSize == 0) {
                    drainPosted = false;
                    return;
                }
                event = queue[queueHead];
                queueHead = (queueHead + 1) % queue.length;
                queueSize--;
            }
            key(event >> 1, (event & 1) != 0);
        }
    }

    private Dialog target() {
        Dialog d = open && host != null ? host.padKeyTarget() : null;
        return d != null && d.isShowing() ? d : null;
    }

    private void key(int key, boolean down) {
        Dialog d = target();
        if (d == null) {
            stopRepeat();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (down) {
            downTimes[key] = now;
        }
        boolean direction = key < FOCUS_DIRECTIONS.length;
        if (down) {
            // Android repeats the last key pressed; only a held direction does anything here
            stopRepeat();
            if (direction) {
                repeatKey = key;
                repeatCount = 0;
                main.postDelayed(repeat, ViewConfiguration.getKeyRepeatTimeout());
            }
        } else if (key == repeatKey) {
            stopRepeat();
        }
        deliver(d, key, down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, 0, now);
    }

    private void repeat() {
        int key = repeatKey;
        Dialog d = target();
        if (key < 0 || d == null) {
            stopRepeat();
            return;
        }
        repeatCount++;
        deliver(d, key, KeyEvent.ACTION_DOWN, repeatCount, SystemClock.uptimeMillis());
        main.postDelayed(repeat, ViewConfiguration.getKeyRepeatDelay());
    }

    private void stopRepeat() {
        repeatKey = -1;
        main.removeCallbacks(repeat);
    }

    // What ViewRootImpl does with a key from the input pipeline, without its private parts
    private void deliver(Dialog d, int key, int action, int repeat, long now) {
        Window w = d.getWindow();
        if (w == null) {
            return;
        }
        View decor = w.getDecorView();
        boolean down = action == KeyEvent.ACTION_DOWN;
        boolean direction = key < FOCUS_DIRECTIONS.length;

        // A D-pad key first leaves touch mode, and that is all it does
        if (down && direction && decor.isInTouchMode()) {
            leaveTouchMode(decor);
            return;
        }

        boolean handled = d.dispatchKeyEvent(event(key, KEY_CODES[key], action, repeat, now));

        int fallback = FALLBACK_CODES[key];
        if (fallback != 0) {
            int bit = 1 << key;
            if (down && repeat == 0) {
                if (!handled) {
                    fallbackDown |= bit;
                    d.dispatchKeyEvent(event(key, fallback, action, 0, now));
                } else {
                    fallbackDown &= ~bit;
                }
            } else if (!down && (fallbackDown & bit) != 0) {
                fallbackDown &= ~bit;
                d.dispatchKeyEvent(event(key, fallback, action, 0, now));
            }
        }

        if (!handled && down && direction) {
            moveFocus(decor, FOCUS_DIRECTIONS[key]);
        }
    }

    private KeyEvent event(int key, int code, int action, int repeat, long now) {
        return new KeyEvent(downTimes[key], now, action, code, repeat, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_GAMEPAD);
    }

    // ViewRootImpl.leaveTouchMode: the focused view keeps the focus, else the window's default view
    // takes it. requestFocusFromTouch() is the public way out of touch mode.
    private static void leaveTouchMode(View decor) {
        View focused = decor.findFocus();
        if (focused != null) {
            focused.requestFocusFromTouch();
            return;
        }
        decor.requestFocusFromTouch();
        decor.restoreDefaultFocus();
    }

    // ViewRootImpl.performFocusNavigation
    private void moveFocus(View decor, int direction) {
        View focused = decor.findFocus();
        if (focused == null) {
            decor.restoreDefaultFocus();
            return;
        }
        View next = focused.focusSearch(direction);
        if (next == null || next == focused) {
            return;
        }
        focusRect.setEmpty();
        focused.getFocusedRect(focusRect);
        if (decor instanceof ViewGroup) {
            ((ViewGroup) decor).offsetDescendantRectToMyCoords(focused, focusRect);
            ((ViewGroup) decor).offsetRectIntoDescendantCoords(next, focusRect);
        }
        if (next.requestFocus(direction, focusRect)) {
            next.playSoundEffect(SoundEffectConstants.getContantForFocusDirection(direction));
        }
    }
}
