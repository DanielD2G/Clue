package com.clue.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import com.clue.ui.ClueUi;

/**
 * CLUE: small views of the redesigned launcher (option-1-v2-topbar.html).
 * UI only; nothing here runs while a stream is producing frames.
 */
final class HomeViews {
    private HomeViews() {
    }

    /**
     * A focusable tile with the mockups' {@code .ring-host} behaviour (M5): focused, it scales to 1.04
     * in 220ms and shows a 2dp ring plus a 14% wash (160ms fade); the last-focused tile of a row keeps
     * its ring at 40% (no wash) while focus is elsewhere; pressed, it settles back to 1.0 in 90ms.
     * Children are clipped to the rounded corners.
     */
    static final class RingFrame extends FrameLayout {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float corner;
        private final float ringWidth;
        private final float focusScale;
        private float ringAlpha;
        private float washAlpha;
        private boolean remembered;
        private boolean dimmedWhenOff;
        private ValueAnimator fade;
        private Runnable onFocus;

        RingFrame(Context c, float cornerPx, int ringColor, int washColor, float focusScale) {
            super(c);
            corner = cornerPx;
            ringWidth = ClueUi.dpf(c, 2);
            this.focusScale = focusScale;
            com.clue.ui.FocusRoom.setLift(this, focusScale);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(ringWidth);
            ring.setColor(ringColor);
            wash.setColor(washColor);
            setFocusable(true);
            setClickable(true);
            setWillNotDraw(false);
            setClipChildren(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
                }
            });
            setClipToOutline(true);
        }

        void setOnFocus(Runnable r) {
            onFocus = r;
        }

        void setRingColor(int c) {
            ring.setColor(c);
            invalidate();
        }

        /** The row's remembered tile: its ring stays at 40% while focus is elsewhere. */
        void setRemembered(boolean r) {
            if (remembered != r) {
                remembered = r;
                animateRing();
            }
        }

        @Override
        protected void onFocusChanged(boolean gained, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(gained, direction, previous);
            animateRing();
            animate().cancel();
            animate().scaleX(gained ? focusScale : 1f).scaleY(gained ? focusScale : 1f).setDuration(220)
                    .setInterpolator(ClueUi.EASE).start();
            if (gained) {
                setTranslationZ(ClueUi.dpf(getContext(), 2));
                if (onFocus != null) {
                    onFocus.run();
                }
            } else {
                setTranslationZ(0f);
            }
        }

        @Override
        public void setPressed(boolean pressed) {
            boolean was = isPressed();
            super.setPressed(pressed);
            if (was == pressed) {
                return;
            }
            float to = pressed ? 1f : isFocused() ? focusScale : 1f;
            animate().cancel();
            animate().scaleX(to).scaleY(to).setDuration(pressed ? 90 : 140).setInterpolator(ClueUi.EASE).start();
        }

        private void animateRing() {
            final float r0 = ringAlpha, w0 = washAlpha;
            final float r1 = isFocused() ? 1f : remembered ? 0.4f : 0f;
            final float w1 = isFocused() ? 1f : 0f;
            if (fade != null) {
                fade.cancel();
            }
            fade = ValueAnimator.ofFloat(0f, 1f);
            fade.setDuration(160);
            fade.addUpdateListener(a -> {
                float f = a.getAnimatedFraction();
                ringAlpha = r0 + (r1 - r0) * f;
                washAlpha = w0 + (w1 - w0) * f;
                invalidate();
            });
            fade.start();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (ringAlpha <= 0.001f && washAlpha <= 0.001f) {
                return;
            }
            rect.set(0, 0, getWidth(), getHeight());
            if (washAlpha > 0.001f && (wash.getColor() >>> 24) > 0) {
                int base = wash.getColor();
                int a = base >>> 24;
                wash.setAlpha(Math.round(a * washAlpha));
                canvas.drawRoundRect(rect, corner, corner, wash);
                wash.setColor(base);
            }
            float h = ringWidth / 2;
            rect.inset(h, h);
            ring.setAlpha(Math.round(255 * ringAlpha));
            canvas.drawRoundRect(rect, corner - h, corner - h, ring);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (fade != null) {
                fade.cancel();
            }
            super.onDetachedFromWindow();
        }
    }

    /**
     * A clip that fades its content out at the top and bottom edges (the mockups' mask-image on the
     * shelves, the library grid and the settings panel).
     */
    static final class FadeFrame extends FrameLayout {
        private final Paint paint = new Paint();
        private final float top;
        private final float bottom;
        private LinearGradient topShader, bottomShader;
        private int shaderHeight = -1;

        FadeFrame(Context c, float topPx, float bottomPx) {
            super(c);
            top = topPx;
            bottom = bottomPx;
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            setClipChildren(true);
            setTag(com.limelight.R.id.clue_keep_clip, Boolean.TRUE); // shelves slide under the hero here: FocusRoom leaves this clip alone
            setWillNotDraw(false);
        }

        @Override
        public void draw(Canvas canvas) {
            int h = getHeight(), w = getWidth();
            // Everything (children with elevation included) goes into one layer, then the edges are cut
            int saved = canvas.saveLayer(0, 0, w, h, null);
            super.draw(canvas);
            if (h != shaderHeight) {
                shaderHeight = h;
                topShader = new LinearGradient(0, 0, 0, top, 0xFF000000, 0x00000000, Shader.TileMode.CLAMP);
                bottomShader = new LinearGradient(0, h - bottom, 0, h, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP);
            }
            if (top > 0) {
                paint.setShader(topShader);
                canvas.drawRect(0, 0, w, top, paint);
            }
            if (bottom > 0) {
                paint.setShader(bottomShader);
                canvas.drawRect(0, h - bottom, w, h, paint);
            }
            canvas.restoreToCount(saved);
        }
    }
}
