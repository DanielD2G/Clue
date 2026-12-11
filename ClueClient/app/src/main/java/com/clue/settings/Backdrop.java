package com.clue.settings;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.clue.ui.ClueUi;

/**
 * The launcher's backdrop with no art behind it (mockups: {@code .device} with its faint light
 * top-left, under option 1 v2's darker scrim).
 */
final class Backdrop extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private int w = -1, h = -1;
    private Shader glow, side, down, bottom;

    private static int ink(float alpha) {
        return ClueUi.alpha(ClueUi.BG, alpha);
    }

    private void shaders() {
        // radial-gradient(circle at 15% 10%, #13263A 0, transparent 62%) of the farthest corner
        float gx = w * 0.15f, gy = h * 0.10f;
        float far = (float) Math.hypot(w - gx, h - gy);
        glow = new RadialGradient(gx, gy, Math.max(1f, far * 0.62f), 0xFF13263A, 0x0013263A, Shader.TileMode.CLAMP);
        // linear-gradient(90deg, 80% 0, 40% 45%, 20% 100%)
        side = new LinearGradient(0, 0, w, 0, new int[]{ink(0.80f), ink(0.40f), ink(0.20f)}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        // linear-gradient(180deg, 30% 0, 55% 45%, 92% 100%)
        down = new LinearGradient(0, 0, 0, h, new int[]{ink(0.30f), ink(0.55f), ink(0.92f)}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        // radial-gradient(120% 90% at 50% 120%, 92% 0, transparent 70%): a circle squashed to the ellipse
        RadialGradient e = new RadialGradient(0, 0, 1f, new int[]{ink(0.92f), ink(0f)}, new float[]{0f, 0.70f}, Shader.TileMode.CLAMP);
        m.reset();
        m.setScale(w * 1.2f, h * 0.9f);
        m.postTranslate(w * 0.5f, h * 1.2f);
        e.setLocalMatrix(m);
        bottom = e;
    }

    @Override
    public void draw(Canvas c) {
        android.graphics.Rect b = getBounds();
        if (b.width() != w || b.height() != h) {
            w = b.width();
            h = b.height();
            shaders();
        }
        c.save();
        c.translate(b.left, b.top);
        c.drawColor(ClueUi.BG);
        for (Shader s : new Shader[]{glow, side, down, bottom}) {
            paint.setShader(s);
            c.drawRect(0, 0, w, h, paint);
        }
        c.restore();
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
