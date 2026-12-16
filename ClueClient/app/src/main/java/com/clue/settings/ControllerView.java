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
 * CLUE: the controller test page's drawing. An original telescopic handheld (a tablet held between
 * two grips, no brand): the left stick and the D-pad on the left grip, the face buttons and the
 * right stick on the right one, bumpers and triggers on top, Select and Start on the grips' inner
 * edges by the tablet, Guide under Select and the paddles under the grips.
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
    private static final float SELX = 205, SELY = 112, STX = 795, STY = 112, GX = 196, GY = 412;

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

    void setDevice(String name) {
        device = name;
        invalidate();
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
        face(c, FX, FY + 45, ControllerPacket.A_FLAG, "A");
        face(c, FX + 45, FY, ControllerPacket.B_FLAG, "B");
        face(c, FX - 45, FY, ControllerPacket.X_FLAG, "X");
        face(c, FX, FY - 45, ControllerPacket.Y_FLAG, "Y");
        pill(c, SELX, SELY, 34, 16, ControllerPacket.BACK_FLAG, "Select", 11);
        pill(c, STX, STY, 34, 16, ControllerPacket.PLAY_FLAG, "Start", 11);
        round(c, GX, GY, 14, ControllerPacket.SPECIAL_BUTTON_FLAG, "⌂", 15);
        // Paddles under the grips: P3 / P4 on the left, P1 / P2 on the right (as an Elite's)
        pill(c, 95, 470, 40, 14, ControllerPacket.PADDLE3_FLAG, "P3", 11);
        pill(c, 185, 470, 40, 14, ControllerPacket.PADDLE4_FLAG, "P4", 11);
        pill(c, 815, 470, 40, 14, ControllerPacket.PADDLE2_FLAG, "P2", 11);
        pill(c, 905, 470, 40, 14, ControllerPacket.PADDLE1_FLAG, "P1", 11);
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
        text(c, name, (l + rr) / 2, 19, 14, on ? ClueUi.INK : ClueUi.TEXT_DIM);
    }

    private void bumper(Canvas c, float l, float rr, int flag, String name) {
        boolean on = (buttons & flag) != 0;
        r.set(l, 40, rr, 62);
        fill.setColor(on ? ClueUi.ACCENT : ClueUi.SURFACE_RAISED);
        c.drawRoundRect(r, 11, 11, fill);
        line.setColor(on ? ClueUi.ACCENT : ClueUi.LINE2);
        c.drawRoundRect(r, 11, 11, line);
        text(c, name, (l + rr) / 2, 51, 13, on ? ClueUi.INK : ClueUi.TEXT_DIM);
        hold(c, flag, (l + rr) / 2, 51, (rr - l) / 2 + 6);
    }

    private void drawScreen(Canvas c) {
        if (title != null) {
            text(c, title, 500, sub != null ? 240 : 256, 30, ClueUi.TEXT);
            if (sub != null) {
                text(c, sub, 500, 282, 17, ClueUi.TEXT_DIM);
            }
        } else if (device != null) {
            text(c, device, 500, 256, 18, ClueUi.TEXT_DIM);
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
        // The dead zone
        float dzr = Math.max(1f, STICK_TRAVEL * dz);
        fill.setColor(ClueUi.alpha(ClueUi.DANGER, 0.16f));
        c.drawCircle(cx, cy, dzr, fill);
        line.setColor(ClueUi.alpha(ClueUi.DANGER, 0.55f));
        c.drawCircle(cx, cy, dzr, line);
        // The cap where the stick really is
        float px = cx + clamp(x) * STICK_TRAVEL, py = cy + clamp(y) * STICK_TRAVEL;
        fill.setColor(pressed ? ClueUi.alpha(ClueUi.ACCENT, 0.35f) : ClueUi.alpha(ClueUi.SURFACE_PRESSED, 0.85f));
        c.drawCircle(px, py, 26, fill);
        line.setColor(pressed ? ClueUi.ACCENT : ClueUi.alpha(ClueUi.TEXT_DIM, 0.6f));
        c.drawCircle(px, py, 26, line);
        fill.setColor(ClueUi.TEXT_DIM);
        c.drawCircle(px, py, 5, fill);
        // What a stream sends
        boolean out = outside(x, y, dz);
        fill.setColor(ClueUi.ACCENT);
        c.drawCircle(out ? px : cx, out ? py : cy, 7, fill);
        text(c, click == ControllerPacket.LS_CLK_FLAG ? "L3" : "R3", cx, cy + STICK_TRAVEL + 40, 12,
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
        round(c, x, y, FACE_R, flag, name, 16);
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

    private void text(Canvas c, String s, float x, float y, float size, int color) {
        label.setTextSize(size);
        label.setColor(color);
        // Centred on y
        c.drawText(s, x, y - (label.descent() + label.ascent()) / 2, label);
    }
}
