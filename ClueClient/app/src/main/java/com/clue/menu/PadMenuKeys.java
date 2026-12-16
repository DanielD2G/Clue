package com.clue.menu;

import com.limelight.nvstream.input.ControllerPacket;

/**
 * The game-menu keys a USB-driver pad holds, from one input report: what {@link PadMenu} turns
 * into the key events an Android pad gives the menu. The D-pad and the left stick share the four
 * directions, as Android's joystick handling turns the stick into D-pad keys. Pure, no allocation.
 */
public final class PadMenuKeys {
    public static final int UP = 1;
    public static final int DOWN = 1 << 1;
    public static final int LEFT = 1 << 2;
    public static final int RIGHT = 1 << 3;
    public static final int A = 1 << 4;
    public static final int B = 1 << 5;
    public static final int START = 1 << 6;
    public static final int LB = 1 << 7;
    public static final int RB = 1 << 8;
    /** Number of keys: bit {@code i} of a key mask is key {@code i}. */
    public static final int COUNT = 9;
    public static final int DIRECTIONS = UP | DOWN | LEFT | RIGHT;

    /** The buttons (ControllerPacket flags) behind the keys. */
    public static final int BUTTON_FLAGS = ControllerPacket.UP_FLAG | ControllerPacket.DOWN_FLAG
            | ControllerPacket.LEFT_FLAG | ControllerPacket.RIGHT_FLAG | ControllerPacket.A_FLAG
            | ControllerPacket.B_FLAG | ControllerPacket.PLAY_FLAG | ControllerPacket.LB_FLAG
            | ControllerPacket.RB_FLAG;

    /** Stick deflection that counts as a direction, as in Android's SyntheticJoystickHandler. */
    public static final float STICK_THRESHOLD = 0.5f;

    private PadMenuKeys() {}

    /**
     * The keys held in a report: its ControllerPacket button flags and the left stick, -1..1 with
     * Y growing downwards (the USB drivers' convention).
     */
    public static int of(int buttonFlags, float leftStickX, float leftStickY) {
        int keys = 0;
        if ((buttonFlags & ControllerPacket.UP_FLAG) != 0 || leftStickY <= -STICK_THRESHOLD) keys |= UP;
        if ((buttonFlags & ControllerPacket.DOWN_FLAG) != 0 || leftStickY >= STICK_THRESHOLD) keys |= DOWN;
        if ((buttonFlags & ControllerPacket.LEFT_FLAG) != 0 || leftStickX <= -STICK_THRESHOLD) keys |= LEFT;
        if ((buttonFlags & ControllerPacket.RIGHT_FLAG) != 0 || leftStickX >= STICK_THRESHOLD) keys |= RIGHT;
        if ((buttonFlags & ControllerPacket.A_FLAG) != 0) keys |= A;
        if ((buttonFlags & ControllerPacket.B_FLAG) != 0) keys |= B;
        if ((buttonFlags & ControllerPacket.PLAY_FLAG) != 0) keys |= START;
        if ((buttonFlags & ControllerPacket.LB_FLAG) != 0) keys |= LB;
        if ((buttonFlags & ControllerPacket.RB_FLAG) != 0) keys |= RB;
        return keys;
    }

    /**
     * One pad's key edges while the menu is open. A key held when the menu opened is not pressed
     * in it: its release sends nothing, and only a new press counts. A held key gives one press;
     * {@link PadMenu} repeats a held direction as Android does. Owned by the pad's input thread.
     */
    public static final class Edges {
        private boolean active;
        private int keys;  // the keys of the last report
        private int down;  // the keys whose press went to the menu

        /** Whether the pad is driving the menu (from {@link #begin} to {@link #end}). */
        public boolean active() {
            return active;
        }

        /** The menu took the pad: {@code keys} are held now and do not count as presses. */
        public void begin(int keys) {
            active = true;
            this.keys = keys;
            down = 0;
        }

        /** The pad goes back to the stream. */
        public void end() {
            active = false;
            keys = 0;
            down = 0;
        }

        /**
         * The edges since the last report: the pressed keys in the low 16 bits, the released ones
         * in the high 16 bits (see {@link #pressed} and {@link #released}); 0 when nothing changed.
         */
        public int update(int keys) {
            int changed = keys ^ this.keys;
            if (changed == 0) {
                return 0;
            }
            this.keys = keys;
            int pressed = changed & keys;
            int released = changed & ~keys & down;
            down = (down | pressed) & ~released;
            return pressed | (released << 16);
        }
    }

    public static int pressed(int edges) {
        return edges & 0xFFFF;
    }

    public static int released(int edges) {
        return edges >>> 16;
    }
}
