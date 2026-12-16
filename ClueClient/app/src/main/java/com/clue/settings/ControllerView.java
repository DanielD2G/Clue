package com.clue.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import com.clue.input.Shortcut;
import com.clue.ui.ClueUi;
import com.limelight.nvstream.input.ControllerPacket;

/**
 * CLUE: the controller Settings draws (the Controller section's live controller, the shortcut
 * editor). An original telescopic handheld (a tablet held between two grips, no brand): the left
 * stick and the D-pad on the left grip, the face buttons and the right stick on the right one,
 * bumpers and triggers on top, Select and Start on the grips' inner edges by the tablet, Guide
 * under Select and the paddles under the grips.
 *
 * It draws what it is given: pressed buttons light up, the triggers fill, and each stick shows its
 * travel, its dead zone, where it really is (a dim dot under the ring of its cap) and what a stream
 * sends after the dead zone (the accent dot, at the centre while inside it). A held button can carry
 * a progress ring ({@link #setHold}).
 *
 * The drawing lives in a 1000 x 490 space scaled to fit the view. Settings only.
 */
final class ControllerView extends View {
    private static final float W = 1000, H = 490;
    private static final float STICK_TRAVEL = 48;  // the stick cap's travel, in drawing units
    private static final float FACE_R = 19;

    // Where the controls sit
    private static final float LSX = 120, LSY = 190, RSX = 835, RSY = 340;
    private static final float DPX = 165, DPY = 340, FX = 880, FY = 190;
    // Select and Start sit on the grips above the stick and the face buttons, clear of the tablet (230..770)
    private static final float SELX = 192, SELY = 98, STX = 808, STY = 98, PILL_HW = 30, PILL_HH = 15;
    private static final float GX = 196, GY = 412;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path leftGrip = new Path(), rightGrip = new Path();

    private int buttons;
    private float lx, ly, rx, ry, lt, rt;
    private float leftDz = 0.07f, rightDz = 0.07f;
    private int holdButton;
    private float holdFraction;
    private String title, sub, device;
    private boolean testMode = true;
    private boolean flipped; // the face buttons carry the letters a stream sends (Swap A/B and X/Y)
    private String hint;

    ControllerView(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(ClueUi.font(500));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        // The grips, built once: a wide rounded top, a deeper handle at the outer bottom
        float[] left = {70, 70, 24, 24, 24, 24, 96, 96};
        float[] right = {24, 24, 70, 70, 96, 96, 24, 24};
        leftGrip.addRoundRect(new RectF(24, 66, 252, 450), left, Path.Direction.CW);
        rightGrip.addRoundRect(new RectF(748, 66, 976, 450), right, Path.Direction.CW);
    }

    /** The pad's state: {@link Shortcut} button bits, sticks -1..1 (Y down), triggers 0..1. */
    void setState(int buttons, float lx, float ly, float rx, float ry, float lt, float rt) {
        this.buttons = buttons;
        this.lx = lx;
        this.ly = ly;
        this.rx = rx;
        this.ry = ry;
        this.lt = lt;
        this.rt = rt;
        invalidate();
    }

    /** The dead zones as fractions of the stick's travel (0.07 for 7 %). */
    void setDeadzones(float left, float right) {
        leftDz = left;
        rightDz = right;
        invalidate();
    }

    /** A progress ring around {@code button} (a ControllerPacket flag), 0..1; 0 hides it. */
    void setHold(int button, float fraction) {
        holdButton = fraction > 0 ? button : 0;
        holdFraction = fraction;
        invalidate();
    }

    /** A message on the tablet's screen in place of the pad's name (null: none). */
    void setMessage(String title, String sub) {
        this.title = title;
        this.sub = sub;
        invalidate();
    }

    /** A line at the bottom of the tablet's screen (null: none). */
    void setHint(String hint) {
        this.hint = hint;
        invalidate();
    }

    /** Swap A/B and X/Y: each face button shows the letter a stream sends for it. */
    void setFlipped(boolean on) {
        flipped = on;
        invalidate();
    }

    void setDevice(String name) {
        device = name;
        invalidate();
    }

    /**
     * The live controller shows each stick's dead zone and what a stream sends; the shortcut editor shows
     * only the buttons (false).
     */
    void setTestMode(boolean on) {
        testMode = on;
        invalidate();
    }

    /**
     * The button drawn under the view point ({@code vx}, {@code vy}), as a {@link Shortcut} bit, or 0.
     * Each control's area is a little larger than its drawing, for fingers.
     */
    int buttonAt(float vx, float vy) {
        float s = Math.min(getWidth() / W, getHeight() / H);
        if (s <= 0) {
            return 0;
        }
        float x = (vx - (getWidth() - W * s) / 2) / s, y = (vy - (getHeight() - H * s) / 2) / s;
        final float t = 10; // extra reach, in drawing units
        if (in(x, y, 70, 4, 210, 34, t)) {
            return Shortcut.LT;
        }
        if (in(x, y, 790, 4, 930, 34, t)) {
            return Shortcut.RT;
        }
        if (in(x, y, 50, 40, 232, 62, t)) {
            return ControllerPacket.LB_FLAG;
        }
        if (in(x, y, 768, 40, 950, 62, t)) {
            return ControllerPacket.RB_FLAG;
        }
        if (near(x, y, FX, FY + 45, FACE_R + t)) {
            return ControllerPacket.A_FLAG;
        }
        if (near(x, y, FX + 45, FY, FACE_R + t)) {
            return ControllerPacket.B_FLAG;
        }
        if (near(x, y, FX - 45, FY, FACE_R + t)) {
            return ControllerPacket.X_FLAG;
        }
        if (near(x, y, FX, FY - 45, FACE_R + t)) {
            return ControllerPacket.Y_FLAG;
        }
        if (in(x, y, SELX - PILL_HW, SELY - PILL_HH, SELX + PILL_HW, SELY + PILL_HH, t)) {
            return ControllerPacket.BACK_FLAG;
        }
        if (in(x, y, STX - PILL_HW, STY - PILL_HH, STX + PILL_HW, STY + PILL_HH, t)) {
            return ControllerPacket.PLAY_FLAG;
        }
        if (near(x, y, GX, GY, 14 + t)) {
            return ControllerPacket.SPECIAL_BUTTON_FLAG;
        }
        // The D-pad's arms: whichever side of the centre the touch is on
        if (near(x, y, DPX, DPY, 43 + t) && !near(x, y, DPX, DPY, 9)) {
            float dx = x - DPX, dy = y - DPY;
            if (Math.abs(dx) > Math.abs(dy)) {
                return dx < 0 ? ControllerPacket.LEFT_FLAG : ControllerPacket.RIGHT_FLAG;
            }
            return dy < 0 ? ControllerPacket.UP_FLAG : ControllerPacket.DOWN_FLAG;
        }
        if (near(x, y, LSX, LSY, STICK_TRAVEL + 24)) {
            return ControllerPacket.LS_CLK_FLAG;
        }
        if (near(x, y, RSX, RSY, STICK_TRAVEL + 24)) {
            return ControllerPacket.RS_CLK_FLAG;
        }
        if (in(x, y, 55, 456, 135, 484, t)) {
            return ControllerPacket.PADDLE3_FLAG;
        }
        if (in(x, y, 145, 456, 225, 484, t)) {
            return ControllerPacket.PADDLE4_FLAG;
        }
        if (in(x, y, 775, 456, 855, 484, t)) {
            return ControllerPacket.PADDLE2_FLAG;
        }
        if (in(x, y, 865, 456, 945, 484, t)) {
            return ControllerPacket.PADDLE1_FLAG;
        }
        return 0;
    }

    private static boolean in(float x, float y, float l, float t, float r, float b, float reach) {
        return x >= l - reach && x <= r + reach && y >= t - reach && y <= b + reach;
    }

    private static boolean near(float x, float y, float cx, float cy, float radius) {
        float dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy <= radius * radius;
    }

    /** The value a stream sends for this stick: nothing inside the dead zone, as ControllerHandler. */
    static boolean outside(float x, float y, float deadzone) {
        return x * x + y * y > deadzone * deadzone;
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getWidth() / W, getHeight() / H);
        if (s <= 0) {
            return;
        }
        c.save();
        c.translate((getWidth() - W * s) / 2, (getHeight() - H * s) / 2);
        c.scale(s, s);
        line.setStrokeWidth(Math.max(1.5f, 1f / s));

        drawTop(c);

        // Grips under the tablet's edges
        fill.setColor(0xFF15181C);
        c.drawPath(leftGrip, fill);
        c.drawPath(rightGrip, fill);
        line.setColor(ClueUi.LINE2);
        c.drawPath(leftGrip, line);
        c.drawPath(rightGrip, line);

        // The tablet and its screen
        r.set(230, 92, 770, 420);
        fill.setColor(0xFF0E1013);
        c.drawRoundRect(r, 18, 18, fill);
        c.drawRoundRect(r, 18, 18, line);
        r.set(242, 104, 758, 408);
        fill.setColor(0xFF07080A);
        c.drawRoundRect(r, 10, 10, fill);
        drawScreen(c);

        drawStick(c, LSX, LSY, lx, ly, leftDz, ControllerPacket.LS_CLK_FLAG);
        drawStick(c, RSX, RSY, rx, ry, rightDz, ControllerPacket.RS_CLK_FLAG);
        drawDpad(c);
        face(c, FX, FY + 45, ControllerPacket.A_FLAG, flipped ? "B" : "A");
        face(c, FX + 45, FY, ControllerPacket.B_FLAG, flipped ? "A" : "B");
        face(c, FX - 45, FY, ControllerPacket.X_FLAG, flipped ? "Y" : "X");
        face(c, FX, FY - 45, ControllerPacket.Y_FLAG, flipped ? "X" : "Y");
        pill(c, SELX, SELY, PILL_HW, PILL_HH, ControllerPacket.BACK_FLAG, "Select", 14);
        pill(c, STX, STY, PILL_HW, PILL_HH, ControllerPacket.PLAY_FLAG, "Start", 14);
        round(c, GX, GY, 14, ControllerPacket.SPECIAL_BUTTON_FLAG, "⌂", 19);
        // Paddles under the grips: P3 / P4 on the left, P1 / P2 on the right (as an Elite's)
        pill(c, 95, 470, 40, 14, ControllerPacket.PADDLE3_FLAG, "P3", 15);
        pill(c, 185, 470, 40, 14, ControllerPacket.PADDLE4_FLAG, "P4", 15);
        pill(c, 815, 470, 40, 14, ControllerPacket.PADDLE2_FLAG, "P2", 15);
        pill(c, 905, 470, 40, 14, ControllerPacket.PADDLE1_FLAG, "P1", 15);
        c.restore();
    }

    private void drawTop(Canvas c) {
        trigger(c, 70, 210, lt, (buttons & Shortcut.LT) != 0 || lt >= Shortcut.TRIGGER_THRESHOLD, "LT");
        trigger(c, 790, 930, rt, (buttons & Shortcut.RT) != 0 || rt >= Shortcut.TRIGGER_THRESHOLD, "RT");
        bumper(c, 50, 232, ControllerPacket.LB_FLAG, "LB");
        bumper(c, 768, 950, ControllerPacket.RB_FLAG, "RB");
    }

    private void trigger(Canvas c, float l, float rr, float value, boolean on, String name) {
        r.set(l, 4, rr, 34);
        fill.setColor(ClueUi.SURFACE_RAISED);
        c.drawRoundRect(r, 12, 12, fill);
        float v = Math.max(0f, Math.min(1f, value));
        if (v > 0) {
            c.save();
            c.clipRect(l, 4, l + (rr - l) * v, 34);
            fill.setColor(on ? ClueUi.ACCENT : ClueUi.alpha(ClueUi.ACCENT, 0.55f));
            c.drawRoundRect(r, 12, 12, fill);
            c.restore();
        }
        line.setColor(on ? ClueUi.ACCENT : ClueUi.LINE2);
        c.drawRoundRect(r, 12, 12, line);
        text(c, name, (l + rr) / 2, 19, 20, on ? ClueUi.INK : ClueUi.TEXT_DIM);
    }

    private void bumper(Canvas c, float l, float rr, int flag, String name) {
        boolean on = (buttons & flag) != 0;
        r.set(l, 40, rr, 62);
        fill.setColor(on ? ClueUi.ACCENT : ClueUi.SURFACE_RAISED);
        c.drawRoundRect(r, 11, 11, fill);
        line.setColor(on ? ClueUi.ACCENT : ClueUi.LINE2);
        c.drawRoundRect(r, 11, 11, line);
        text(c, name, (l + rr) / 2, 51, 18, on ? ClueUi.INK : ClueUi.TEXT_DIM);
        hold(c, flag, (l + rr) / 2, 51, (rr - l) / 2 + 6);
    }

    private void drawScreen(Canvas c) {
        if (title != null) {
            fit(c, title, sub != null ? 236 : 256, 40, ClueUi.TEXT);
            if (sub != null) {
                fit(c, sub, 290, 22, ClueUi.TEXT_DIM);
            }
        } else if (device != null) {
            fit(c, device, 256, 24, ClueUi.TEXT_DIM);
        }
        if (hint != null) {
            fit(c, hint, 378, 20, ClueUi.alpha(ClueUi.TEXT_DIM, 0.8f));
        }
    }

    private void drawStick(Canvas c, float cx, float cy, float x, float y, float dz, int click) {
        boolean pressed = (buttons & click) != 0;
        // The well and the travel
        fill.setColor(0xFF0B0D10);
        c.drawCircle(cx, cy, STICK_TRAVEL + 24, fill);
        line.setColor(ClueUi.LINE2);
        c.drawCircle(cx, cy, STICK_TRAVEL + 24, line);
        line.setColor(ClueUi.alpha(ClueUi.TEXT_DIM, 0.25f));
        c.drawCircle(cx, cy, STICK_TRAVEL, line);
        if (testMode) {
            // The dead zone
            float dzr = Math.max(1f, STICK_TRAVEL * dz);
            fill.setColor(ClueUi.alpha(ClueUi.DANGER, 0.16f));
            c.drawCircle(cx, cy, dzr, fill);
            line.setColor(ClueUi.alpha(ClueUi.DANGER, 0.55f));
            c.drawCircle(cx, cy, dzr, line);
        }
        // The cap where the stick really is
        float px = cx + clamp(x) * STICK_TRAVEL, py = cy + clamp(y) * STICK_TRAVEL;
        fill.setColor(pressed ? ClueUi.alpha(ClueUi.ACCENT, 0.35f) : ClueUi.alpha(ClueUi.SURFACE_PRESSED, 0.85f));
        c.drawCircle(px, py, 26, fill);
        line.setColor(pressed ? ClueUi.ACCENT : ClueUi.alpha(ClueUi.TEXT_DIM, 0.6f));
        c.drawCircle(px, py, 26, line);
        fill.setColor(pressed && !testMode ? ClueUi.ACCENT : ClueUi.TEXT_DIM);
        c.drawCircle(px, py, 5, fill);
        if (testMode) {
            // What a stream sends
            boolean out = outside(x, y, dz);
            fill.setColor(ClueUi.ACCENT);
            c.drawCircle(out ? px : cx, out ? py : cy, 7, fill);
        }
        text(c, click == ControllerPacket.LS_CLK_FLAG ? "L3" : "R3", cx, cy + STICK_TRAVEL + 40, 16,
                pressed ? ClueUi.ACCENT : ClueUi.alpha(ClueUi.TEXT_DIM, 0.7f));
    }

    private static float clamp(float v) {
        return Math.max(-1f, Math.min(1f, v));
    }

    private void drawDpad(Canvas c) {
        float arm = 30, half = 13;
        // The cross's base
        fill.setColor(ClueUi.SURFACE_RAISED);
        r.set(DPX - half, DPY - arm - half, DPX + half, DPY + arm + half);
        c.drawRoundRect(r, 6, 6, fill);
        r.set(DPX - arm - half, DPY - half, DPX + arm + half, DPY + half);
        c.drawRoundRect(r, 6, 6, fill);
        arm(c, DPX - half, DPY - arm - half, DPX + half, DPY - half, ControllerPacket.UP_FLAG);
        arm(c, DPX - half, DPY + half, DPX + half, DPY + arm + half, ControllerPacket.DOWN_FLAG);
        arm(c, DPX - arm - half, DPY - half, DPX - half, DPY + half, ControllerPacket.LEFT_FLAG);
        arm(c, DPX + half, DPY - half, DPX + arm + half, DPY + half, ControllerPacket.RIGHT_FLAG);
    }

    private void arm(Canvas c, float l, float t, float rr, float b, int flag) {
        boolean on = (buttons & flag) != 0;
        r.set(l, t, rr, b);
        if (on) {
            fill.setColor(ClueUi.ACCENT);
            c.drawRoundRect(r, 6, 6, fill);
        }
        line.setColor(on ? ClueUi.ACCENT : ClueUi.LINE2);
        c.drawRoundRect(r, 6, 6, line);
    }

    private void face(Canvas c, float x, float y, int flag, String name) {
        round(c, x, y, FACE_R, flag, name, 21);
    }

    private void round(Canvas c, float x, float y, float radius, int flag, String name, float size) {
        boolean on = (buttons & flag) != 0;
        fill.setColor(on ? ClueUi.ACCENT : ClueUi.SURFACE_RAISED);
        c.drawCircle(x, y, radius, fill);
        line.setColor(on ? ClueUi.ACCENT : ClueUi.LINE2);
        c.drawCircle(x, y, radius, line);
        text(c, name, x, y, size, on ? ClueUi.INK : ClueUi.TEXT);
        hold(c, flag, x, y, radius + 7);
    }

    private void pill(Canvas c, float x, float y, float halfW, float halfH, int flag, String name, float size) {
        boolean on = (buttons & flag) != 0;
        r.set(x - halfW, y - halfH, x + halfW, y + halfH);
        fill.setColor(on ? ClueUi.ACCENT : ClueUi.SURFACE_RAISED);
        c.drawRoundRect(r, halfH, halfH, fill);
        line.setColor(on ? ClueUi.ACCENT : ClueUi.LINE2);
        c.drawRoundRect(r, halfH, halfH, line);
        text(c, name, x, y, size, on ? ClueUi.INK : ClueUi.TEXT_DIM);
        hold(c, flag, x, y, halfW + 8);
    }

    // The hold ring, when this button carries it
    private void hold(Canvas c, int flag, float x, float y, float radius) {
        if (holdButton != flag || holdFraction <= 0) {
            return;
        }
        float w = line.getStrokeWidth();
        line.setStrokeWidth(4);
        line.setColor(ClueUi.alpha(ClueUi.TEXT, 0.18f));
        c.drawCircle(x, y, radius, line);
        line.setColor(ClueUi.ACCENT);
        r.set(x - radius, y - radius, x + radius, y + radius);
        c.drawArc(r, -90, 360 * Math.min(1f, holdFraction), false, line);
        line.setStrokeWidth(w);
    }

    // A line on the tablet's screen, centred, smaller when it would not fit its width
    private void fit(Canvas c, String s, float y, float size, int color) {
        label.setTextSize(size);
        float w = label.measureText(s), max = 470;
        text(c, s, 500, y, w > max ? size * max / w : size, color);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color) {
        label.setTextSize(size);
        label.setColor(color);
        // Centred on y
        c.drawText(s, x, y - (label.descent() + label.ascent()) / 2, label);
    }
}
