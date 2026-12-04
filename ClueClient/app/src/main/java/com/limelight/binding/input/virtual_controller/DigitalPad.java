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
import android.view.MotionEvent;

import java.util.ArrayList;
import java.util.List;

public class DigitalPad extends VirtualControllerElement {
    public final static int DIGITAL_PAD_DIRECTION_NO_DIRECTION = 0;
    int direction = DIGITAL_PAD_DIRECTION_NO_DIRECTION;
    public final static int DIGITAL_PAD_DIRECTION_LEFT = 1;
    public final static int DIGITAL_PAD_DIRECTION_UP = 2;
    public final static int DIGITAL_PAD_DIRECTION_RIGHT = 4;
    public final static int DIGITAL_PAD_DIRECTION_DOWN = 8;
    List<DigitalPadListener> listeners = new ArrayList<>();

    private static final int DPAD_MARGIN = 5;

    private final Paint paint = new Paint();

    public DigitalPad(VirtualController controller, Context context) {
        super(controller, context, EID_DPAD);
    }

    public void addDigitalPadListener(DigitalPadListener listener) {
        listeners.add(listener);
    }

    // CLUE: DroidDeck D-pad (3.webp): a dark disc holding a "+" of rounded arms with chevrons.
    // All geometry is built in onSizeChanged; onElementDraw only sets colours and draws.
    private final ClueOscStyle style = new ClueOscStyle();
    private final Path plusPath = new Path();
    private final Path barPath = new Path();
    private final Path chevLeft = new Path();
    private final Path chevUp = new Path();
    private final Path chevRight = new Path();
    private final Path chevDown = new Path();
    private final RectF armLeft = new RectF();
    private final RectF armUp = new RectF();
    private final RectF armRight = new RectF();
    private final RectF armDown = new RectF();
    private float discCx, discCy, discRadius, armRadius, borderWidth;

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);

        float scale = Math.min(w, h) / 190f;
        borderWidth = ClueOscStyle.borderWidth(scale);
        discCx = w / 2f;
        discCy = h / 2f;
        discRadius = Math.min(w, h) / 2f - borderWidth;

        float r = discRadius;
        float ext = 0.79f * r;   // arm reach from the centre
        float half = 0.25f * r;  // half the arm thickness
        armRadius = 0.09f * r;
        float cx = discCx, cy = discCy;

        armLeft.set(cx - ext, cy - half, cx - half, cy + half);
        armRight.set(cx + half, cy - half, cx + ext, cy + half);
        armUp.set(cx - half, cy - ext, cx + half, cy - half);
        armDown.set(cx - half, cy + half, cx + half, cy + ext);

        plusPath.reset();
        plusPath.addRoundRect(cx - ext, cy - half, cx + ext, cy + half, armRadius, armRadius, Path.Direction.CW);
        barPath.reset();
        barPath.addRoundRect(cx - half, cy - ext, cx + half, cy + ext, armRadius, armRadius, Path.Direction.CW);
        plusPath.op(barPath, Path.Op.UNION);

        float dc = 0.52f * r;  // chevron centre distance
        float k = 0.1f * r;    // chevron half size
        float n = k * 0.55f;   // chevron depth
        chevLeft.reset();
        chevLeft.moveTo(cx - dc + n, cy - k);
        chevLeft.lineTo(cx - dc - n, cy);
        chevLeft.lineTo(cx - dc + n, cy + k);
        chevRight.reset();
        chevRight.moveTo(cx + dc - n, cy - k);
        chevRight.lineTo(cx + dc + n, cy);
        chevRight.lineTo(cx + dc - n, cy + k);
        chevUp.reset();
        chevUp.moveTo(cx - k, cy - dc + n);
        chevUp.lineTo(cx, cy - dc - n);
        chevUp.lineTo(cx + k, cy - dc + n);
        chevDown.reset();
        chevDown.moveTo(cx - k, cy + dc - n);
        chevDown.lineTo(cx, cy + dc + n);
        chevDown.lineTo(cx + k, cy + dc - n);

        style.glyph.setStrokeWidth(Math.max(1f, 0.034f * r));
        style.setBorderBounds(discCy - discRadius, discCy + discRadius);
    }

    private void drawArm(Canvas canvas, RectF arm, Path chevron, boolean pressed, int alpha) {
        if (pressed) {
            style.setFill(ClueOscStyle.ACCENT, (int) (alpha * 0.35f));
            canvas.drawRoundRect(arm, armRadius, armRadius, style.fill);
        }
        style.glyph.setColor(ClueOscStyle.argb(pressed ? ClueOscStyle.ACCENT : ClueOscStyle.TEXT, alpha));
        canvas.drawPath(chevron, style.glyph);
    }

    @Override
    protected void onElementDraw(Canvas canvas) {
        int alpha = getClueAlpha();
        int configColor = getClueConfigColor();

        // disc
        style.setFill(ClueOscStyle.FILL, (int) (alpha * ClueOscStyle.FILL_ALPHA));
        canvas.drawCircle(discCx, discCy, discRadius, style.fill);
        style.setBorder(borderWidth, alpha, configColor, false);
        canvas.drawCircle(discCx, discCy, discRadius, style.stroke);

        // cross
        style.setFill(ClueOscStyle.FILL_RAISED, (int) (alpha * ClueOscStyle.FILL_ALPHA));
        canvas.drawPath(plusPath, style.fill);

        drawArm(canvas, armLeft, chevLeft, (direction & DIGITAL_PAD_DIRECTION_LEFT) > 0, alpha);
        drawArm(canvas, armUp, chevUp, (direction & DIGITAL_PAD_DIRECTION_UP) > 0, alpha);
        drawArm(canvas, armRight, chevRight, (direction & DIGITAL_PAD_DIRECTION_RIGHT) > 0, alpha);
        drawArm(canvas, armDown, chevDown, (direction & DIGITAL_PAD_DIRECTION_DOWN) > 0, alpha);

        style.setBorder(borderWidth, alpha, configColor, false);
        canvas.drawPath(plusPath, style.stroke);
    }

    private void newDirectionCallback(int direction) {
        _DBG("direction: " + direction);

        // notify listeners
        for (DigitalPadListener listener : listeners) {
            listener.onDirectionChange(direction);
        }
    }

    @Override
    public boolean onElementTouchEvent(MotionEvent event) {
        // get masked (not specific to a pointer) action
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE: {
                direction = 0;

                if (event.getX() < getPercent(getWidth(), 33)) {
                    direction |= DIGITAL_PAD_DIRECTION_LEFT;
                }
                if (event.getX() > getPercent(getWidth(), 66)) {
                    direction |= DIGITAL_PAD_DIRECTION_RIGHT;
                }
                if (event.getY() > getPercent(getHeight(), 66)) {
                    direction |= DIGITAL_PAD_DIRECTION_DOWN;
                }
                if (event.getY() < getPercent(getHeight(), 33)) {
                    direction |= DIGITAL_PAD_DIRECTION_UP;
                }
                newDirectionCallback(direction);
                invalidate();

                return true;
            }
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP: {
                direction = 0;
                newDirectionCallback(direction);
                invalidate();

                return true;
            }
            default: {
            }
        }

        return true;
    }

    public interface DigitalPadListener {
        void onDirectionChange(int direction);
    }
}
