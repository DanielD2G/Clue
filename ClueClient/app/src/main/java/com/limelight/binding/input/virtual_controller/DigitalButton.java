/**
 * Created by Karim Mreisi.
 */

package com.limelight.binding.input.virtual_controller;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;

import com.clue.ui.ClueOscStyle;

import java.util.ArrayList;
import java.util.List;

/**
 * This is a digital button on screen element. It is used to get click and double click user input.
 */
public class DigitalButton extends VirtualControllerElement {

    /**
     * Listener interface to update registered observers.
     */
    public interface DigitalButtonListener {

        /**
         * onClick event will be fired on button click.
         */
        void onClick();

        /**
         * onLongClick event will be fired on button long click.
         */
        void onLongClick();

        /**
         * onRelease event will be fired on button unpress.
         */
        void onRelease();
    }

    private List<DigitalButtonListener> listeners = new ArrayList<>();
    private String text = "";
    private int icon = -1;
    private long timerLongClickTimeout = 3000;
    private final Runnable longClickRunnable = new Runnable() {
        @Override
        public void run() {
            onLongClickCallback();
        }
    };

    private final Paint paint = new Paint();
    private final RectF rect = new RectF();

    private int layer;
    private DigitalButton movingButton = null;

    boolean inRange(float x, float y) {
        return (this.getX() < x && this.getX() + this.getWidth() > x) &&
                (this.getY() < y && this.getY() + this.getHeight() > y);
    }

    public boolean checkMovement(float x, float y, DigitalButton movingButton) {
        // check if the movement happened in the same layer
        if (movingButton.layer != this.layer) {
            return false;
        }

        // save current pressed state
        boolean wasPressed = isPressed();

        // check if the movement directly happened on the button
        if ((this.movingButton == null || movingButton == this.movingButton)
                && this.inRange(x, y)) {
            // set button pressed state depending on moving button pressed state
            if (this.isPressed() != movingButton.isPressed()) {
                this.setPressed(movingButton.isPressed());
            }
        }
        // check if the movement is outside of the range and the movement button
        // is the saved moving button
        else if (movingButton == this.movingButton) {
            this.setPressed(false);
        }

        // check if a change occurred
        if (wasPressed != isPressed()) {
            if (isPressed()) {
                // is pressed set moving button and emit click event
                this.movingButton = movingButton;
                onClickCallback();
            } else {
                // no longer pressed reset moving button and emit release event
                this.movingButton = null;
                onReleaseCallback();
            }

            invalidate();

            return true;
        }

        return false;
    }

    private void checkMovementForAllButtons(float x, float y) {
        for (VirtualControllerElement element : virtualController.getElements()) {
            if (element != this && element instanceof DigitalButton) {
                ((DigitalButton) element).checkMovement(x, y, this);
            }
        }
    }

    public DigitalButton(VirtualController controller, int elementId, int layer, Context context) {
        super(controller, context, elementId);
        this.layer = layer;
    }

    public void addDigitalButtonListener(DigitalButtonListener listener) {
        listeners.add(listener);
    }

    public void setText(String text) {
        this.text = text;
        // CLUE: face-button letter colour and glyph, resolved once
        letterColor = ClueOscStyle.letterColor(text);
        buildClueGeometry();
        invalidate();
    }

    public void setIcon(int id) {
        this.icon = id;
        // CLUE: load the drawable once instead of on every draw
        iconDrawable = id != -1 ? getResources().getDrawable(id) : null;
        invalidate();
    }

    // CLUE: DroidDeck shapes (3.webp). Everything is preallocated or built in onSizeChanged;
    // onElementDraw only sets colours and draws.
    private static final int KIND_PILL = 0;
    private static final int KIND_FACE = 1;
    private static final int KIND_SMALL = 2;

    private final ClueOscStyle style = new ClueOscStyle();
    private final Path glyphPath = new Path();
    private Drawable iconDrawable;
    private int letterColor = ClueOscStyle.TEXT;
    private float shapeRadius;
    private float borderWidth;
    private boolean hasGlyph;

    private int getKind() {
        switch (elementId) {
            case EID_LT:
            case EID_RT:
            case EID_LB:
            case EID_RB:
            case EID_LSB:
            case EID_RSB:
                return KIND_PILL;
            case EID_A:
            case EID_B:
            case EID_X:
            case EID_Y:
                return KIND_FACE;
            default:
                return KIND_SMALL;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        buildClueGeometry();
    }

    private void buildClueGeometry() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float cx = w / 2f;
        float cy = h / 2f;
        glyphPath.reset();
        hasGlyph = false;

        switch (getKind()) {
            case KIND_PILL: {
                // 128x50 pill with a 14 radius, centred in the element's touch area
                float inset = Math.max(1f, w * 0.04f);
                float pillW = w - 2 * inset;
                float pillH = Math.min(pillW * 50f / 128f, h - 2 * inset);
                float scale = pillW / 128f;
                rect.set(cx - pillW / 2f, cy - pillH / 2f, cx + pillW / 2f, cy + pillH / 2f);
                shapeRadius = Math.min(14f * scale, pillH / 2f);
                borderWidth = ClueOscStyle.borderWidth(scale);
                style.text.setTextSize(Math.min(22f * scale, pillH * 0.5f));
                break;
            }
            case KIND_FACE: {
                float d = Math.min(w, h) * 0.94f;
                float scale = d / 90f;
                rect.set(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f);
                shapeRadius = d / 2f;
                borderWidth = ClueOscStyle.borderWidth(scale);
                style.text.setTextSize(46f * scale);
                break;
            }
            default: {
                float d = Math.min(w, h) * 0.9f;
                float scale = d / 56f;
                rect.set(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f);
                shapeRadius = d / 2f;
                borderWidth = ClueOscStyle.borderWidth(scale);
                style.glyph.setStrokeWidth(Math.max(1f, 2.4f * scale));
                float g = d * 0.2f; // glyph half size
                if ("START".equals(text)) {
                    // menu: three lines
                    for (int i = -1; i <= 1; i++) {
                        glyphPath.moveTo(cx - g, cy + i * g * 0.7f);
                        glyphPath.lineTo(cx + g, cy + i * g * 0.7f);
                    }
                    hasGlyph = true;
                } else if ("BACK".equals(text)) {
                    // view: two overlapping squares
                    float s = g * 1.2f;
                    float o = g * 0.4f;
                    float r = g * 0.25f;
                    glyphPath.addRoundRect(cx - s / 2f - o, cy - s / 2f - o, cx + s / 2f - o, cy + s / 2f - o,
                            r, r, Path.Direction.CW);
                    glyphPath.addRoundRect(cx - s / 2f + o, cy - s / 2f + o, cx + s / 2f + o, cy + s / 2f + o,
                            r, r, Path.Direction.CW);
                    hasGlyph = true;
                } else if ("GUIDE".equals(text)) {
                    // home
                    glyphPath.moveTo(cx - g, cy - g * 0.05f);
                    glyphPath.lineTo(cx, cy - g);
                    glyphPath.lineTo(cx + g, cy - g * 0.05f);
                    glyphPath.moveTo(cx - g * 0.7f, cy - g * 0.3f);
                    glyphPath.lineTo(cx - g * 0.7f, cy + g * 0.9f);
                    glyphPath.lineTo(cx + g * 0.7f, cy + g * 0.9f);
                    glyphPath.lineTo(cx + g * 0.7f, cy - g * 0.3f);
                    hasGlyph = true;
                } else {
                    // any other label: fit the text inside the circle
                    style.text.setTextSize(14f * scale);
                    float tw = style.text.measureText(text);
                    if (tw > d * 0.8f) {
                        style.text.setTextSize(14f * scale * (d * 0.8f / tw));
                    }
                }
                break;
            }
        }
        style.setBorderBounds(rect.top, rect.bottom);
    }

    @Override
    protected void onElementDraw(Canvas canvas) {
        // CLUE: DroidDeck shapes replace Moonlight's outlined ovals
        int alpha = getClueAlpha();
        int configColor = getClueConfigColor();
        boolean pressed = isPressed();
        int kind = getKind();

        style.setFill(ClueOscStyle.FILL, (int) (alpha * ClueOscStyle.FILL_ALPHA));
        canvas.drawRoundRect(rect, shapeRadius, shapeRadius, style.fill);

        if (pressed) {
            // face buttons tint with their letter colour, the rest get the accent wash
            int tint = kind == KIND_FACE ? letterColor : ClueOscStyle.ACCENT;
            style.setFill(tint, (int) (alpha * (kind == KIND_FACE ? 0.4f : 0.22f)));
            canvas.drawRoundRect(rect, shapeRadius, shapeRadius, style.fill);
        }

        style.setBorder(borderWidth, alpha, configColor, pressed && kind != KIND_FACE);
        canvas.drawRoundRect(rect, shapeRadius, shapeRadius, style.stroke);

        if (iconDrawable != null) {
            int pad = (int) (rect.width() * 0.22f);
            iconDrawable.setBounds((int) rect.left + pad, (int) rect.top + pad,
                    (int) rect.right - pad, (int) rect.bottom - pad);
            iconDrawable.setAlpha(alpha);
            iconDrawable.draw(canvas);
        } else if (hasGlyph) {
            style.glyph.setColor(ClueOscStyle.argb(ClueOscStyle.TEXT, alpha));
            canvas.drawPath(glyphPath, style.glyph);
        } else {
            // pressed face buttons switch the letter to white over the tinted fill
            int color = (kind == KIND_FACE && !pressed) ? letterColor : ClueOscStyle.TEXT;
            style.text.setColor(ClueOscStyle.argb(color, alpha));
            style.drawCenteredText(canvas, text, rect.centerX(), rect.centerY());
        }
    }

    private void onClickCallback() {
        _DBG("clicked");
        // notify listeners
        for (DigitalButtonListener listener : listeners) {
            listener.onClick();
        }

        virtualController.getHandler().removeCallbacks(longClickRunnable);
        virtualController.getHandler().postDelayed(longClickRunnable, timerLongClickTimeout);
    }

    private void onLongClickCallback() {
        _DBG("long click");
        // notify listeners
        for (DigitalButtonListener listener : listeners) {
            listener.onLongClick();
        }
    }

    private void onReleaseCallback() {
        _DBG("released");
        // notify listeners
        for (DigitalButtonListener listener : listeners) {
            listener.onRelease();
        }

        // We may be called for a release without a prior click
        virtualController.getHandler().removeCallbacks(longClickRunnable);
    }

    @Override
    public boolean onElementTouchEvent(MotionEvent event) {
        // get masked (not specific to a pointer) action
        float x = getX() + event.getX();
        float y = getY() + event.getY();
        int action = event.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                movingButton = null;
                setPressed(true);
                onClickCallback();

                invalidate();

                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                checkMovementForAllButtons(x, y);

                return true;
            }
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP: {
                setPressed(false);
                onReleaseCallback();

                checkMovementForAllButtons(x, y);

                invalidate();

                return true;
            }
            default: {
            }
        }
        return true;
    }
}
