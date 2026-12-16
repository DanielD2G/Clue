package com.clue.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.clue.input.gyro.GyroFilter;
import com.clue.input.gyro.GyroSettings;
import com.clue.ui.ClueUi;
import com.limelight.R;

/**
 * CLUE: the gyro strip of the Controller section's live controller, under the drawing. On the left,
 * which gyroscope aiming uses, whether it aims now (and what turns it on), the turn rates and the
 * calibration; on the right, what the PC would get: the mouse as a reticle on a screen (half its
 * width is 30° at 1×, so the sensitivity shows), or the right stick's share. Fed by a
 * {@link com.clue.input.gyro.GyroAim} that runs here exactly as in a stream. Settings only.
 */
final class GyroGauge extends View {
    private static final float HALF_SCREEN_COUNTS = 30 * GyroSettings.MOUSE_COUNTS_PER_DEGREE;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private final String title, fieldMouse, fieldStick; // labels, upper case
    private String source = "", state = "";
    private boolean listening, aiming, mouse = true, calibrated;
    private float yaw, pitch, speed;
    private float mx, my;      // the reticle, in mouse counts from the centre
    private float aspect = 0.4f; // the screen's half height over its half width
    private int stick;         // GyroFilter.toStick

    // The details line, rebuilt only when its rounded numbers change
    private String details = "";
    private int shownYaw = Integer.MIN_VALUE, shownPitch, shownSpeed;
    private boolean shownAiming, shownCalibrated;

    GyroGauge(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        label.setTypeface(ClueUi.font(500));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        java.util.Locale l = c.getResources().getConfiguration().getLocales().get(0);
        title = c.getString(R.string.clue_live_gyro).toUpperCase(l);
        fieldMouse = c.getString(R.string.clue_live_gyro_field_mouse).toUpperCase(l);
        fieldStick = c.getString(R.string.clue_live_gyro_field_stick).toUpperCase(l);
    }

    /** Which gyroscope, whether it gets its samples, and what aiming does now (already worded). */
    void setText(String source, String state, boolean listening, boolean aiming) {
        if (!source.equals(this.source) || !state.equals(this.state) || listening != this.listening || aiming != this.aiming) {
            this.source = source;
            this.state = state;
            this.listening = listening;
            if (aiming != this.aiming) {
                this.aiming = aiming;
                if (!aiming) {
                    yaw = pitch = 0; // the reticle glides back to the centre (onDraw)
                }
            }
            invalidate();
        }
    }

    /** Mouse (a reticle) or the right stick. */
    void setMouse(boolean mouse) {
        if (mouse != this.mouse) {
            this.mouse = mouse;
            mx = my = 0;
            stick = 0;
            invalidate();
        }
    }

    /** One gyro sample, as {@link com.clue.input.gyro.GyroAim.Preview} gives it. */
    void setMotion(float yaw, float pitch, float speed, boolean aiming, boolean calibrated) {
        // Drawn again only when what shows changes: a pad lying still sends 200 samples a second
        boolean redraw = aiming != this.aiming || calibrated != this.calibrated
                || Math.round(yaw) != Math.round(this.yaw) || Math.round(pitch) != Math.round(this.pitch)
                || Math.round(speed) != Math.round(this.speed);
        this.yaw = yaw;
        this.pitch = pitch;
        this.speed = speed;
        this.aiming = aiming;
        this.calibrated = calibrated;
        if (redraw) {
            postInvalidateOnAnimation();
        }
    }

    /** The mouse moved the reticle (counts, y down). */
    void addMouse(int dx, int dy) {
        mx = Math.max(-HALF_SCREEN_COUNTS, Math.min(HALF_SCREEN_COUNTS, mx + dx));
        float hy = HALF_SCREEN_COUNTS * aspect;
        my = Math.max(-hy, Math.min(hy, my + dy));
        postInvalidateOnAnimation();
    }

    /** The right stick's share ({@link GyroFilter#toStick}). */
    void setStick(int packed) {
        if (packed != stick) {
            stick = packed;
            postInvalidateOnAnimation();
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w < dp(200) || h < dp(80)) {
            return;
        }
        // The words
        float textW = Math.min(w * 0.45f, dp(380));
        text(c, title, 0, dp(10), dp(11), ClueUi.TEXT_DIM, textW);
        text(c, source, 0, dp(34), dp(16), ClueUi.TEXT, textW);
        text(c, state, 0, dp(60), dp(14), aiming ? ClueUi.ACCENT : listening ? ClueUi.TEXT : ClueUi.TEXT_DIM, textW);
        if (listening) {
            text(c, details(), 0, dp(84), dp(12), ClueUi.TEXT_DIM, textW);
        }

        // What the PC would get
        float fl = textW + dp(20), ft = dp(4), fr = w, fb = h - dp(4);
        r.set(fl, ft, fr, fb);
        fill.setColor(0xFF0B0D10);
        c.drawRoundRect(r, dp(12), dp(12), fill);
        line.setStrokeWidth(Math.max(1f, dp(1)));
        line.setColor(ClueUi.LINE2);
        c.drawRoundRect(r, dp(12), dp(12), line);
        float cx = (fl + fr) / 2, cy = (ft + fb) / 2;
        String what = mouse ? fieldMouse : fieldStick;
        text(c, what, fl + dp(12), ft + dp(14), dp(10), ClueUi.alpha(ClueUi.TEXT_DIM, 0.7f), (fr - fl) / 2);
        int color = aiming ? ClueUi.ACCENT : ClueUi.alpha(ClueUi.TEXT_DIM, listening ? 0.6f : 0.3f);
        line.setColor(ClueUi.alpha(ClueUi.TEXT_DIM, 0.12f));
        if (mouse) {
            float hw = (fr - fl) / 2 - dp(14), hh = (fb - ft) / 2 - dp(14);
            aspect = hw > 0 ? hh / hw : aspect;
            c.drawLine(fl + dp(14), cy, fr - dp(14), cy, line);
            c.drawLine(cx, ft + dp(14), cx, fb - dp(14), line);
            if (!aiming && (mx != 0 || my != 0)) {
                // Let go: the reticle glides back to the centre
                mx *= 0.82f;
                my *= 0.82f;
                if (Math.abs(mx) < 1 && Math.abs(my) < 1) {
                    mx = my = 0;
                } else {
                    postInvalidateOnAnimation();
                }
            }
            float px = cx + mx / HALF_SCREEN_COUNTS * hw, py = cy + my / HALF_SCREEN_COUNTS * hw;
            line.setColor(color);
            line.setStrokeWidth(Math.max(1f, dp(2)));
            c.drawCircle(px, py, dp(10), line);
            c.drawLine(px - dp(16), py, px - dp(6), py, line);
            c.drawLine(px + dp(6), py, px + dp(16), py, line);
            c.drawLine(px, py - dp(16), px, py - dp(6), line);
            c.drawLine(px, py + dp(6), px, py + dp(16), line);
            fill.setColor(color);
            c.drawCircle(px, py, dp(2), fill);
        } else {
            float radius = (fb - ft) / 2 - dp(10);
            c.drawCircle(cx, cy, radius, line);
            c.drawLine(cx - radius, cy, cx + radius, cy, line);
            c.drawLine(cx, cy - radius, cx, cy + radius, line);
            // The least a turn sends, so a slow one passes a game's dead zone
            line.setColor(ClueUi.alpha(ClueUi.ACCENT, 0.3f));
            c.drawCircle(cx, cy, radius * 0.12f, line);
            float sx = GyroFilter.stickX(stick) / (float) 0x7FFE, sy = GyroFilter.stickY(stick) / (float) 0x7FFE;
            float px = cx + sx * radius, py = cy - sy * radius;
            line.setColor(ClueUi.alpha(ClueUi.TEXT_DIM, 0.35f));
            c.drawLine(cx, cy, px, py, line);
            fill.setColor(color);
            c.drawCircle(px, py, dp(stick != 0 ? 6 : 4), fill);
        }
    }

    private String details() {
        int y = Math.round(yaw), p = Math.round(pitch), s = Math.round(speed);
        if (y != shownYaw || p != shownPitch || s != shownSpeed || aiming != shownAiming || calibrated != shownCalibrated) {
            shownYaw = y;
            shownPitch = p;
            shownSpeed = s;
            shownAiming = aiming;
            shownCalibrated = calibrated;
            String rates = aiming ? getResources().getString(R.string.clue_live_gyro_rates, y, p)
                    : getResources().getString(R.string.clue_live_gyro_speed, s);
            details = getResources().getString(calibrated ? R.string.clue_live_gyro_calibrated
                    : R.string.clue_live_gyro_calibrating, rates);
        }
        return details;
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, float room) {
        label.setTextSize(size);
        float wide = label.measureText(s);
        if (wide > room) {
            label.setTextSize(size * room / wide); // wider than its room: smaller
        }
        label.setColor(color);
        c.drawText(s, x, y - (label.descent() + label.ascent()) / 2, label);
    }
}
