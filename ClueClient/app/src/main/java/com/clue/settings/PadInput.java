package com.clue.settings;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.clue.input.Shortcut;
import com.limelight.nvstream.input.ControllerPacket;

/**
 * CLUE: what an Android gamepad holds right now, read from the KeyEvents and MotionEvents Settings
 * receives: the buttons (as {@link Shortcut} bits, the triggers past half way included), both
 * sticks (-1..1, Y down) and both triggers (0..1). The axes are picked the way ControllerHandler
 * picks them for a stream. Used by the Controller section's live controller and by the shortcut
 * editor's Record. The key codes are read as Android gives them: the few pads ControllerHandler
 * remaps for a stream (some 8BitDo and DualShock 4 models, Linux-standard face buttons) can show
 * other buttons here than the stream matches.
 *
 * Pads on Clue's own USB drivers are not seen here: Android doesn't know them, and the drivers run
 * only during a stream. UI thread only; this is Settings, not the stream's input path.
 */
final class PadInput {
    int buttons;      // keys held (Shortcut bits, triggers apart)
    float lx, ly, rx, ry, lt, rt;
    int deviceId = -1;
    String deviceName;

    // The axes of the device last read
    private int axesFor = -1;
    private int rightX, rightY, leftTrigger, rightTrigger;
    private boolean triggersFromZero; // the trigger axes rest at -1

    /** Every button held, the triggers past half way as LT / RT. */
    int mask() {
        return buttons | Shortcut.triggers(lt, rt);
    }

    void clear() {
        buttons = 0;
        lx = ly = rx = ry = lt = rt = 0;
    }

    /** Whether the event comes from a physical gamepad or joystick (not the system's Back, not a keyboard). */
    static boolean isPad(InputDevice d) {
        return d != null && !d.isVirtual()
                && ((d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (d.getSources() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK);
    }

    /** Whether Android lists a gamepad now. */
    static boolean anyPad() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && !d.isVirtual()
                    && (d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) {
                return true;
            }
        }
        return false;
    }

    /** A pad's key: the state follows it. False when it isn't a pad's key (it is not used). */
    boolean onKey(KeyEvent e) {
        InputDevice d = e.getDevice();
        // A key Android made up from one the app didn't take (Select or Guide as Menu, L3 as select)
        // is no button of the pad's own
        if (!isPad(d) || (e.getFlags() & KeyEvent.FLAG_FALLBACK) != 0) {
            return false;
        }
        int bit = Shortcut.fromKey(e.getKeyCode(), e.getScanCode());
        if (bit == 0 && !KeyEvent.isGamepadButton(e.getKeyCode())) {
            return false;
        }
        noteDevice(d);
        if (e.getRepeatCount() > 0) {
            return true;
        }
        // The digital triggers move the trigger values (an analog trigger sends its axis as well)
        int keys = bit & ~(Shortcut.LT | Shortcut.RT);
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (down) {
            buttons |= keys;
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            buttons &= ~keys;
        }
        if (leftTrigger < 0 && (bit & Shortcut.LT) != 0) {
            lt = down ? 1f : 0f;
        }
        if (rightTrigger < 0 && (bit & Shortcut.RT) != 0) {
            rt = down ? 1f : 0f;
        }
        return true;
    }

    /** A pad's joystick motion: sticks, triggers and the hat. False when it isn't one. */
    boolean onMotion(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
                || e.getActionMasked() != MotionEvent.ACTION_MOVE) {
            return false;
        }
        InputDevice d = e.getDevice();
        if (!isPad(d)) {
            return false;
        }
        noteDevice(d);
        lx = e.getAxisValue(MotionEvent.AXIS_X);
        ly = e.getAxisValue(MotionEvent.AXIS_Y);
        if (rightX >= 0) {
            rx = e.getAxisValue(rightX);
            ry = e.getAxisValue(rightY);
        }
        if (leftTrigger >= 0) {
            lt = trigger(e.getAxisValue(leftTrigger));
            rt = trigger(e.getAxisValue(rightTrigger));
        }
        float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        if (d.getMotionRange(MotionEvent.AXIS_HAT_X) != null) {
            final int dpad = ControllerPacket.UP_FLAG | ControllerPacket.DOWN_FLAG | ControllerPacket.LEFT_FLAG
                    | ControllerPacket.RIGHT_FLAG;
            int hat = (hx < -0.5f ? ControllerPacket.LEFT_FLAG : hx > 0.5f ? ControllerPacket.RIGHT_FLAG : 0)
                    | (hy < -0.5f ? ControllerPacket.UP_FLAG : hy > 0.5f ? ControllerPacket.DOWN_FLAG : 0);
            buttons = (buttons & ~dpad) | hat;
        }
        return true;
    }

    private float trigger(float v) {
        if (triggersFromZero) {
            v = (v + 1) / 2;
        }
        return Math.max(0f, Math.min(1f, v));
    }

    private void noteDevice(InputDevice d) {
        if (d.getId() == axesFor) {
            return;
        }
        axesFor = d.getId();
        deviceId = d.getId();
        deviceName = d.getName();
        clear();
        // Triggers: LTRIGGER / RTRIGGER, then BRAKE / GAS, then BRAKE / THROTTLE; none means digital
        leftTrigger = rightTrigger = -1;
        if (has(d, MotionEvent.AXIS_LTRIGGER) && has(d, MotionEvent.AXIS_RTRIGGER)) {
            leftTrigger = MotionEvent.AXIS_LTRIGGER;
            rightTrigger = MotionEvent.AXIS_RTRIGGER;
        } else if (has(d, MotionEvent.AXIS_BRAKE) && has(d, MotionEvent.AXIS_GAS)) {
            leftTrigger = MotionEvent.AXIS_BRAKE;
            rightTrigger = MotionEvent.AXIS_GAS;
        } else if (has(d, MotionEvent.AXIS_BRAKE) && has(d, MotionEvent.AXIS_THROTTLE)) {
            leftTrigger = MotionEvent.AXIS_BRAKE;
            rightTrigger = MotionEvent.AXIS_THROTTLE;
        }
        triggersFromZero = leftTrigger >= 0
                && d.getMotionRange(leftTrigger, InputDevice.SOURCE_JOYSTICK).getMin() < -0.5f;
        // Right stick: Z / RZ, else RX / RY
        rightX = rightY = -1;
        if (has(d, MotionEvent.AXIS_Z) && has(d, MotionEvent.AXIS_RZ)) {
            rightX = MotionEvent.AXIS_Z;
            rightY = MotionEvent.AXIS_RZ;
        } else if (has(d, MotionEvent.AXIS_RX) && has(d, MotionEvent.AXIS_RY)) {
            rightX = MotionEvent.AXIS_RX;
            rightY = MotionEvent.AXIS_RY;
        }
    }

    private static boolean has(InputDevice d, int axis) {
        return d.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK) != null;
    }
}
