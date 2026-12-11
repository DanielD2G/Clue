package com.clue.ui;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * CLUE: DroidDeck look for the on-screen controls. One instance per element holds every Paint
 * the element draws with, so onElementDraw never allocates. Shaders are only rebuilt from
 * onSizeChanged.
 *
 * Sizes follow the reference screenshot (3.webp) in "reference dp": a trigger pill is 128 wide,
 * the D-pad circle 190, a face button 90. Each element scales those to its own size.
 */
public final class ClueOscStyle {
    public static final int FILL = 0x121417;
    public static final int FILL_RAISED = 0x1A1D22;
    public static final int THUMB = 0x0A0B0D;
    public static final int BORDER = 0x3A4049;
    public static final int BORDER_HI = 0x4E5661;
    public static final int BORDER_LO = 0x30353D;
    public static final int TEXT = 0xF2F4F7;
    public static final int ACCENT = 0x3DDC97; // CLUE green (was 0x1A9FFF)

    public static final int LETTER_Y = 0xF2C94C;
    public static final int LETTER_X = 0x4C9AFF;
    public static final int LETTER_B = 0xFF5A5A;
    public static final int LETTER_A = 0x5BD15B;

    /** Fill alpha relative to the opacity setting: 90% opacity gives about 85% fill. */
    public static final float FILL_ALPHA = 0.95f;

    public final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    public final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    public final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    public final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Shader borderShader;

    public ClueOscStyle() {
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        text.setStyle(Paint.Style.FILL);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        glyph.setStyle(Paint.Style.STROKE);
        glyph.setStrokeCap(Paint.Cap.ROUND);
        glyph.setStrokeJoin(Paint.Join.ROUND);
    }

    /** Call from onSizeChanged: top edge slightly brighter than the bottom one. */
    public void setBorderBounds(float top, float bottom) {
        if (bottom <= top) {
            borderShader = null;
            return;
        }
        borderShader = new LinearGradient(0, top, 0, bottom,
                0xFF000000 | BORDER_HI, 0xFF000000 | BORDER_LO, Shader.TileMode.CLAMP);
    }

    public static int argb(int rgb, int alpha) {
        if (alpha < 0) alpha = 0;
        if (alpha > 255) alpha = 255;
        return (alpha << 24) | (rgb & 0x00FFFFFF);
    }

    public void setFill(int rgb, int alpha) {
        fill.setColor(argb(rgb, alpha));
    }

    /**
     * @param configColor the move/resize colour while editing the layout, 0 while playing
     */
    public void setBorder(float width, int alpha, int configColor, boolean pressed) {
        stroke.setStrokeWidth(width);
        if (configColor != 0) {
            stroke.setShader(null);
            stroke.setColor(configColor);
        } else if (pressed) {
            stroke.setShader(null);
            stroke.setColor(argb(ACCENT, alpha));
        } else if (borderShader != null) {
            stroke.setShader(borderShader);
            stroke.setColor(0xFF000000 | BORDER);
            stroke.setAlpha(alpha);
        } else {
            stroke.setShader(null);
            stroke.setColor(argb(BORDER, alpha));
        }
    }

    /** Draws a centred single line label, baseline computed without allocating. */
    public void drawCenteredText(Canvas canvas, String label, float cx, float cy) {
        float baseline = cy - (text.ascent() + text.descent()) / 2f;
        canvas.drawText(label, cx, baseline, text);
    }

    public static int letterColor(String label) {
        if ("Y".equals(label)) return LETTER_Y;
        if ("X".equals(label)) return LETTER_X;
        if ("B".equals(label)) return LETTER_B;
        if ("A".equals(label)) return LETTER_A;
        return TEXT;
    }

    /** Stroke width of 1.5 reference dp at the given scale, never thinner than one pixel. */
    public static float borderWidth(float scale) {
        float w = 1.5f * scale;
        return w < 1f ? 1f : w;
    }
}
