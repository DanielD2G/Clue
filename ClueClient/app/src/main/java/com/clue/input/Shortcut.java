package com.clue.input;

import android.view.KeyEvent;

import com.limelight.nvstream.input.ControllerPacket;

/**
 * One controller shortcut: a set of buttons and a gesture. Immutable; plain Java (the key codes are
 * compile-time constants), so it is JUnit-tested.
 * <ul>
 *   <li>{@link #TOGETHER}: the buttons are down at once. Fires as the set becomes complete; at
 *   least two buttons.</li>
 *   <li>{@link #HOLD}: the set is held {@link #holdMs}. Fires when the time is reached, while
 *   still held.</li>
 *   <li>{@link #TAP_HOLD}: the set is tapped, pressed again within {@link #TAP_GAP_MS} of the
 *   release and held {@link #holdMs}. Fires when the time is reached.</li>
 * </ul>
 * A set matches only while it is exactly the buttons held ({@link ShortcutEngine}).
 *
 * The buttons are ControllerPacket flags, plus {@link #LT} and {@link #RT} for the triggers pressed
 * past {@link #TRIGGER_THRESHOLD}. Stored as {@code "<hex buttons>:<gesture>:<ms>"} ({@link #encode}).
 */
public final class Shortcut {
    public static final int TOGETHER = 0;
    public static final int HOLD = 1;
    public static final int TAP_HOLD = 2;

    /** The second press of a tap-then-hold comes within this of the tap's release (Artemis' menu combo). */
    public static final int TAP_GAP_MS = 200;
    public static final int MIN_HOLD_MS = 500;
    public static final int MAX_HOLD_MS = 5000;
    public static final int HOLD_STEP_MS = 250;

    /** The triggers, as buttons: bits ControllerPacket leaves free. */
    public static final int LT = 1 << 24;
    public static final int RT = 1 << 25;
    /** How far a trigger goes down (0..1) before it counts as held. */
    public static final float TRIGGER_THRESHOLD = 0.5f;

    // The buttons a shortcut can use, in the order a summary names them
    private static final int[] ORDER = {
            ControllerPacket.PLAY_FLAG, ControllerPacket.BACK_FLAG, ControllerPacket.SPECIAL_BUTTON_FLAG,
            ControllerPacket.LB_FLAG, ControllerPacket.RB_FLAG, LT, RT,
            ControllerPacket.A_FLAG, ControllerPacket.B_FLAG, ControllerPacket.X_FLAG, ControllerPacket.Y_FLAG,
            ControllerPacket.LS_CLK_FLAG, ControllerPacket.RS_CLK_FLAG,
            ControllerPacket.UP_FLAG, ControllerPacket.DOWN_FLAG, ControllerPacket.LEFT_FLAG, ControllerPacket.RIGHT_FLAG,
            ControllerPacket.PADDLE1_FLAG, ControllerPacket.PADDLE2_FLAG, ControllerPacket.PADDLE3_FLAG,
            ControllerPacket.PADDLE4_FLAG,
    };
    // Button names, the same in every language (as printed on the pads)
    private static final String[] NAMES = {
            "Start", "Select", "Guide", "LB", "RB", "LT", "RT", "A", "B", "X", "Y", "L3", "R3",
            "↑", "↓", "←", "→", "P1", "P2", "P3", "P4",
    };
    /** Every button a shortcut can use. */
    public static final int BUTTONS;

    static {
        int all = 0;
        for (int b : ORDER) {
            all |= b;
        }
        BUTTONS = all;
    }

    public final int buttons;
    public final int gesture;
    /** How long a hold lasts; 0 for {@link #TOGETHER}. */
    public final int holdMs;

    public Shortcut(int buttons, int gesture, int holdMs) {
        this.buttons = buttons & BUTTONS;
        this.gesture = gesture;
        this.holdMs = gesture == TOGETHER ? 0 : holdMs;
    }

    /** Whether it can be saved: buttons, a known gesture, two buttons for Together, a hold in range and on a step. */
    public boolean isValid() {
        if (buttons == 0) {
            return false;
        }
        switch (gesture) {
            case TOGETHER:
                return Integer.bitCount(buttons) >= 2;
            case HOLD:
            case TAP_HOLD:
                return holdMs >= MIN_HOLD_MS && holdMs <= MAX_HOLD_MS && holdMs % HOLD_STEP_MS == 0;
            default:
                return false;
        }
    }

    /**
     * Whether one of the two, on the same buttons, would keep the other from ever firing
     * ({@link ShortcutEngine}): the same gesture (the hold time aside); Together, which fires at once,
     * with any hold; or a hold no longer than a tap-then-hold's, which ends first on its second press.
     */
    public boolean clashesWith(Shortcut other) {
        if (other == null || other.buttons != buttons) {
            return false;
        }
        if (other.gesture == gesture || gesture == TOGETHER || other.gesture == TOGETHER) {
            return true;
        }
        Shortcut hold = gesture == HOLD ? this : other, tapHold = gesture == HOLD ? other : this;
        return hold.holdMs <= tapHold.holdMs;
    }

    public String encode() {
        return Integer.toHexString(buttons) + ":" + gesture + ":" + holdMs;
    }

    /** A stored shortcut, or null when the text is not one ({@link #isValid} included). */
    public static Shortcut decode(String s) {
        if (s == null) {
            return null;
        }
        String[] parts = s.split(":", -1);
        if (parts.length != 3) {
            return null;
        }
        try {
            int buttons = (int) Long.parseLong(parts[0], 16);
            if ((buttons & ~BUTTONS) != 0) {
                return null;
            }
            Shortcut sc = new Shortcut(buttons, Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
            return sc.isValid() ? sc : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The name of one button bit, or null. */
    public static String name(int button) {
        for (int i = 0; i < ORDER.length; i++) {
            if (ORDER[i] == button) {
                return NAMES[i];
            }
        }
        return null;
    }

    /** The buttons' names in {@link #ORDER}, joined with " + ". */
    public static String names(int buttons) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ORDER.length; i++) {
            if ((buttons & ORDER[i]) != 0) {
                if (sb.length() > 0) {
                    sb.append(" + ");
                }
                sb.append(NAMES[i]);
            }
        }
        return sb.toString();
    }

    /** A hold in seconds as the summaries show it: 0.75, 1.5, 2 (the locale's decimal mark). */
    public static String seconds(int ms) {
        java.text.DecimalFormat f = new java.text.DecimalFormat("0.##");
        return f.format(ms / 1000.0);
    }

    /** The hold rounded to the editor's steps and range. */
    public static int clampHold(int ms) {
        int stepped = Math.round(ms / (float) HOLD_STEP_MS) * HOLD_STEP_MS;
        return Math.max(MIN_HOLD_MS, Math.min(MAX_HOLD_MS, stepped));
    }

    /** The trigger bits for two trigger values, 0..1. */
    public static int triggers(float left, float right) {
        return (left >= TRIGGER_THRESHOLD ? LT : 0) | (right >= TRIGGER_THRESHOLD ? RT : 0);
    }

    /** The trigger bits for two trigger values as sent to the PC, 0..255 in a byte. */
    public static int triggerBytes(byte left, byte right) {
        return ((left & 0xFF) >= 128 ? LT : 0) | ((right & 0xFF) >= 128 ? RT : 0);
    }

    /**
     * The button a gamepad key stands for, the way ControllerHandler maps it (0: none). The
     * paddles have no key code: their evdev scan code is read from a KEYCODE_UNKNOWN.
     */
    public static int fromKey(int keyCode, int scanCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return ControllerPacket.A_FLAG;
            case KeyEvent.KEYCODE_BUTTON_B:
                return ControllerPacket.B_FLAG;
            case KeyEvent.KEYCODE_BUTTON_X:
                return ControllerPacket.X_FLAG;
            case KeyEvent.KEYCODE_BUTTON_Y:
                return ControllerPacket.Y_FLAG;
            case KeyEvent.KEYCODE_BUTTON_L1:
                return ControllerPacket.LB_FLAG;
            case KeyEvent.KEYCODE_BUTTON_R1:
                return ControllerPacket.RB_FLAG;
            case KeyEvent.KEYCODE_BUTTON_L2:
                return LT;
            case KeyEvent.KEYCODE_BUTTON_R2:
                return RT;
            case KeyEvent.KEYCODE_BUTTON_THUMBL:
                return ControllerPacket.LS_CLK_FLAG;
            case KeyEvent.KEYCODE_BUTTON_THUMBR:
                return ControllerPacket.RS_CLK_FLAG;
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_MENU:
                return ControllerPacket.PLAY_FLAG;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_BACK:
                return ControllerPacket.BACK_FLAG;
            case KeyEvent.KEYCODE_BUTTON_MODE:
                return ControllerPacket.SPECIAL_BUTTON_FLAG;
            case KeyEvent.KEYCODE_DPAD_UP:
                return ControllerPacket.UP_FLAG;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return ControllerPacket.DOWN_FLAG;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return ControllerPacket.LEFT_FLAG;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return ControllerPacket.RIGHT_FLAG;
            case KeyEvent.KEYCODE_DPAD_UP_LEFT:
                return ControllerPacket.UP_FLAG | ControllerPacket.LEFT_FLAG;
            case KeyEvent.KEYCODE_DPAD_UP_RIGHT:
                return ControllerPacket.UP_FLAG | ControllerPacket.RIGHT_FLAG;
            case KeyEvent.KEYCODE_DPAD_DOWN_LEFT:
                return ControllerPacket.DOWN_FLAG | ControllerPacket.LEFT_FLAG;
            case KeyEvent.KEYCODE_DPAD_DOWN_RIGHT:
                return ControllerPacket.DOWN_FLAG | ControllerPacket.RIGHT_FLAG;
            case KeyEvent.KEYCODE_UNKNOWN:
                switch (scanCode) {
                    case 0x2c4: // BTN_TRIGGER_HAPPY5
                        return ControllerPacket.PADDLE1_FLAG;
                    case 0x2c5:
                        return ControllerPacket.PADDLE2_FLAG;
                    case 0x2c6:
                        return ControllerPacket.PADDLE3_FLAG;
                    case 0x2c7:
                        return ControllerPacket.PADDLE4_FLAG;
                    default:
                        return 0;
                }
            default:
                return 0;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Shortcut)) {
            return false;
        }
        Shortcut s = (Shortcut) o;
        return s.buttons == buttons && s.gesture == gesture && s.holdMs == holdMs;
    }

    @Override
    public int hashCode() {
        return (buttons * 31 + gesture) * 31 + holdMs;
    }

    @Override
    public String toString() {
        return encode();
    }
}
