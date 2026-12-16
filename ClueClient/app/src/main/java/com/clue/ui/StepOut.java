package com.clue.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import com.limelight.R;

/**
 * CLUE: DroidDeck's "step out" popover, written for views. The button that opens it grows into
 * the panel: the shape stays joined to the button (a concave fillet where the button meets the
 * panel's top edge), stretches down and sideways on a soft spring while the screen dims, starts
 * tinted with the accent and settles to the surface colour, and then the panel's items fade up
 * one after another. Closing runs it backwards and shrinks back into the button. When there is
 * no room under the button (a tall launcher tile, a long menu), the panel steps out beside it
 * instead and grows sideways ({@link StepOutPlacement}).
 *
 * Timings and sizes are DroidDeck's (6dp pull, 16dp panel corner, 10dp fillet, spring damping 0.8
 * at stiffness 380, dim 260 ms, tint 200 ms, items 220 ms from 260 ms + 55 ms each); the drawing
 * is ours.
 *
 * UI only: nothing here runs while a stream frame is being produced, and the panel only exists
 * while it is open.
 */
public final class StepOut extends FrameLayout {
    private static final float PULL_DP = 6, BOX_CORNER_DP = 16, FILLET_DP = 10, RIM_DP = 1.4f, RISE_DP = 6;
    // CLUE: how far from the screen's edge a panel placed beside its button stays
    private static final float MARGIN_DP = 16;
    private static final int SCRIM = 0x59000000;

    private final View anchor;
    private final View panel;
    private final View[] items;
    private final int accent;
    private final int surface;
    private final float dp;
    private final float pillCorner;
    private final Runnable onClosed;

    private final RectF pill = new RectF();
    private final Path shape = new Path();
    private final Path piece = new Path();
    private final Path hole = new Path();
    private final Path anchorClip = new Path();
    private final android.graphics.Matrix mirrorMatrix = new android.graphics.Matrix();
    private final RectF tmp = new RectF();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Interpolator ease;
    private final int[] at = new int[2];
    private final int[] hostAt = new int[2];

    private boolean extendLeft;
    // The panel's top edge: under the button, or beside it when there is no room under it
    private float panelTop;
    private boolean beside;
    private float boxEdgeTarget, boxBottomTarget;
    // Animated: where the panel's far edge and bottom are, how dim the screen is, how settled the tint is
    private float edge, bottom, dim, tint;
    private ValueAnimator anim;
    private boolean closing;
    private boolean preferLeft = true;
    // When the step-out opened: a touch gesture that began before it (the tap that opened it) is
    // not a "tap outside"
    private final long openedAt = android.os.SystemClock.uptimeMillis();
    private boolean ignoreGesture;

    /**
     * Opens a step-out over {@code host} (a FrameLayout that covers the screen or the dialog),
     * grown from {@code anchor}. {@code panel} is the content (its width is taken from its layout
     * params); {@code items} fade up in order once the shape has grown. {@code focus} gets the
     * controller focus.
     */
    public static StepOut open(FrameLayout host, View anchor, int accent, float pillCornerPx,
                               View panel, int panelWidthPx, View[] items, View focus, Runnable onClosed) {
        return open(host, anchor, accent, pillCornerPx, panel, panelWidthPx, items, focus, onClosed, true);
    }

    /** Same, choosing which side of the anchor the panel prefers to grow toward. */
    public static StepOut open(FrameLayout host, View anchor, int accent, float pillCornerPx,
                               View panel, int panelWidthPx, View[] items, View focus, Runnable onClosed,
                               boolean preferLeft) {
        StepOut s = new StepOut(host.getContext(), anchor, accent, pillCornerPx, panel, items, onClosed);
        s.preferLeft = preferLeft;
        s.addView(panel, new LayoutParams(panelWidthPx, LayoutParams.WRAP_CONTENT));
        host.addView(s, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        s.post(() -> s.start(focus));
        return s;
    }

    private StepOut(Context ctx, View anchor, int accent, float pillCornerPx, View panel, View[] items, Runnable onClosed) {
        super(ctx);
        this.anchor = anchor;
        this.panel = panel;
        this.items = items;
        this.accent = accent;
        this.onClosed = onClosed;
        this.pillCorner = pillCornerPx;
        dp = ctx.getResources().getDisplayMetrics().density;
        surface = ctx.getColor(R.color.clue_surface);
        ease = new PathInterpolator(0.2f, 0.8f, 0.2f, 1f);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(RIM_DP * dp);
        setWillNotDraw(false);
        setClickable(true); // a tap outside the panel closes it
        setOnClickListener(v -> close());
        setFocusable(false);
        panel.setClickable(true);
        panel.setFocusable(false); // clickable made it focusable: the first pad key after a touch went to the panel, not a row
        panel.setVisibility(INVISIBLE);
        for (View item : items) {
            item.setAlpha(0f);
        }
    }

    private void start(View focus) {
        // The button's rectangle in our coordinates
        anchor.getLocationInWindow(at);
        getLocationInWindow(hostAt);
        float l = at[0] - hostAt[0], t = at[1] - hostAt[1];
        // getLocationInWindow follows the anchor's scale (a focused tile is scaled up), so scale the size too
        pill.set(l, t, l + anchor.getWidth() * anchor.getScaleX(), t + anchor.getHeight() * anchor.getScaleY());

        // The panel hangs under the button, flush with its right edge if it fits on the left; when
        // there is no room under it (a tall tile low on the screen), it steps out beside it
        LayoutParams lp = (LayoutParams) panel.getLayoutParams();
        panel.measure(MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(getHeight(), MeasureSpec.AT_MOST));
        StepOutPlacement place = StepOutPlacement.place(pill.left, pill.top, pill.right, pill.bottom,
                panel.getMeasuredWidth(), panel.getMeasuredHeight(), getWidth(), getHeight(),
                PULL_DP * dp, MARGIN_DP * dp, preferLeft);
        extendLeft = place.extendLeft;
        beside = place.side;
        float panelLeft = place.left;
        panelTop = place.top;
        lp.leftMargin = Math.round(panelLeft);
        lp.topMargin = Math.round(panelTop);
        panel.setLayoutParams(lp);
        boxEdgeTarget = extendLeft ? panelLeft : panelLeft + panel.getMeasuredWidth();
        boxBottomTarget = panelTop + panel.getMeasuredHeight();
        panel.setVisibility(VISIBLE);

        edge = extendLeft ? pill.left : pill.right;
        bottom = pill.bottom;
        final float edgeFrom = edge, bottomFrom = bottom;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(560);
        anim.setInterpolator(null);
        anim.addUpdateListener(a -> {
            float ms = a.getCurrentPlayTime();
            float grow = spring(ms / 1000f);
            edge = edgeFrom + (boxEdgeTarget - edgeFrom) * grow;
            bottom = bottomFrom + (boxBottomTarget - bottomFrom) * grow;
            dim = Math.min(1f, ms / 260f);
            tint = Math.min(1f, ms / 200f);
            for (int i = 0; i < items.length; i++) {
                float v = clamp((ms - 260 - i * 55) / 220f);
                v = ease.getInterpolation(v);
                items[i].setAlpha(v);
                items[i].setTranslationY((1f - v) * RISE_DP * dp);
            }
            invalidate();
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                for (View item : items) {
                    item.setAlpha(1f);
                    item.setTranslationY(0f);
                }
            }
        });
        // 560 ms covers the spring and the last item's fade for up to 4 items
        anim.setDuration(Math.max(560, 260 + (items.length - 1) * 55 + 220));
        anim.start();
        if (focus != null) {
            focus.requestFocus();
        }
    }

    /** Closes the panel, shrinking it back into the button. Safe to call twice. */
    public void close() {
        if (closing) {
            return;
        }
        closing = true;
        if (anim != null) {
            anim.cancel();
        }
        final float edgeFrom = edge, bottomFrom = bottom, dimFrom = dim;
        final float edgeTo = extendLeft ? pill.left : pill.right;
        final float[] itemFrom = new float[items.length];
        for (int i = 0; i < items.length; i++) {
            itemFrom[i] = items[i].getAlpha();
        }
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(380);
        anim.setInterpolator(null);
        anim.addUpdateListener(a -> {
            float ms = a.getCurrentPlayTime();
            for (int i = 0; i < items.length; i++) {
                items[i].setAlpha(itemFrom[i] * (1f - clamp(ms / 90f)));
            }
            float back = ease.getInterpolation(clamp((ms - 60) / 300f));
            dim = dimFrom * (1f - back);
            edge = edgeFrom + (edgeTo - edgeFrom) * back;
            bottom = bottomFrom + (pill.bottom - bottomFrom) * ease.getInterpolation(clamp((ms - 100) / 280f));
            tint = 1f - clamp((ms - 200) / 180f);
            invalidate();
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                ViewGroup parent = (ViewGroup) getParent();
                if (findFocus() != null) {
                    focusAnchor();
                }
                if (parent != null) {
                    parent.removeView(StepOut.this);
                }
                if (onClosed != null) {
                    onClosed.run();
                }
            }
        });
        anim.start();
    }

    // Removing the panel while it holds the focus would hand it to the window's first focusable
    // view (Settings' first section, which then shows): the button it grew from, or the first of
    // its parents that takes focus, gets it first. onClosed may still move it elsewhere.
    private void focusAnchor() {
        View v = anchor;
        while (v != null && v.isAttachedToWindow()) {
            if (v.isFocusable() && v.getVisibility() == VISIBLE && v.requestFocus()) {
                return;
            }
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
    }

    /**
     * For the activity's dispatchKeyEvent, before anything else: while a step-out is open over
     * {@code host}, Back/B/Esc close it and the first key pulls the focus into it, even when the
     * focus is outside (after a touch, nothing in the panel has it). True when the key was used.
     */
    public static boolean dispatchKey(ViewGroup host, KeyEvent event) {
        StepOut open = null;
        for (int i = 0; host != null && i < host.getChildCount(); i++) {
            if (host.getChildAt(i) instanceof StepOut) {
                open = (StepOut) host.getChildAt(i);
            }
        }
        if (open == null) {
            return false;
        }
        if (open.findFocus() != null) {
            return false; // the normal dispatch reaches it (and its own Back handling)
        }
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                open.close();
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            open.requestFocus(View.FOCUS_DOWN);
        }
        return true;
    }

    /** True while a step-out is shown over {@code host}. */
    public static boolean isOpen(ViewGroup host) {
        for (int i = 0; host != null && i < host.getChildCount(); i++) {
            if (host.getChildAt(i) instanceof StepOut) {
                return true;
            }
        }
        return false;
    }

    // Spring with damping ratio 0.8 and stiffness 380 (unit mass), as a 0..1 progress (overshoots a little)
    private static float spring(float t) {
        final double zeta = 0.8, omega = Math.sqrt(380.0);
        double wd = omega * Math.sqrt(1 - zeta * zeta);
        double e = Math.exp(-zeta * omega * t);
        return (float) (1 - e * (Math.cos(wd * t) + zeta * omega / wd * Math.sin(wd * t)));
    }

    private static float clamp(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static int lerpColor(int a, int b, float t) {
        return Color.argb(
                Math.round(Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t),
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    // The button and the panel as one outline. Built for a panel that extends left of the button,
    // then mirrored around the button's centre when it extends right.
    private void buildShape() {
        float mirror = pill.left + pill.right;
        float far = extendLeft ? edge : mirror - edge; // the panel's left edge, in "extends left" terms
        float top = panelTop;
        float b = Math.max(bottom, pill.bottom);
        float r = pill.right;
        float pc = Math.min(pillCorner, Math.min(pill.height(), pill.width()) / 2f);

        // Beside the button, the panel only tucks under its side, so it never caps the button
        if (beside) {
            r = Math.min(r, pill.left + pc + BOX_CORNER_DP * dp);
        }

        shape.reset();
        shape.addRoundRect(pill, pc, pc, Path.Direction.CW);
        if (!beside && b > pill.centerY()) {
            // The button's column runs down to the panel's bottom
            float boxR = Math.min(BOX_CORNER_DP * dp, Math.max(0f, (b - pill.top) / 2f));
            piece.reset();
            tmp.set(pill.left, pill.centerY(), r, b);
            piece.addRoundRect(tmp, new float[]{0, 0, 0, 0, boxR, boxR, boxR, boxR}, Path.Direction.CW);
            shape.op(piece, Path.Op.UNION);
        }
        float left = Math.min(far, pill.left);
        if (b > top && pill.left - left > 0.5f) {
            // The panel itself, left of the column
            float h = b - top;
            float boxR = Math.min(BOX_CORNER_DP * dp, Math.min(h / 2f, (r - left) / 2f));
            piece.reset();
            tmp.set(left, top, r, b);
            piece.addRoundRect(tmp, boxR, boxR, Path.Direction.CW);
            shape.op(piece, Path.Op.UNION);
            // Concave fillet where the button's side meets the panel's top edge
            float f = Math.min(FILLET_DP * dp, Math.min((pill.left - left) / 2f, Math.max(0f, top - pill.top - pc)));
            if (f > 0.5f) {
                piece.reset();
                tmp.set(pill.left - f, top - f, pill.left, top);
                piece.addRect(tmp, Path.Direction.CW);
                hole.reset();
                hole.addCircle(pill.left - f, top - f, f, Path.Direction.CW);
                piece.op(hole, Path.Op.DIFFERENCE);
                shape.op(piece, Path.Op.UNION);
            }
        }
        if (!extendLeft) {
            android.graphics.Matrix m = mirrorMatrix;
            m.setScale(-1f, 1f, mirror / 2f, 0f);
            shape.transform(m);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(Color.argb(Math.round(Color.alpha(SCRIM) * dim), 0, 0, 0));
        if (pill.isEmpty()) {
            return;
        }
        buildShape();
        int hot = lerpColor(surface, accent, 0.22f);
        fill.setColor(lerpColor(hot, surface, tint));
        canvas.drawPath(shape, fill);
        rim.setColor(accent);
        rim.setAlpha(Math.round(255 * (0.9f + (0.55f - 0.9f) * tint)));
        canvas.drawPath(shape, rim);
        // The button is drawn again on top, so it reads as the root of the panel
        canvas.save();
        // View.draw skips the view's outline clip, so a tile's square cover would cover the rim's
        // rounded corners: clip it to the pill, inside the rim
        float half = rim.getStrokeWidth() / 2f;
        float pc = Math.min(pillCorner, Math.min(pill.height(), pill.width()) / 2f);
        tmp.set(pill.left + half, pill.top + half, pill.right - half, pill.bottom - half);
        anchorClip.reset();
        anchorClip.addRoundRect(tmp, Math.max(0f, pc - half), Math.max(0f, pc - half), Path.Direction.CW);
        canvas.clipPath(anchorClip);
        canvas.translate(pill.left, pill.top);
        canvas.scale(anchor.getScaleX(), anchor.getScaleY());
        anchor.draw(canvas);
        canvas.restore();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        // The panel's content only shows inside the grown shape
        canvas.save();
        canvas.clipPath(shape);
        super.dispatchDraw(canvas);
        canvas.restore();
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent event) {
        if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
            ignoreGesture = event.getDownTime() < openedAt;
        }
        if (ignoreGesture) {
            return true;
        }
        return super.onTouchEvent(event);
    }

    // Activities with predictive back (enableOnBackInvokedCallback) never see the Back key in
    // dispatchKeyEvent, so while a step-out is shown it takes Back through the dispatcher
    private Object backCallback, backDispatcher;

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            android.window.OnBackInvokedDispatcher d = findOnBackInvokedDispatcher();
            if (d != null) {
                android.window.OnBackInvokedCallback cb = this::close;
                d.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb);
                backCallback = cb;
                backDispatcher = d;
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            ((android.window.OnBackInvokedDispatcher) backDispatcher)
                    .unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) backCallback);
            backCallback = null;
            backDispatcher = null;
        }
        super.onDetachedFromWindow();
    }

    // The controller focus stays inside the panel while it is open
    @Override
    public View focusSearch(View focused, int direction) {
        View next = FocusFinder.getInstance().findNextFocus(this, focused, direction);
        return next != null ? next : focused;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                close();
            }
            return true;
        }
        if (isUnusedPadKey(code)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /**
     * The pad keys a step-out or a Clue dialog gives no meaning (its legend shows only A and B). Taken
     * so they do nothing: unhandled, Android's stock fallbacks turn X into A (picking the focused row,
     * or "Quit game") and Y into Back, and LB/RB reached the screen behind.
     */
    public static boolean isUnusedPadKey(int code) {
        return code == KeyEvent.KEYCODE_BUTTON_X || code == KeyEvent.KEYCODE_BUTTON_Y
                || code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1
                || code == KeyEvent.KEYCODE_BUTTON_START;
    }
}
