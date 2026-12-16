package com.clue.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.clue.ui.ClueUi;
import com.limelight.R;

/**
 * CLUE: one stick of the Controller section's live controller, large: its travel, its dead zone to
 * scale, where it really is (the dim dot) and what a stream sends (the accent dot, held at the
 * centre inside the dead zone), with the dead zone and the stick's distance from the centre in
 * numbers, and its trigger's bar under it. Beside the drawing, whose sticks are too small to show
 * a 7 % dead zone. Settings only; draws what it is given.
 */
final class StickGauge extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final String name, trigger;
    private float x, y, t, deadzone = 0.07f;

    StickGauge(Context c, String name, String trigger) {
        super(c);
        this.name = name.toUpperCase(c.getResources().getConfiguration().getLocales().get(0)); // drawn as a label
        this.trigger = trigger;
        line.setStyle(Paint.Style.STROKE);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(ClueUi.font(500));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** The stick (-1..1, Y down) and its trigger (0..1). */
    void setState(float x, float y, float t) {
        if (x != this.x || y != this.y || t != this.t) {
            this.x = x;
            this.y = y;
            this.t = t;
            invalidate();
        }
    }

    /** The dead zone, as a fraction of the stick's travel (0.07 for 7 %). */
    void setDeadzone(float dz) {
        if (dz != deadzone) {
            deadzone = dz;
            invalidate();
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w < dp(110) || h < dp(160)) {
            return; // too narrow to read: the drawing still shows the sticks
        }
        float cx = w / 2;
        // Name on top, the circle, two lines of numbers, the trigger's bar
        float top = dp(22), below = dp(62);
        float radius = Math.min(w / 2 - dp(10), (h - top - below) / 2 - dp(6));
        float cy = top + dp(6) + radius;
        line.setStrokeWidth(Math.max(1f, dp(1)));
        text(c, name, cx, dp(9), dp(11), ClueUi.TEXT_DIM);

        // The well, its quarters and its half way ring
        fill.setColor(0xFF0B0D10);
        c.drawCircle(cx, cy, radius, fill);
        line.setColor(ClueUi.LINE2);
        c.drawCircle(cx, cy, radius, line);
        line.setColor(ClueUi.alpha(ClueUi.TEXT_DIM, 0.12f));
        c.drawLine(cx - radius, cy, cx + radius, cy, line);
        c.drawLine(cx, cy - radius, cx, cy + radius, line);
        c.drawCircle(cx, cy, radius / 2, line);

        // The dead zone, to scale: brighter while the stick sits in it (nothing is sent)
        float mag = (float) Math.min(1.0, Math.sqrt(x * x + y * y));
        boolean out = ControllerView.outside(x, y, deadzone);
        float dzr = Math.max(dp(1), radius * deadzone);
        fill.setColor(ClueUi.alpha(ClueUi.DANGER, out ? 0.2f : 0.4f));
        c.drawCircle(cx, cy, dzr, fill);
        line.setColor(ClueUi.DANGER);
        line.setStrokeWidth(Math.max(1f, dp(1.5f)));
        c.drawCircle(cx, cy, dzr, line);
        line.setStrokeWidth(Math.max(1f, dp(1)));

        // Where the stick is, and what a stream sends (only past the dead zone: the centre stays clear)
        float px = cx + clamp(x) * radius, py = cy + clamp(y) * radius;
        line.setColor(ClueUi.alpha(ClueUi.TEXT_DIM, 0.35f));
        c.drawLine(cx, cy, px, py, line);
        fill.setColor(ClueUi.alpha(ClueUi.TEXT_DIM, 0.8f));
        c.drawCircle(px, py, dp(3), fill);
        if (out) {
            fill.setColor(ClueUi.ACCENT);
            c.drawCircle(px, py, dp(6), fill);
        }

        // The numbers
        float ty = cy + radius + dp(16);
        text(c, getResources().getString(R.string.clue_live_deadzone, Math.round(deadzone * 100)), cx, ty, dp(12),
                ClueUi.alpha(ClueUi.DANGER, 0.9f));
        text(c, getResources().getString(out ? R.string.clue_live_now : R.string.clue_live_now_inside, Math.round(mag * 100)),
                cx, ty + dp(17), dp(12), out ? ClueUi.ACCENT : ClueUi.TEXT_DIM);

        // The trigger
        float by = ty + dp(36), bw = Math.min(Math.min(radius * 2, w - dp(56)), dp(150)), bl = cx - bw / 2;
        text(c, trigger, bl - dp(14), by, dp(11), ClueUi.TEXT_DIM);
        r.set(bl, by - dp(4), bl + bw, by + dp(4));
        fill.setColor(ClueUi.SURFACE_RAISED);
        c.drawRoundRect(r, dp(4), dp(4), fill);
        float v = Math.max(0f, Math.min(1f, t));
        if (v > 0) {
            r.right = bl + bw * v;
            fill.setColor(ClueUi.ACCENT);
            c.drawRoundRect(r, dp(4), dp(4), fill);
        }
    }

    private static float clamp(float v) {
        return Math.max(-1f, Math.min(1f, v));
    }

    private void text(Canvas c, String s, float x, float y, float size, int color) {
        label.setTextSize(size);
        float wide = label.measureText(s), room = getWidth() - dp(4);
        if (wide > room) {
            label.setTextSize(size * room / wide); // narrower than the line: smaller
        }
        label.setColor(color);
        c.drawText(s, x, y - (label.descent() + label.ascent()) / 2, label);
    }
}
