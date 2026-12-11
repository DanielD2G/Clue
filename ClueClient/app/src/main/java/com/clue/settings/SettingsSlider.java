package com.clue.settings;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import com.clue.ui.ClueUi;

/**
 * CLUE: the settings slider's track (option-1-v2-topbar.html, {@code .slider .track}): a 168x6dp
 * #343A43 track with an accent fill and an 18dp knob on its end. Fill and knob move on the Clue
 * ease in 120 ms. The knob is the text colour while its row holds focus and dim otherwise. A touch
 * on the track drags the value; the row around it takes the controller focus.
 */
public final class SettingsSlider extends View {
    public interface OnDrag {
        /** The finger is at {@code fraction} (0..1) of the track. */
        void onDrag(float fraction);
    }

    private static final long MOVE_MS = 120;
    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float fraction;
    private boolean active;
    private ValueAnimator anim;
    private OnDrag onDrag;

    public SettingsSlider(Context context) {
        super(context);
        dp = getResources().getDisplayMetrics().density;
        // box-shadow: 0 1px 6px rgba(0, 0, 0, 0.5) under the knob
        shadow.setColor(0x80000000);
        shadow.setMaskFilter(new android.graphics.BlurMaskFilter(3 * dp, android.graphics.BlurMaskFilter.Blur.NORMAL));
        setLayerType(LAYER_TYPE_SOFTWARE, null); // the blur mask needs a software layer; it is a 186x18dp view
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setOnDrag(OnDrag listener) {
        onDrag = listener;
    }

    /** Where the value sits on the track, 0..1; {@code animate} glides there in 120 ms. */
    public void setFraction(float to, boolean animate) {
        to = Math.max(0f, Math.min(1f, to));
        if (anim != null) {
            anim.cancel();
        }
        if (!animate || !isAttachedToWindow()) {
            fraction = to;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(fraction, to);
        anim.setDuration(MOVE_MS);
        anim.setInterpolator(ClueUi.EASE);
        anim.addUpdateListener(a -> {
            fraction = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    /** Text-coloured knob while the row holds focus, dim otherwise (no transition, as the mockup). */
    public void setActive(boolean value) {
        if (active != value) {
            active = value;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // The 168dp track, with room for the knob's half on each end
        setMeasuredDimension(Math.round(186 * dp), Math.round(22 * dp));
    }

    private float trackLeft() {
        return 9 * dp;
    }

    private float trackWidth() {
        return 168 * dp;
    }

    @Override
    protected void onDraw(Canvas c) {
        float cy = getHeight() / 2f, l = trackLeft(), w = trackWidth(), h = 6 * dp;
        r.set(l, cy - h / 2, l + w, cy + h / 2);
        paint.setColor(ClueUi.LINE2);
        c.drawRoundRect(r, 3 * dp, 3 * dp, paint);
        float x = l + w * fraction;
        if (fraction > 0f) {
            r.set(l, cy - h / 2, x, cy + h / 2);
            paint.setColor(ClueUi.ACCENT);
            c.drawRoundRect(r, 3 * dp, 3 * dp, paint);
        }
        c.drawCircle(x, cy + dp, 9 * dp, shadow);
        paint.setColor(active ? ClueUi.TEXT : ClueUi.TEXT_DIM);
        c.drawCircle(x, cy, 9 * dp, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (onDrag == null || !isEnabled()) {
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                // fall through
            case MotionEvent.ACTION_MOVE:
                onDrag.onDrag((e.getX() - trackLeft()) / trackWidth());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) {
            anim.cancel();
        }
        super.onDetachedFromWindow();
    }
}
