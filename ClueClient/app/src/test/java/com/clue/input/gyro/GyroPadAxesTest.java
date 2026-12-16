package com.clue.input.gyro;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GyroPadAxesTest {
    private static final float DT = 0.005f;
    private static final float G = 9.81f;

    private static float[] pad(int frame, float[] v) {
        return new float[]{GyroAim.padAxis(frame, 0, v), GyroAim.padAxis(frame, 1, v), GyroAim.padAxis(frame, 2, v)};
    }

    @Test
    public void lyingFlatBothFramesPutGravityOutOfTheFace() {
        // A Pro Controller still on a table reads gravity on its z; a DualShock on its y
        float[] n = pad(GyroAim.PAD_NINTENDO, new float[]{0, 0, G});
        float[] d = pad(GyroAim.PAD_DUALSHOCK, new float[]{0, G, 0});
        assertEquals(G, n[2], 1e-4f);
        assertEquals(G, d[2], 1e-4f);
        assertEquals(0, n[0], 1e-4f);
        assertEquals(0, n[1], 1e-4f);
    }

    @Test
    public void nintendoTopEdgeAndLeft() {
        // The Switch's x is the top edge, its y the left side
        float[] top = pad(GyroAim.PAD_NINTENDO, new float[]{1, 0, 0});
        float[] left = pad(GyroAim.PAD_NINTENDO, new float[]{0, 1, 0});
        assertEquals(1, top[1], 1e-4f);
        assertEquals(-1, left[0], 1e-4f);
    }

    @Test
    public void proControllerHeldTiltedTurnsLeftWithoutGoingUp() {
        // Held tilted 45° toward the player, turning left about the world's vertical
        float s = (float) Math.sqrt(0.5);
        float[] accel = pad(GyroAim.PAD_NINTENDO, new float[]{s * G, 0, s * G});
        float[] gyro = pad(GyroAim.PAD_NINTENDO, new float[]{s * 40, 0, s * 40});
        GyroFilter f = new GyroFilter();
        f.setSmoothing(0);
        for (int i = 0; i < 100; i++) {
            f.accel(accel[0], accel[1], accel[2], DT);
        }
        f.sample(gyro[0], gyro[1], gyro[2], DT, true);
        assertTrue("turns left", f.yaw < -30);
        assertEquals("doesn't go up", 0, f.pitch, 1e-3f);
    }
}
