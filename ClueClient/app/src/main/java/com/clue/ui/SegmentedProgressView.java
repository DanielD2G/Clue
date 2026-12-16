package com.clue.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.PathInterpolator;

/**
 * DroidDeck's loading segments: a row of short 3dp bars, one per stage. Finished stages are
 * filled; the active one carries a 40%-wide runner sweeping across it (1300 ms, fast-out-slow-in),
 * as in DroidDeck's LoadSegments. Only animates while visible (the connect screen). Indeterminate,
 * for the busy dialog ({@link ClueDialog#busy}), the runner sweeps across the whole row instead.
 */
public class SegmentedProgressView extends View {
    private static final int SEGMENTS = 4;
    private static final float SEG_W = 44, SEG_H = 3, GAP = 6;
    private static final int TRACK = 0x1FF2F4F7;   // onBackground at 12%
    private static final int FILL = 0xFF3DDC97; // CLUE green, the accent

    private final float dp;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private int active;
    private float run;
    private boolean indeterminate;
    private final ValueAnimator runner;

    public SegmentedProgressView(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        track.setColor(TRACK);
        fill.setColor(FILL);
        runner = ValueAnimator.ofFloat(-0.4f, 1f);
        runner.setDuration(1300);
        runner.setRepeatCount(ValueAnimator.INFINITE);
        runner.setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        runner.addUpdateListener(a -> {
            run = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    /** No stages: the runner sweeps across every segment, for work of unknown length. */
    public void setIndeterminate(boolean on) {
        if (on != indeterminate) {
            indeterminate = on;
            runner.setDuration(on ? 1600 : 1300);
            invalidate();
        }
    }

    /** Progress 0..1: segments below it are done, the one it falls in is active. */
    public void setProgress(float p) {
        int a = p >= 1f ? SEGMENTS : (int) (Math.max(0f, p) * SEGMENTS);
        if (a != active) {
            active = a;
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getVisibility() == VISIBLE) runner.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        runner.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isShown() && isAttachedToWindow()) {
            if (!runner.isStarted()) runner.start();
        } else {
            runner.cancel();
        }
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension((int) ((SEGMENTS * SEG_W + (SEGMENTS - 1) * GAP) * dp), (int) (SEG_H * dp));
    }

    @Override
    protected void onDraw(Canvas c) {
        float seg = SEG_W * dp, gap = GAP * dp, h = getHeight(), radius = 2 * dp;
        if (indeterminate) {
            float width = getWidth(), left = width * run, right = left + width * 0.4f;
            for (int i = 0; i < SEGMENTS; i++) {
                float x = i * (seg + gap);
                r.set(x, 0, x + seg, h);
                c.drawRoundRect(r, radius, radius, track);
                c.save();
                c.clipRect(r);
                c.drawRect(left, 0, right, h, fill);
                c.restore();
            }
            return;
        }
        for (int i = 0; i < SEGMENTS; i++) {
            float x = i * (seg + gap);
            r.set(x, 0, x + seg, h);
            c.drawRoundRect(r, radius, radius, i < active ? fill : track);
            if (i == active) {
                c.save();
                c.clipRect(r);
                float left = x + seg * run;
                c.drawRect(left, 0, left + seg * 0.4f, h, fill);
                c.restore();
            }
        }
    }
}
