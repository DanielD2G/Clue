package com.clue.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * CLUE: the redesign's selection pill (mockups' M7, {@code Clue.glide}). It sits behind a row of
 * tabs (or a column of sections), fills its parent, and draws one rounded rectangle under the
 * current item. When the current item changes it glides there and stretches on the way: the
 * leading edge springs ahead (damping 0.62, stiffness 700) and the trailing edge follows 40 ms
 * later on a softer spring (0.78, 360), the same springs as {@code ClueRailView}.
 *
 * The items must be children of the same parent as this view, so their left/top are in its frame.
 * UI only: it never runs while a stream frame is being produced unless a menu is open.
 */
public final class GlidePill extends View {
    public static final int X = 0, Y = 1;
    private static final long GLIDE_MS = 700, TRAIL_DELAY_MS = 40;
    private static final float LEAD_DAMPING = 0.62f, LEAD_STIFFNESS = 700f;
    private static final float TRAIL_DAMPING = 0.78f, TRAIL_STIFFNESS = 360f;

    private final int axis;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float corner;
    private float inset;
    // Current pill edges along the axis, and the cross-axis edges (taken from the item)
    private float a = Float.NaN, b = Float.NaN, c0, c1;
    private ValueAnimator anim;

    public GlidePill(Context context, int axis, int fillColor, int strokeColor, float strokeWidthPx, float cornerPx) {
        super(context);
        this.axis = axis;
        fill.setColor(fillColor);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(strokeColor);
        stroke.setStrokeWidth(strokeWidthPx);
        corner = cornerPx;
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        // The pill never sizes its parent: it fills the size its siblings give (0 until then)
        setMeasuredDimension(MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(widthSpec) : 0,
                MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(heightSpec) : 0);
    }

    /** Shrinks the cross-axis edges by this much (a pill inside a padded strip). */
    public void setCrossInset(float px) {
        inset = px;
    }

    public void setColors(int fillColor, int strokeColor) {
        fill.setColor(fillColor);
        stroke.setColor(strokeColor);
        invalidate();
    }

    /** Puts the pill on {@code to} with no motion. */
    public void snapTo(View to) {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        if (to == null) {
            return;
        }
        a = start(to);
        b = a + size(to);
        cross(to);
        invalidate();
    }

    /** Glides from where the pill is (or from {@code from}) to {@code to}. */
    public void glideTo(View from, View to) {
        glideTo(from, to, 0f);
    }

    /**
     * Glides as if the glide had started {@code elapsedMs} ago: a screen opened by a tab tap picks up
     * the glide the screen below started (the springs are a function of time).
     */
    public void glideTo(View from, View to, float elapsedMs) {
        final float offset = Math.max(0f, Math.min(GLIDE_MS, elapsedMs));
        if (to == null) {
            return;
        }
        if (to.getWidth() == 0 || (Float.isNaN(a) && from == null)) {
            // Not laid out yet: place it once it is
            post(() -> {
                if (from != null && from.getWidth() > 0 && offset < GLIDE_MS) {
                    glideTo(from, to, offset + 16);
                } else {
                    snapTo(to);
                }
            });
            return;
        }
        final float f0 = !Float.isNaN(a) ? a : start(from), f1 = !Float.isNaN(b) ? b : start(from) + size(from);
        final float t0 = start(to), t1 = t0 + size(to);
        if (anim != null) {
            anim.cancel();
        }
        cross(to);
        final boolean forward = t0 > f0;
        // The animator's fraction times GLIDE_MS is the springs' time, so the system animation
        // scale slows the glide down like every other animation
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(Math.max(1, Math.round(GLIDE_MS - offset)));
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(v -> {
            float ms = offset + v.getAnimatedFraction() * (GLIDE_MS - offset);
            float lead = spring(ms / 1000f, LEAD_DAMPING, LEAD_STIFFNESS);
            float trail = spring(Math.max(0f, ms - TRAIL_DELAY_MS) / 1000f, TRAIL_DAMPING, TRAIL_STIFFNESS);
            float na = f0 + (t0 - f0) * (forward ? trail : lead);
            float nb = f1 + (t1 - f1) * (forward ? lead : trail);
            a = Math.min(na, nb - 1);
            b = nb;
            invalidate();
        });
        anim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!cancelled) {
                    a = t0;
                    b = t1;
                    invalidate();
                }
            }
        });
        anim.start();
    }

    // CLUE: no size of its own: in a wrap-content parent (the top bar's capsule) it must not claim
    // the whole width offered; the parent then stretches it to its own size
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(widthMeasureSpec) : 0,
                MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(heightMeasureSpec) : 0);
    }

    private float start(View v) {
        return axis == X ? v.getLeft() : v.getTop();
    }

    private float size(View v) {
        return axis == X ? v.getWidth() : v.getHeight();
    }

    private void cross(View v) {
        c0 = (axis == X ? v.getTop() : v.getLeft()) + inset;
        c1 = (axis == X ? v.getBottom() : v.getRight()) - inset;
    }

    // Spring from 0 to 1 starting at rest (unit mass), as in the mockups and ClueRailView
    static float spring(float t, float zeta, float stiffness) {
        float w = (float) Math.sqrt(stiffness);
        float wd = w * (float) Math.sqrt(1 - zeta * zeta);
        float e = (float) Math.exp(-zeta * w * t);
        return 1 - e * ((float) Math.cos(wd * t) + (zeta * w / wd) * (float) Math.sin(wd * t));
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (Float.isNaN(a)) {
            return;
        }
        if (axis == X) {
            rect.set(a, c0, b, c1);
        } else {
            rect.set(c0, a, c1, b);
        }
        float r = Math.min(corner, Math.min(rect.width(), rect.height()) / 2);
        canvas.drawRoundRect(rect, r, r, fill);
        if (stroke.getStrokeWidth() > 0 && Color.alpha(stroke.getColor()) > 0) {
            float h = stroke.getStrokeWidth() / 2;
            rect.inset(h, h);
            canvas.drawRoundRect(rect, r - h, r - h, stroke);
        }
    }

    private static final class Color {
        static int alpha(int c) {
            return c >>> 24;
        }
    }
}
