package com.clue.settings;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ScrollView;

import com.clue.ui.ClueUi;

/**
 * CLUE: the settings panel's clip (option-1-v2-topbar.html, {@code .set-view} with a
 * {@code data-vtrack} panel). It scrolls only as far as the focused row needs to show,
 * clear of the bottom fade, on the Clue ease in 320 ms (the mockups' {@code Clue.reveal}), and fades the
 * content out over its top 8dp and over 48dp ending where the legend starts, so no row shows under
 * the legend's hints (it used to fade over the bottom 64dp, under the 56dp legend). The D-pad moves the focus with the
 * window's own focus search, not ScrollView's page jumps, so the explicit next-focus targets hold.
 * A finger still scrolls it freely.
 */
public final class SettingsScroll extends ScrollView {
    private static final long REVEAL_MS = 320;
    private final float dp;
    private final Paint mask = new Paint();
    private ValueAnimator anim;
    private int fadeTop, fadeBottom, legendBand;
    private LinearGradient topShader, bottomShader;
    private int shaderHeight = -1;

    public SettingsScroll(Context context) {
        super(context);
        dp = getResources().getDisplayMetrics().density;
        fadeTop = Math.round(8 * dp);
        fadeBottom = Math.round(48 * dp);
        legendBand = Math.round(56 * dp); // the legend: 40dp hints 16dp off the bottom
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        setVerticalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFillViewport(true);
        setClipToPadding(false);
    }

    // ---------- focus: scroll just enough, on our own curve ----------

    @Override
    public boolean executeKeyEvent(KeyEvent event) {
        return false; // arrows go to the window's focus search
    }

    @Override
    protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
        return 0; // reveal() does it, with the mockups' insets and curve
    }

    @Override
    public void requestChildFocus(View child, View focused) {
        super.requestChildFocus(child, focused);
        reveal(focused, false);
    }

    /** Scrolls so {@code v} shows: its top at the clip's top, or its bottom 56dp above the clip's bottom. */
    public void reveal(View v, boolean instant) {
        if (getChildCount() == 0 || v == null || getHeight() == 0) {
            return;
        }
        int top = 0;
        View n = v;
        while (n != null && n != getChildAt(0)) {
            top += n.getTop();
            n = n.getParent() instanceof View ? (View) n.getParent() : null;
        }
        if (n == null) {
            return;
        }
        int bottom = top + v.getHeight(), cur = anim != null && anim.isRunning() ? target : getScrollY(), vh = getHeight();
        int y = cur, botInset = legendBand + fadeBottom - Math.round(8 * dp);
        if (top < cur) {
            y = top;
        } else if (bottom + botInset > cur + vh) {
            y = bottom + botInset - vh;
        }
        int max = Math.max(0, getChildAt(0).getHeight() - vh);
        y = Math.max(0, Math.min(max, y));
        if (y != cur) {
            scrollToAnimated(y, instant);
        }
    }

    private int target;

    /** Jumps (instant) or glides to {@code y}. */
    public void scrollToAnimated(int y, boolean instant) {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        target = y;
        if (instant) {
            scrollTo(0, y);
            return;
        }
        anim = ValueAnimator.ofInt(getScrollY(), y);
        anim.setDuration(REVEAL_MS);
        anim.setInterpolator(ClueUi.EASE);
        anim.addUpdateListener(a -> scrollTo(0, (int) a.getAnimatedValue()));
        anim.start();
    }

    @Override
    public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
        if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN && anim != null) {
            anim.cancel(); // a finger takes over from a glide
            anim = null;
        }
        return super.onInterceptTouchEvent(ev);
    }

    // ---------- the fade mask ----------

    @Override
    public void draw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) {
            super.draw(canvas);
            return;
        }
        if (shaderHeight != h) {
            shaderHeight = h;
            topShader = new LinearGradient(0, 0, 0, fadeTop, 0xFF000000, 0x00000000, Shader.TileMode.CLAMP);
            bottomShader = new LinearGradient(0, h - legendBand - fadeBottom, 0, h - legendBand, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP);
        }
        int sy = getScrollY();
        int save = canvas.saveLayer(0, sy, w, sy + h, null);
        super.draw(canvas);
        canvas.translate(0, sy);
        mask.setShader(topShader);
        canvas.drawRect(0, 0, w, fadeTop, mask);
        mask.setShader(bottomShader);
        canvas.drawRect(0, h - legendBand - fadeBottom, w, h, mask);
        canvas.restoreToCount(save);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) {
            anim.cancel();
        }
        super.onDetachedFromWindow();
    }
}
