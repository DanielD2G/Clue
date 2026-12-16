package com.clue.input.gyro;

/**
 * CLUE: gyro aiming's math, with nothing of Android in it. Each gyro sample comes in the pad's
 * own axes (x to its right, y toward its top edge, z out of its face; degrees per second, counter
 * clockwise positive) and leaves as a camera turn rate: {@link #yaw} (+ right) and {@link #pitch}
 * (+ up). The steps follow GyroWiki's "good gyro controls" (Jibb Smart), as the Switch's games feel:
 * <ol>
 *   <li>Calibration: whenever the pad lies still for a second (every axis within
 *       {@link #STILL_SPREAD} the whole time), that second's average becomes its bias.</li>
 *   <li>Player space: the turn is the rotation about the world's vertical, found from gravity, so
 *       turning the body turns the camera however the pad is held (flat, upright, tilted). Its
 *       magnitude is relaxed by 1.41 toward the rotation off the pitch axis, as GyroWiki does, so
 *       turning a pad held at an angle doesn't feel slow. Pitch is the rotation about the pad's
 *       right axis. Steering instead turns with the pad rotated like a wheel.</li>
 *   <li>Tightening: below {@link #TIGHTEN} the output shrinks to nothing, so a resting hand
 *       doesn't crawl the camera.</li>
 *   <li>Soft tiered smoothing: below half the threshold the motion is averaged over the last
 *       {@link #RING} samples (hand shake), from the threshold up it passes untouched (flicks keep
 *       their snap), and in between it blends.</li>
 * </ol>
 * Then {@link #toMouse} makes mouse counts (carrying the fractions) or {@link #toStick} a stick
 * deflection. One instance per gyro, one thread; nothing allocates.
 */
public final class GyroFilter {
    public static final int SPACE_PLAYER = 0;
    public static final int SPACE_STEERING = 1;

    static final float STILL_SPREAD = 1.0f;     // deg/s, per axis, over the whole second
    static final float STILL_SECONDS = 1.0f;
    static final float BIAS_LIMIT = 12f;        // deg/s; a "still" average beyond it is a turntable, not a bias
    static final float TIGHTEN = 0.4f;          // deg/s
    static final float YAW_RELAX = 1.41f;
    static final int RING = 16;                 // 80 ms at 200 Hz
    static final float GRAVITY_SECONDS = 0.15f; // the accelerometer's low pass
    /** The turn rate a full stick stands for, at sensitivity 1. */
    static final float STICK_FULL_RATE = 270f;
    /** The deflection a stick output starts from, past a game's own inner dead zone. */
    static final float STICK_MIN = 0.12f;
    /** The turn rate (deg/s) from which a stick output gets all of {@link #STICK_MIN}. */
    static final float STICK_RAMP = 2f;

    private int space = SPACE_PLAYER;
    private float smooth = 4f; // deg/s

    // Gravity's "up", in pad axes (not normalized); flat on a table until the accelerometer says
    private float ux, uy, uz = 1f;

    // Calibration
    private float biasX, biasY, biasZ;
    private float sumX, sumY, sumZ, stillTime;
    private float minX, maxX, minY, maxY, minZ, maxZ;
    private boolean windowOpen;

    // Smoothing
    private final float[] ringYaw = new float[RING];
    private final float[] ringPitch = new float[RING];
    private int ringPos;

    // Mouse fractions
    private float remX, remY;

    /** The last sample's turn rates, deg/s (+ right, + up). */
    public float yaw, pitch;

    /** How fast the pad turns, deg/s, calibrated, whether aiming or not (Settings shows it). */
    public float speed;

    private boolean calibrated;

    public void setSpace(int space) {
        this.space = space;
    }

    /** The smoothing threshold, deg/s (0: none). */
    public void setSmoothing(float threshold) {
        smooth = Math.max(0f, threshold);
    }

    /** An accelerometer sample (m/s², pad axes): gravity is its slow part. */
    public void accel(float x, float y, float z, float dt) {
        float k = Math.min(1f, Math.max(0f, dt) / GRAVITY_SECONDS);
        ux += (x - ux) * k;
        uy += (y - uy) * k;
        uz += (z - uz) * k;
    }

    /**
     * A gyro sample (deg/s, pad axes) {@code dt} seconds after the last. It always calibrates;
     * {@code active} makes {@link #yaw} and {@link #pitch} (0 otherwise).
     */
    public void sample(float x, float y, float z, float dt, boolean active) {
        calibrate(x, y, z, dt);
        x -= biasX;
        y -= biasY;
        z -= biasZ;
        speed = (float) Math.sqrt(x * x + y * y + z * z);
        if (!active) {
            yaw = pitch = 0;
            return;
        }
        float n = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        float gy = n > 0 ? uy / n : 0f, gz = n > 0 ? uz / n : 1f;
        float turn;
        if (space == SPACE_STEERING) {
            // About the axis toward the player (right x up); clockwise as the player sees it turns right
            float t = (float) Math.sqrt(gy * gy + gz * gz);
            turn = t > 0.05f ? (gz * y - gy * z) / t : 0f;
        } else {
            float world = -(gy * y + gz * z);
            float off = (float) Math.sqrt(y * y + z * z);
            turn = Math.copySign(Math.min(Math.abs(world) * YAW_RELAX, off), world);
        }
        float lift = x;

        // Tightening
        float m = (float) Math.sqrt(turn * turn + lift * lift);
        if (m < TIGHTEN && m > 0) {
            float k = m / TIGHTEN;
            turn *= k;
            lift *= k;
            m *= k;
        }

        // Soft tiered smoothing
        if (smooth > 0) {
            float half = smooth / 2;
            float direct = Math.max(0f, Math.min(1f, (m - half) / half));
            ringYaw[ringPos] = turn * (1 - direct);
            ringPitch[ringPos] = lift * (1 - direct);
            ringPos = (ringPos + 1) % RING;
            float sy = 0, sp = 0;
            for (int i = 0; i < RING; i++) {
                sy += ringYaw[i];
                sp += ringPitch[i];
            }
            turn = turn * direct + sy / RING;
            lift = lift * direct + sp / RING;
        }
        yaw = turn;
        pitch = lift;
    }

    private void calibrate(float x, float y, float z, float dt) {
        if (!windowOpen || Math.max(x, maxX) - Math.min(x, minX) > STILL_SPREAD
                || Math.max(y, maxY) - Math.min(y, minY) > STILL_SPREAD
                || Math.max(z, maxZ) - Math.min(z, minZ) > STILL_SPREAD) {
            // Moving (or the first sample): a new window starts here
            windowOpen = true;
            minX = maxX = x;
            minY = maxY = y;
            minZ = maxZ = z;
            sumX = sumY = sumZ = stillTime = 0;
        }
        minX = Math.min(minX, x);
        maxX = Math.max(maxX, x);
        minY = Math.min(minY, y);
        maxY = Math.max(maxY, y);
        minZ = Math.min(minZ, z);
        maxZ = Math.max(maxZ, z);
        float w = Math.max(0f, dt);
        sumX += x * w;
        sumY += y * w;
        sumZ += z * w;
        stillTime += w;
        if (stillTime >= STILL_SECONDS) {
            float mx = sumX / stillTime, my = sumY / stillTime, mz = sumZ / stillTime;
            if (Math.abs(mx) < BIAS_LIMIT && Math.abs(my) < BIAS_LIMIT && Math.abs(mz) < BIAS_LIMIT) {
                biasX = mx;
                biasY = my;
                biasZ = mz;
                calibrated = true;
            }
            windowOpen = false;
        }
    }

    /** Forgets the smoothing and the mouse fractions (gyro turned on again). Calibration stays. */
    public void reset() {
        for (int i = 0; i < RING; i++) {
            ringYaw[i] = ringPitch[i] = 0;
        }
        remX = remY = 0;
        yaw = pitch = 0;
    }

    /** Another gyroscope: forgets the calibration and gravity too, as well as {@link #reset}. */
    public void forget() {
        reset();
        biasX = biasY = biasZ = 0;
        calibrated = false;
        windowOpen = false;
        ux = uy = 0;
        uz = 1f;
        speed = 0;
    }

    /**
     * The last sample as mouse counts over {@code dt} seconds, {@code countsPerDegree} each way
     * ({@code vertical} scales up and down), fractions carried to the next. Packed as
     * {@code dx << 16 | (dy & 0xFFFF)}; dx + right, dy + down.
     */
    public int toMouse(float dt, float countsPerDegree, float vertical) {
        remX += yaw * dt * countsPerDegree;
        remY += -pitch * dt * countsPerDegree * vertical;
        int dx = (int) remX, dy = (int) remY;
        remX -= dx;
        remY -= dy;
        dx = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, dx));
        dy = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, dy));
        return dx << 16 | (dy & 0xFFFF);
    }

    public static short mouseX(int packed) {
        return (short) (packed >> 16);
    }

    public static short mouseY(int packed) {
        return (short) packed;
    }

    /**
     * The last sample as a right-stick deflection: the turn rate over {@link #STICK_FULL_RATE} /
     * {@code sensitivity}, from {@link #STICK_MIN} so a slow turn passes a game's dead zone. Below
     * {@link #STICK_RAMP} that floor fades to nothing, so a bias the calibration hasn't caught yet
     * (or a hand's tremor) doesn't hold the stick off centre. Packed as
     * {@code x << 16 | (y & 0xFFFF)} in the PC's stick units (±0x7FFE, y + up).
     */
    public int toStick(float sensitivity, float vertical) {
        float rate = (float) Math.sqrt(yaw * yaw + pitch * vertical * pitch * vertical);
        float sx = yaw * sensitivity / STICK_FULL_RATE;
        float sy = pitch * sensitivity * vertical / STICK_FULL_RATE;
        float m = (float) Math.sqrt(sx * sx + sy * sy);
        if (m < 1e-4f) {
            return 0;
        }
        float out = STICK_MIN * Math.min(1f, rate / STICK_RAMP) + (1 - STICK_MIN) * Math.min(1f, m);
        int x = Math.round(sx / m * out * 0x7FFE), y = Math.round(sy / m * out * 0x7FFE);
        return x << 16 | (y & 0xFFFF);
    }

    public static short stickX(int packed) {
        return (short) (packed >> 16);
    }

    public static short stickY(int packed) {
        return (short) packed;
    }

    /** Whether a still second has set the bias yet. */
    public boolean calibrated() {
        return calibrated;
    }

    float biasX() {
        return biasX;
    }
}
