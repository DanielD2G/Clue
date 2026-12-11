package com.clue.launcher;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.limelight.R;

// CLUE: the icon rail, drawn the way DroidDeck's SideRail is: a 64dp surface with a hairline on
// its right edge, items stacked from the top, and one selection pill (14dp corners, 14% accent
// fill) behind the current item. When the current item changes the pill glides there and
// stretches on the way, like DroidDeck's ChipGlide: the leading edge springs ahead (damping 0.62,
// stiffness 700) and the trailing edge follows 40 ms later (damping 0.78, stiffness 360). Only
// the pill and the icon tints animate; the rail itself never moves.
public class ClueRailView extends LinearLayout {
    private static final float LEAD_DAMPING = 0.62f, LEAD_STIFFNESS = 700f;
    private static final float TRAIL_DAMPING = 0.78f, TRAIL_STIFFNESS = 360f;
    private static final long TRAIL_DELAY_MS = 40;
    // Long enough for both springs to settle (the trailing one is the slower)
    private static final long GLIDE_MS = 700;
    private static final long TINT_MS = 220;

    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint();
    private final RectF pill = new RectF();
    private final float corner, line;
    private final int accent, dim;

    private View selected;
    // The pill's top and bottom while it glides; NaN when it sits on the selected item
    private float pillTop = Float.NaN, pillBottom = Float.NaN;
    private ValueAnimator glide;
    private final ArgbEvaluator argb = new ArgbEvaluator();
    private final PathInterpolator ease = new PathInterpolator(0.2f, 0.8f, 0.2f, 1f);
    // Set by ClueRail: the page this rail is on, whether a move to another page has started, and
    // whether this screen was just opened from the rail and its page is still to fade in
    int activeTab = -1;
    boolean leaving, entering;

    public ClueRailView(Context context) {
        this(context, null);
    }

    public ClueRailView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float dp = getResources().getDisplayMetrics().density;
        corner = 14 * dp;
        line = Math.max(1f, Math.round(dp));
        accent = context.getColor(R.color.clue_accent);
        dim = context.getColor(R.color.clue_rail_icon);
        pillPaint.setColor((accent & 0x00FFFFFF) | (Math.round(0.14f * 255) << 24));
        linePaint.setColor(context.getColor(R.color.clue_stroke));
        setWillNotDraw(false);
    }

    /** Puts the pill on {@code item} at once. */
    public void select(View item) {
        if (glide != null) {
            glide.cancel();
            glide = null;
        }
        selected = item;
        pillTop = Float.NaN;
        invalidate();
    }

    /**
     * Puts the pill on {@code from}, then glides it to {@code to} and cross-fades the two icons'
     * tints, {@code atMs} into the motion (the screen before may have started it). Called once the
     * rail is laid out.
     */
    public void glide(final View from, final View to, float atMs) {
        select(to);
        if (from == null || from == to) {
            return;
        }
        final float fromTop = from.getTop(), fromBottom = from.getBottom();
        final float toTop = to.getTop(), toBottom = to.getBottom();
        final boolean down = toTop > fromTop;
        pillTop = fromTop;
        pillBottom = fromBottom;
        final float startMs = Math.max(0f, atMs);
        if (startMs >= GLIDE_MS) {
            pillTop = Float.NaN;
            return;
        }
        tint(from, accent, dim, startMs);
        tint(to, dim, accent, startMs);
        // The animator's fraction times GLIDE_MS is the springs' time, so the system animation
        // scale slows the glide down like every other animation
        glide = ValueAnimator.ofFloat(0f, 1f);
        glide.setDuration((long) (GLIDE_MS - startMs));
        glide.setInterpolator(new LinearInterpolator());
        glide.addUpdateListener(a -> {
            float ms = startMs + a.getAnimatedFraction() * (GLIDE_MS - startMs);
            float lead = spring(ms / 1000f, LEAD_DAMPING, LEAD_STIFFNESS);
            float trail = spring(Math.max(0f, ms - TRAIL_DELAY_MS) / 1000f, TRAIL_DAMPING, TRAIL_STIFFNESS);
            // Moving down the bottom edge leads; moving up the top edge does
            float top = fromTop + (toTop - fromTop) * (down ? trail : lead);
            float bottom = fromBottom + (toBottom - fromBottom) * (down ? lead : trail);
            pillTop = Math.min(top, bottom - 1);
            pillBottom = bottom;
            invalidate();
        });
        glide.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                pillTop = Float.NaN;
                invalidate();
            }
        });
        glide.start();
    }

    // The icon's tint goes from one colour to the other over 220 ms (DroidDeck's railFg), then
    // its own state list (focus, selection) takes over again
    private void tint(View item, int fromColor, int toColor, float startMs) {
        if (!(item instanceof ImageView) || startMs >= TINT_MS) {
            return;
        }
        final ImageView icon = (ImageView) item;
        final ColorStateList states = icon.getImageTintList();
        ValueAnimator t = ValueAnimator.ofFloat(0f, 1f);
        final float start = startMs / TINT_MS;
        t.setDuration((long) (TINT_MS - startMs));
        t.setInterpolator(new LinearInterpolator());
        t.addUpdateListener(a -> icon.setImageTintList(ColorStateList.valueOf((int) argb.evaluate(
                ease.getInterpolation(start + a.getAnimatedFraction() * (1f - start)), fromColor, toColor))));
        t.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                icon.setImageTintList(states);
            }
        });
        icon.setImageTintList(ColorStateList.valueOf((int) argb.evaluate(ease.getInterpolation(start), fromColor, toColor)));
        t.start();
    }

    // Spring from 0 to 1, starting at rest (unit mass), as DroidDeck's spring specs
    private static float spring(float t, float zeta, float stiffness) {
        double omega = Math.sqrt(stiffness);
        double wd = omega * Math.sqrt(1 - zeta * zeta);
        double e = Math.exp(-zeta * omega * t);
        return (float) (1 - e * (Math.cos(wd * t) + zeta * omega / wd * Math.sin(wd * t)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (selected != null && selected.getVisibility() == VISIBLE && selected.getHeight() > 0) {
            float top = Float.isNaN(pillTop) ? selected.getTop() : pillTop;
            float bottom = Float.isNaN(pillTop) ? selected.getBottom() : pillBottom;
            pill.set(selected.getLeft(), top, selected.getRight(), bottom);
            float r = Math.min(corner, Math.min(pill.width(), pill.height()) / 2f);
            canvas.drawRoundRect(pill, r, r, pillPaint);
        }
        // DroidDeck's hairline between the rail and the page
        canvas.drawRect(getWidth() - line, 0, getWidth(), getHeight(), linePaint);
    }
}
