package com.clue.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;

import com.limelight.R;

/**
 * CLUE: the redesign's switch (mockups' {@code .switch}): a 52x30dp track with a 22dp knob 4dp
 * from the edge. Off: dark track with a hairline and a grey knob. On: accent track and a dark
 * knob 22dp further right. The knob slides on the Clue ease in 220 ms and the track colour fades
 * in 160 ms, as in the mockups. It only draws; the row around it takes the focus and the click.
 */
public final class ClueSwitchView extends View {
    private static final long SLIDE_MS = 220, FADE_MS = 160;
    private final float dp;
    private final int accent, ink, knobOff, trackOff, lineOff;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Interpolator ease;
    private boolean on;
    private float pos, tint; // 0..1 knob position, 0..1 accent tint of the track
    private ValueAnimator slide, fade;

    public ClueSwitchView(Context context) {
        super(context);
        dp = getResources().getDisplayMetrics().density;
        accent = context.getColor(R.color.clue_accent);
        ink = context.getColor(R.color.clue_ink);
        knobOff = context.getColor(R.color.clue_launcher_text_dim);
        trackOff = 0xFF0E1013;
        lineOff = 0xFF343A43;
        ease = AnimationUtils.loadInterpolator(context, R.interpolator.clue_ease);
        setFocusable(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public boolean isOn() {
        return on;
    }

    /** Sets the state; {@code animate} slides the knob (a tap), otherwise it jumps (first bind). */
    public void setOn(boolean value, boolean animate) {
        on = value;
        float to = value ? 1f : 0f;
        if (slide != null) slide.cancel();
        if (fade != null) fade.cancel();
        if (!animate || !isAttachedToWindow()) {
            pos = to;
            tint = to;
            invalidate();
            return;
        }
        slide = ValueAnimator.ofFloat(pos, to);
        slide.setDuration(SLIDE_MS);
        slide.setInterpolator(ease);
        slide.addUpdateListener(a -> {
            pos = (float) a.getAnimatedValue();
            invalidate();
        });
        slide.start();
        fade = ValueAnimator.ofFloat(tint, to);
        fade.setDuration(FADE_MS);
        fade.addUpdateListener(a -> {
            tint = (float) a.getAnimatedValue();
            invalidate();
        });
        fade.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(Math.round(52 * dp), Math.round(30 * dp));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = 52 * dp, h = 30 * dp;
        r.set(0, 0, w, h);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(blend(trackOff, accent, tint));
        c.drawRoundRect(r, h / 2, h / 2, paint);
        if (tint < 1f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp));
            paint.setColor(withAlpha(lineOff, 1f - tint));
            float i = paint.getStrokeWidth() / 2;
            r.inset(i, i);
            c.drawRoundRect(r, h / 2 - i, h / 2 - i, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(blend(knobOff, ink, tint));
        float k = 22 * dp, x = 4 * dp + pos * 22 * dp;
        c.drawCircle(x + k / 2, h / 2, k / 2, paint);
    }

    static int blend(int a, int b, float t) {
        int aa = a >>> 24, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int ba = b >>> 24, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    static int withAlpha(int color, float alpha) {
        return ((int) ((color >>> 24) * alpha) << 24) | (color & 0x00FFFFFF);
    }
}
