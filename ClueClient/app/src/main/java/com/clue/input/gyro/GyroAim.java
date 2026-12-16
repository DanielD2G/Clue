package com.clue.input.gyro;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.view.Surface;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * CLUE: gyro aiming, as the Switch's games do it: turning the tablet (or a pad with a gyroscope)
 * turns the camera, while a button is held, toggled on, or always (Settings › Controller and the
 * game menu choose). The motion goes to the PC as a share of player 1's right stick (the default,
 * which every game takes) or as mouse motion (1:1 with the hands).
 *
 * The sensors run on the main thread, where ControllerHandler keeps the pads' state, at 200 Hz
 * (Android's cap without the high sampling rate permission), and only while gyro aiming is on and
 * the stream has the window. Each sample goes through {@link GyroFilter}; nothing allocates.
 * {@link #onButtons} comes from wherever a pad's state is sent (the main thread, or a USB
 * driver's input thread) and only sets {@link #active} and {@link #held}, the latter atomically so
 * a toggle flips once per press.
 */
public final class GyroAim implements SensorEventListener {
    /** What ControllerHandler does for it. */
    public interface Output {
        /** Relative mouse motion (main thread). */
        void gyroMouse(short dx, short dy);

        /** The stick share changed: player 1's state goes out again (main thread). */
        void gyroStick();

        /** A connected pad's own sensors when it has a gyroscope, or null. */
        SensorManager padSensors();

        /** The USB vendor id of the pad {@link #padSensors} last returned: its sensors' axes depend on it. */
        int padVendor();
    }

    /** Settings' test card: each gyro sample as the stream would use it. Null during a stream. */
    public interface Preview {
        /** Turn rates after the inverts (deg/s, + right, + up; 0 unless aiming) and how fast the pad turns. */
        void gyroSample(float yaw, float pitch, float speed, boolean aiming);
    }

    /** Which gyroscope it listens to: none (off, paused, or there is none), the tablet's or a pad's. */
    public static final int FROM_NONE = 0, FROM_TABLET = 1, FROM_PAD = 2;

    private static final int PERIOD_US = 5000;
    private static final float RAD_TO_DEG = 57.2957795f;
    private static final float MAX_DT = 0.05f; // a gap longer than this (a pause) counts as this

    private final Activity activity;
    private final Handler main;
    private final SensorManager tablet;
    private final Output out;
    private final GyroFilter filter = new GyroFilter();

    private volatile GyroSettings s;
    private volatile boolean active; // what the button says
    private final AtomicBoolean held = new AtomicBoolean(); // the button, last seen (toggle edges)
    private volatile int stick;      // the right stick's share, packed (GyroFilter.toStick)

    // Main thread
    private boolean paused = true;
    private boolean stopped;
    private SensorManager registered;
    private SensorManager lastSource; // the gyroscope the filter's calibration belongs to
    private boolean fromPad;
    private boolean nintendo; // the pad's sensors come in the Switch's own axes
    private boolean wasOn;
    private long lastGyroNs, lastAccelNs;
    private int rotation;      // the screen's, read again every ROTATION_NS of samples
    private long rotationNs;
    private Preview preview;

    private static final long ROTATION_NS = 250_000_000L;

    public GyroAim(Activity activity, Handler main, SensorManager tablet, Output out) {
        this.activity = activity;
        this.main = main;
        this.tablet = tablet;
        this.out = out;
        apply(GyroSettings.load(activity));
    }

    public GyroSettings settings() {
        return s;
    }

    /** New settings (main thread): the game menu or the stream's start. */
    public void apply(GyroSettings settings) {
        GyroSettings old = s;
        s = settings;
        filter.setSpace(settings.space);
        filter.setSmoothing(settings.smoothing);
        // A new sensitivity or invert keeps a toggled aim on; a new switch, mode or button starts over
        if (old == null || old.on != settings.on || !old.mode.equals(settings.mode) || old.button != settings.button) {
            held.set(false);
            active = GyroSettings.MODE_PAUSE.equals(settings.mode) || GyroSettings.MODE_ALWAYS.equals(settings.mode);
        }
        update();
    }

    /** The stream lost (true) or got back (false) the window, or went to picture in picture. */
    public void setPaused(boolean p) {
        paused = p;
        update();
    }

    /** A pad came or went: the gyro may move to it or back to the tablet. */
    public void refreshSource() {
        update();
    }

    public void stop() {
        stopped = true;
        update();
    }

    /** Whether the gyro moves the camera now (for the game menu's tile). */
    public boolean aiming() {
        return wasOn;
    }

    /** Whether the button (or the mode) says to aim now, whatever the sensors are doing. */
    public boolean active() {
        return active && s.on;
    }

    /** Settings' test card follows each sample (main thread). */
    public void setPreview(Preview p) {
        preview = p;
    }

    /** {@link #FROM_NONE}, {@link #FROM_TABLET} or {@link #FROM_PAD}. */
    public int from() {
        return registered == null ? FROM_NONE : fromPad ? FROM_PAD : FROM_TABLET;
    }

    /** Whether a still second has calibrated the gyroscope it listens to. */
    public boolean calibrated() {
        return filter.calibrated();
    }

    /**
     * Player 1's buttons as they go to the PC ({@link com.clue.input.Shortcut} bits, the triggers
     * past half way included). Returns the bits to keep from the PC (the gyro's button when it
     * doesn't reach the game).
     */
    public int onButtons(int mask) {
        GyroSettings c = s;
        if (!c.on) {
            return 0;
        }
        boolean h = (mask & c.button) != 0;
        switch (c.mode) {
            case GyroSettings.MODE_TOGGLE:
                // One flip per press, even when a resend of the same state races the pad's thread
                if (h && held.compareAndSet(false, true)) {
                    active = !active;
                }
                break;
            case GyroSettings.MODE_PAUSE:
                active = !h;
                break;
            case GyroSettings.MODE_ALWAYS:
                active = true;
                return 0; // no button of its own
            default:
                active = h;
                break;
        }
        held.set(h);
        return c.buttonToGame ? 0 : c.button;
    }

    /** The right stick's share now, packed as {@link GyroFilter#toStick} (0: none). */
    public int stick() {
        return stick;
    }

    // ---------- sensors ----------

    private void update() {
        GyroSettings c = s;
        SensorManager want = null;
        boolean pad = false;
        if (!stopped && !paused && c.on) {
            SensorManager padSm = GyroSettings.SOURCE_TABLET.equals(c.source) ? null : out.padSensors();
            if (padSm != null) {
                want = padSm;
                pad = true;
                nintendo = out.padVendor() == NINTENDO;
            } else {
                want = tablet;
            }
        }
        if (want == registered && pad == fromPad) {
            return;
        }
        if (registered != null) {
            registered.unregisterListener(this);
        }
        registered = null;
        lastGyroNs = lastAccelNs = rotationNs = 0;
        endAiming();
        if (want == null) {
            return;
        }
        Sensor gyro = want.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (gyro == null && pad) {
            want = tablet; // the pad lost it: the tablet's
            pad = false;
            gyro = want.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        }
        if (gyro == null) {
            return;
        }
        if (want != lastSource) {
            filter.forget(); // another gyroscope: its own bias, its own gravity
            lastSource = want;
        }
        registered = want;
        fromPad = pad;
        want.registerListener(this, gyro, PERIOD_US, main);
        Sensor accel = want.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (accel != null) {
            want.registerListener(this, accel, PERIOD_US, main);
        }
    }

    private void endAiming() {
        if (wasOn) {
            wasOn = false;
            filter.reset();
        }
        if (stick != 0) {
            stick = 0;
            out.gyroStick();
        }
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (registered == null) {
            return;
        }
        float[] v = e.values;
        // Into the pad's axes: x right, y toward its top edge, z out of its face
        float x, y, z;
        if (fromPad) {
            int a = nintendo ? PAD_NINTENDO : PAD_DUALSHOCK;
            x = padAxis(a, 0, v);
            y = padAxis(a, 1, v);
            z = padAxis(a, 2, v);
        } else {
            // The tablet's, turned with the screen (asked a few times a second, not per sample)
            if (rotationNs == 0 || e.timestamp - rotationNs > ROTATION_NS) {
                rotation = activity.getWindowManager().getDefaultDisplay().getRotation();
                rotationNs = e.timestamp;
            }
            switch (rotation) {
                case Surface.ROTATION_90:
                    x = -v[1];
                    y = v[0];
                    break;
                case Surface.ROTATION_180:
                    x = -v[0];
                    y = -v[1];
                    break;
                case Surface.ROTATION_270:
                    x = v[1];
                    y = -v[0];
                    break;
                default:
                    x = v[0];
                    y = v[1];
                    break;
            }
            z = v[2];
        }
        if (e.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            filter.accel(x, y, z, dt(e.timestamp, lastAccelNs));
            lastAccelNs = e.timestamp;
            return;
        }
        float dt = dt(e.timestamp, lastGyroNs);
        lastGyroNs = e.timestamp;
        GyroSettings c = s;
        boolean on = active && c.on;
        if (on != wasOn) {
            filter.reset();
            wasOn = on;
        }
        filter.sample(x * RAD_TO_DEG, y * RAD_TO_DEG, z * RAD_TO_DEG, dt, on);
        if (!on) {
            if (stick != 0) {
                stick = 0;
                out.gyroStick();
            }
            if (preview != null) {
                preview.gyroSample(0, 0, filter.speed, false);
            }
            return;
        }
        if (c.invertX) {
            filter.yaw = -filter.yaw;
        }
        if (c.invertY) {
            filter.pitch = -filter.pitch;
        }
        if (preview != null) {
            preview.gyroSample(filter.yaw, filter.pitch, filter.speed, true);
        }
        if (c.mouse) {
            int m = filter.toMouse(dt, GyroSettings.MOUSE_COUNTS_PER_DEGREE * c.sensitivity, c.vertical);
            if (m != 0) {
                out.gyroMouse(GyroFilter.mouseX(m), GyroFilter.mouseY(m));
            }
        } else {
            int st = filter.toStick(c.sensitivity, c.vertical);
            if (st != stick) {
                stick = st;
                out.gyroStick();
            }
        }
    }

    static final int NINTENDO = 0x057e;
    static final int PAD_DUALSHOCK = 0, PAD_NINTENDO = 1;

    /**
     * A pad's sensor reading on one of its axes (0 right, 1 toward the top edge, 2 out of the face).
     * Android passes on what the kernel driver reports: Sony's (and most pads') in a DualShock's
     * axes (x right, y out of the face, z toward the player), Nintendo's in the Switch's own (x
     * toward the top edge, y left, z out of the face); a Pro Controller lying still shows gravity on z.
     */
    static float padAxis(int frame, int axis, float[] v) {
        if (frame == PAD_NINTENDO) {
            return axis == 0 ? -v[1] : axis == 1 ? v[0] : v[2];
        }
        return axis == 0 ? v[0] : axis == 1 ? -v[2] : v[1];
    }

    private static float dt(long now, long last) {
        if (last == 0) {
            return 0.005f;
        }
        return Math.max(0f, Math.min(MAX_DT, (now - last) / 1e9f));
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // nothing
    }
}
