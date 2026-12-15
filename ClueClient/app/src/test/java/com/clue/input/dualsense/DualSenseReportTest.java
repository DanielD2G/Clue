package com.clue.input.dualsense;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.nvstream.jni.MoonBridge;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class DualSenseReportTest {
    private static byte[] idleInput() {
        byte[] data = new byte[DualSenseReport.INPUT_SIZE];
        data[0] = 0x01;
        data[1] = data[2] = data[3] = data[4] = (byte)0x80; // sticks centred
        data[8] = 0x08; // hat released
        data[33] = data[37] = (byte)0x80; // no fingers
        return data;
    }

    @Test
    public void parsesButtonsSticksAndTriggers() {
        byte[] data = idleInput();
        data[1] = 0; // left stick full left
        data[4] = (byte)0xFF; // right stick full down
        data[5] = (byte)0xFF;
        data[6] = (byte)0x80;
        data[8] = (byte)(0x02 | 0x20); // hat right, cross
        data[9] = 0x01 | 0x20; // L1, Options
        data[10] = 0x01 | 0x02; // PS, touchpad click

        DualSenseReport.Input input = new DualSenseReport.Input();
        assertTrue(input.parse(data, data.length, false));

        assertEquals(-1f, input.leftStickX, 0f);
        assertEquals(0f, input.leftStickY, 0f);
        assertEquals(1f, input.rightStickY, 0f);
        assertEquals(1f, input.leftTrigger, 0f);
        assertEquals(128 / 255f, input.rightTrigger, 1e-6f);
        assertEquals(ControllerPacket.RIGHT_FLAG | ControllerPacket.A_FLAG | ControllerPacket.LB_FLAG |
                        ControllerPacket.PLAY_FLAG | ControllerPacket.SPECIAL_BUTTON_FLAG |
                        ControllerPacket.TOUCHPAD_FLAG,
                input.buttons);
    }

    @Test
    public void edgePaddlesOnlyOnAnEdge() {
        byte[] data = idleInput();
        data[10] = (byte)0xC0;
        DualSenseReport.Input input = new DualSenseReport.Input();

        assertTrue(input.parse(data, data.length, false));
        assertEquals(0, input.buttons);
        assertTrue(input.parse(data, data.length, true));
        assertEquals(DualSenseReport.EDGE_BUTTONS, input.buttons);
    }

    @Test
    public void rejectsOtherReports() {
        DualSenseReport.Input input = new DualSenseReport.Input();
        byte[] data = idleInput();
        assertFalse(input.parse(data, 63, false));
        data[0] = 0x31; // Bluetooth report id
        assertFalse(input.parse(data, data.length, false));
    }

    @Test
    public void parsesBattery() {
        byte[] data = idleInput();
        DualSenseReport.Input input = new DualSenseReport.Input();

        data[53] = 0x14; // charging, level 4
        assertTrue(input.parse(data, data.length, false));
        assertEquals(MoonBridge.LI_BATTERY_STATE_CHARGING, input.batteryState);
        assertEquals(45, input.batteryPercentage);

        data[53] = 0x2A; // full
        assertTrue(input.parse(data, data.length, false));
        assertEquals(MoonBridge.LI_BATTERY_STATE_FULL, input.batteryState);
        assertEquals(100, input.batteryPercentage);

        data[53] = (byte)0xF0; // error
        assertTrue(input.parse(data, data.length, false));
        assertEquals(MoonBridge.LI_BATTERY_STATE_UNKNOWN, input.batteryState);
        assertEquals(MoonBridge.LI_BATTERY_PERCENTAGE_UNKNOWN, input.batteryPercentage);
    }

    @Test
    public void reportsTouchDownMoveAndUp() {
        List<String> events = new ArrayList<>();
        DualSenseReport.TouchSink sink = (type, id, x, y, pressure) ->
                events.add(type + ":" + id + ":" + Math.round(x * 1920) + "," + Math.round(y * 1070));
        DualSenseReport.Input previous = new DualSenseReport.Input();
        DualSenseReport.Input input = new DualSenseReport.Input();
        byte[] data = idleInput();
        assertTrue(previous.parse(data, data.length, false));

        // Finger 5 lands at (960, 535)
        data[33] = 5;
        data[34] = (byte)(960 & 0xFF);
        data[35] = (byte)(((960 >> 8) & 0x0F) | ((535 & 0x0F) << 4));
        data[36] = (byte)(535 >> 4);
        assertTrue(input.parse(data, data.length, false));
        input.reportTouchChanges(previous, sink);
        assertEquals(List.of(MoonBridge.LI_TOUCH_EVENT_DOWN + ":5:960,535"), events);

        // The same report again: nothing moved
        events.clear();
        assertTrue(previous.parse(data, data.length, false));
        input.reportTouchChanges(previous, sink);
        assertTrue(events.isEmpty());

        // It moves to x 100
        data[34] = 100;
        data[35] = (byte)((535 & 0x0F) << 4);
        DualSenseReport.Input moved = new DualSenseReport.Input();
        assertTrue(moved.parse(data, data.length, false));
        moved.reportTouchChanges(input, sink);
        assertEquals(List.of(MoonBridge.LI_TOUCH_EVENT_MOVE + ":5:100,535"), events);

        // It lifts
        events.clear();
        data[33] = (byte)0x85;
        DualSenseReport.Input lifted = new DualSenseReport.Input();
        assertTrue(lifted.parse(data, data.length, false));
        lifted.reportTouchChanges(moved, sink);
        assertEquals(List.of(MoonBridge.LI_TOUCH_EVENT_UP + ":5:100,535"), events);
    }

    @Test
    public void nominalCalibrationWithoutFactoryData() {
        DualSenseReport.Calibration calibration = new DualSenseReport.Calibration();
        calibration.parse(new byte[41], 0); // the feature read failed
        DualSenseReport.Input input = new DualSenseReport.Input();
        input.gyro[0] = 16;
        input.accel[2] = 8192;
        calibration.apply(input);
        assertEquals(1f, input.gyro[0], 1e-6f);
        assertEquals(9.80665f, input.accel[2], 1e-5f);
    }

    @Test
    public void adaptiveTriggersGoToTheirOffsets() {
        DualSenseReport.Output output = new DualSenseReport.Output(true);
        byte[] report = new byte[DualSenseReport.OUTPUT_SIZE];
        byte[] left = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        byte[] right = {11, 12, 13, 14, 15, 16, 17, 18, 19, 20};

        assertTrue(output.adaptiveTriggers(report, DualSenseReport.LEFT_TRIGGER | DualSenseReport.RIGHT_TRIGGER,
                (byte)0x21, (byte)0x26, left, right));
        assertEquals(0x02, report[0]);
        assertEquals(0x0C | 0x02, report[1]); // both triggers valid, enhanced rumble
        assertEquals(0x26, report[11]);
        assertEquals(0x21, report[22]);
        byte[] gotRight = new byte[10], gotLeft = new byte[10];
        System.arraycopy(report, 12, gotRight, 0, 10);
        System.arraycopy(report, 23, gotLeft, 0, 10);
        assertArrayEquals(right, gotRight);
        assertArrayEquals(left, gotLeft);

        // A right-only effect keeps the left one and marks only the right valid
        byte[] other = new byte[10];
        assertTrue(output.adaptiveTriggers(report, DualSenseReport.RIGHT_TRIGGER, (byte)0x7F, (byte)0x05, other, other));
        assertEquals(0x04 | 0x02, report[1]);
        assertEquals(0x05, report[11]);
        assertEquals(0x21, report[22]);
        assertEquals(1, report[23]);

        assertFalse(output.adaptiveTriggers(report, 0x01, (byte)0, (byte)0, left, right));
    }

    @Test
    public void rumbleScalesByFirmware() {
        byte[] report = new byte[DualSenseReport.OUTPUT_SIZE];

        new DualSenseReport.Output(true).rumble(report, (short)0xFFFF, (short)0x8000);
        assertEquals((byte)0x80, report[3]); // high frequency
        assertEquals((byte)0xFF, report[4]); // low frequency
        assertEquals(0x04, report[39]);

        new DualSenseReport.Output(false).rumble(report, (short)0xFFFF, (short)0x8000);
        assertEquals(0x40, report[3]);
        assertEquals(0x7F, report[4]);
        assertEquals(0x03, report[1]);
        assertEquals(0, report[39]);
    }

    @Test
    public void ledAndResetKeepTheRestOfTheState() {
        DualSenseReport.Output output = new DualSenseReport.Output(true);
        byte[] report = new byte[DualSenseReport.OUTPUT_SIZE];

        output.rumble(report, (short)0x1000, (short)0x2000);
        output.led(report, (byte)1, (byte)2, (byte)3);
        assertEquals(0x04, report[2]);
        assertEquals(1, report[45]);
        assertEquals(3, report[47]);
        assertEquals(0x20, report[3]); // rumble state carried

        output.reset(report);
        assertEquals(0, report[3]);
        assertEquals(0, report[45]);
        assertEquals(0x05, report[11]); // triggers free
        assertEquals(0x05, report[22]);
        assertEquals(0x0C | 0x02, report[1]);
        assertEquals(0x14, report[2]);
    }
}
