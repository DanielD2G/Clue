package com.clue.input.gyro;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GyroFilterTest {
    private static final float DT = 0.005f;

    // Held upright like a Switch in handheld: gravity "up" runs along the pad's y (its top edge)
    private static GyroFilter upright() {
        GyroFilter f = new GyroFilter();
        f.setSmoothing(0);
        f.accel(0, 9.81f, 0, 1f);
        return f;
    }

    @Test
    public void turningRightWithTheBodyTurnsRight() {
        GyroFilter f = upright();
        // Clockwise seen from above: negative about the world's up (the pad's y here)
        f.sample(0, -30, 0, DT, true);
        assertEquals(30, f.yaw, 0.01);
        assertEquals(0, f.pitch, 0.01);
    }

    @Test
    public void turningRightWithAFlatControllerTurnsRightToo() {
        GyroFilter f = new GyroFilter();
        f.setSmoothing(0);
        f.accel(0, 0, 9.81f, 1f); // flat: up out of its face
        f.sample(0, 0, -30, DT, true);
        assertEquals(30, f.yaw, 0.01);
    }

    @Test
    public void tiltingTheTopAwayAimsUp() {
        GyroFilter f = upright();
        f.sample(20, 0, 0, DT, true);
        assertEquals(20, f.pitch, 0.01);
        assertEquals(0, f.yaw, 0.01);
    }

    @Test
    public void aTiltedHoldIsRelaxedTowardItsFullTurn() {
        GyroFilter f = new GyroFilter();
        f.setSmoothing(0);
        // Held at 45°: half of the turn shows on each axis
        f.accel(0, 6.94f, 6.94f, 1f);
        f.sample(0, -10, -10, DT, true);
        // world turn = 14.1, the turn off the pitch axis = 14.1; relaxed, capped at the latter
        assertEquals(14.14, f.yaw, 0.05);
    }

    @Test
    public void steeringTurnsWithTheWheel() {
        GyroFilter f = upright();
        f.setSpace(GyroFilter.SPACE_STEERING);
        // Clockwise as the player sees the screen: negative about z (toward the player)
        f.sample(0, 0, -25, DT, true);
        assertEquals(25, f.yaw, 0.01);
    }

    @Test
    public void aStillPadCalibratesItsBiasAway() {
        GyroFilter f = upright();
        for (int i = 0; i < 260; i++) {
            f.sample(2f, -1.5f, 0.7f, DT, false); // 1.3 s still, with a bias
        }
        f.sample(2f, -1.5f, 0.7f, DT, true);
        assertEquals(0, f.yaw, 0.01);
        assertEquals(0, f.pitch, 0.01);
    }

    @Test
    public void motionIsNotTakenForBias() {
        GyroFilter f = upright();
        for (int i = 0; i < 400; i++) {
            float wobble = (i / 20) % 2 == 0 ? 3f : -3f; // a hand moving
            f.sample(wobble, 0, 0, DT, false);
        }
        assertEquals(0, f.biasX(), 0.01);
    }

    @Test
    public void aRestingHandIsTightened() {
        GyroFilter f = upright();
        f.sample(0.2f, 0, 0, DT, true);
        assertEquals(0.1f, f.pitch, 0.001); // half the tightening threshold: half of itself
    }

    @Test
    public void fastMotionPassesTheSmoothingUntouched() {
        GyroFilter f = upright();
        f.setSmoothing(4);
        f.sample(50, 0, 0, DT, true);
        assertEquals(50, f.pitch, 0.01);
    }

    @Test
    public void slowMotionIsAveraged() {
        GyroFilter f = upright();
        f.setSmoothing(4);
        f.sample(1.5f, 0, 0, DT, true); // under half the threshold: all into the average
        assertEquals(1.5f / GyroFilter.RING, f.pitch, 0.001);
    }

    @Test
    public void mouseCarriesItsFractions() {
        GyroFilter f = upright();
        int total = 0;
        for (int i = 0; i < 5; i++) {
            f.sample(0, -10, 0, DT, true); // 10°/s right: 0.8 counts a sample at 16 per degree
            total += GyroFilter.mouseX(f.toMouse(DT, 16, 1));
        }
        // 4 in exact arithmetic; dropping the fractions would give 0
        assertTrue(total >= 3 && total <= 4);
    }

    @Test
    public void mouseUpIsNegative() {
        GyroFilter f = upright();
        f.sample(100, 0, 0, DT, true);
        assertTrue(GyroFilter.mouseY(f.toMouse(DT, 16, 1)) < 0);
    }

    @Test
    public void theStickStartsPastAGameDeadZone() {
        GyroFilter f = upright();
        f.sample(0, -GyroFilter.STICK_RAMP, 0, DT, true);
        int st = f.toStick(1, 1);
        assertTrue(GyroFilter.stickX(st) >= Math.round(GyroFilter.STICK_MIN * 0x7FFE) - 1);
        assertEquals(0, GyroFilter.stickY(st));
    }

    @Test
    public void aLeftoverBiasDoesNotHoldTheStick() {
        // 0.2°/s the calibration hasn't caught yet: tightened to 0.1°/s, far under any game's dead zone
        GyroFilter f = upright();
        for (int i = 0; i < GyroFilter.RING; i++) {
            f.sample(0, -0.2f, 0, DT, true);
        }
        int st = f.toStick(1, 1);
        assertTrue(GyroFilter.stickX(st) < 0.01f * 0x7FFE);
    }

    @Test
    public void anotherGyroscopeCalibratesAgain() {
        GyroFilter f = new GyroFilter();
        for (int i = 0; i < 250; i++) {
            f.sample(3, 0, 0, DT, false);
        }
        assertTrue(f.calibrated());
        f.forget();
        assertFalse(f.calibrated());
        assertEquals(0, f.biasX(), 0);
    }

    @Test
    public void noMotionNoStick() {
        GyroFilter f = upright();
        f.sample(0, 0, 0, DT, true);
        assertEquals(0, f.toStick(1, 1));
    }

    @Test
    public void inactiveSendsNothing() {
        GyroFilter f = upright();
        f.sample(0, -40, 0, DT, false);
        assertEquals(0, f.yaw, 0);
        assertEquals(0, f.toMouse(DT, 16, 1));
    }

    @Test
    public void speedAndCalibrationShowWithoutAiming() {
        GyroFilter f = new GyroFilter();
        assertFalse(f.calibrated());
        for (int i = 0; i < 260; i++) {
            f.sample(2f, -1.5f, 0.7f, DT, false); // 1.3 s still, with a bias
        }
        assertTrue(f.calibrated());
        assertEquals(0, f.speed, 0.01f);
        f.sample(2f + 30f, -1.5f + 40f, 0.7f, DT, false); // turning, not aiming
        assertEquals(50f, f.speed, 0.01f);
        assertEquals(0, f.yaw, 0);
    }
}
