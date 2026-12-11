package com.clue.launcher;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.PaintDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.clue.ui.ClueLegend;
import com.clue.ui.ClueUi;
import com.clue.ui.StepOut;
import com.limelight.R;

import java.util.ArrayList;
import java.util.List;

/**
 * CLUE: pieces shared by the game page ({@link GamePage}) and the PCs page ({@link PcsPage}): the
 * full-screen overlay they sit in (mockups' {@code .gp-page} / {@code .pcs-page}), step-out menus
 * with icons and subtitles ({@code .menu-row}), the M10 dialog, gradients with colour stops and
 * the vertical "scroll just enough" track ({@code data-vtrack}). UI only: nothing here runs while
 * a stream is up.
 */
public final class PageKit {
    private PageKit() {
    }

    // ---------- overlay page ----------

    /**
     * A page opened over an activity's root FrameLayout. It fades in rising 12dp (300 ms, Clue ease)
     * and closes fading out while it drops 12dp (200 ms), then gives focus back to where it was
     * opened from. B / Back / Esc close it, Y runs {@link #onY}, X / LB / RB stop there, and the
     * controller focus never leaves it. It draws its own legend at the bottom right.
     */
    abstract static class Overlay extends FrameLayout {
        protected final Activity activity;
        protected final FrameLayout root;
        protected final ClueLegend legend;
        protected final float dp;
        private final View returnFocus;
        private final View returnFallback;
        private boolean closing;
        private Runnable onClosed;
        private Object backCallback, backDispatcher;

        Overlay(Activity activity, FrameLayout root, View from) {
            super(activity);
            this.activity = activity;
            this.root = root;
            this.dp = activity.getResources().getDisplayMetrics().density;
            this.returnFocus = from;
            this.returnFallback = activity.getCurrentFocus();
            setClickable(true); // touches stop here
            setFocusable(false);
            setClipChildren(false);
            setTag(R.id.clue_page_overlay, Boolean.TRUE);
            legend = new ClueLegend(this);
            legend.getView().setId(R.id.clue_page_legend);
            getViewTreeObserver().addOnGlobalFocusChangeListener(focusListener);
        }

        private final ViewTreeObserver.OnGlobalFocusChangeListener focusListener = (oldFocus, newFocus) -> {
            if (newFocus != null && isInside(newFocus) && !closing) {
                onFocusMoved(newFocus);
                refreshLegend();
            } else if (newFocus != null && !closing && StepOut.isOpen(Overlay.this.root)) {
                refreshLegend(); // into a step-out menu opened from the page
            }
        };

        /** Adds the page over everything in {@code root} and starts the open motion. */
        protected void mount() {
            root.addView(this, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            legend.getView().bringToFront();
            setAlpha(0f);
            setTranslationY(12 * dp);
            animate().alpha(1f).translationY(0f).setDuration(300).setInterpolator(ClueUi.EASE).start();
            View f = defaultFocus();
            if (f != null) {
                f.requestFocus();
            }
            refreshLegend();
        }

        void setOnClosed(Runnable r) {
            onClosed = r;
        }

        boolean isClosing() {
            return closing;
        }

        /** Closes with the drop and fade; {@code then} runs once the page is gone. */
        void close(Runnable then) {
            if (closing) {
                return;
            }
            closing = true;
            onClosing();
            animate().cancel();
            animate().alpha(0f).translationY(12 * dp).setDuration(200).setInterpolator(ClueUi.EASE)
                    .withEndAction(() -> {
                        root.removeView(this);
                        View back = returnFocus != null && returnFocus.isAttachedToWindow() && returnFocus.isFocusable()
                                ? returnFocus : returnFallback;
                        if (back != null && back.isAttachedToWindow()) {
                            back.requestFocus();
                        }
                        if (then != null) {
                            then.run();
                        }
                        if (onClosed != null) {
                            onClosed.run();
                        }
                    }).start();
        }

        /** Removes the page at once, with no motion and no callbacks (the activity is going away). */
        void dismissNow() {
            closing = true;
            animate().cancel();
            root.removeView(this);
        }

        protected abstract View defaultFocus();

        /** The legend for the focused view. */
        protected abstract ClueLegend.Hint[] hintsFor(View focused);

        /** Y on any control of the page. */
        protected abstract void onY(View focused);

        /** B, Back or Esc. */
        protected void onBack() {
            close(null);
        }

        protected void onFocusMoved(View focused) {
        }

        protected void onClosing() {
        }

        void refreshLegend() {
            if (StepOut.isOpen(root)) {
                // An open step-out menu: B closes it, A picks the focused row
                legend.set(new ClueLegend.Hint("B", activity.getString(R.string.clue_gp_back), () -> {
                    for (int i = root.getChildCount() - 1; i >= 0; i--) {
                        if (root.getChildAt(i) instanceof StepOut) {
                            ((StepOut) root.getChildAt(i)).close();
                            return;
                        }
                    }
                }), new ClueLegend.Hint("A", activity.getString(R.string.clue_gp_select), () -> {
                    View cur = activity.getCurrentFocus();
                    if (cur != null) {
                        cur.performClick();
                    }
                }));
                return;
            }
            View f = findFocus();
            legend.set(hintsFor(f));
        }

        ClueLegend.Hint hintB() {
            return new ClueLegend.Hint("B", activity.getString(R.string.clue_gp_back), this::onBack);
        }

        ClueLegend.Hint hintY() {
            return new ClueLegend.Hint("Y", activity.getString(R.string.clue_gp_options), () -> onY(findFocus()));
        }

        ClueLegend.Hint hintA(String label) {
            return new ClueLegend.Hint("A", label, () -> {
                View f = findFocus();
                if (f != null) {
                    f.performClick();
                }
            });
        }

        boolean isInside(View v) {
            while (v != null) {
                if (v == this) {
                    return true;
                }
                v = v.getParent() instanceof View ? (View) v.getParent() : null;
            }
            return false;
        }

        /** True when the key was used by the page. */
        boolean handleKey(KeyEvent event) {
            if (closing) {
                return true;
            }
            int code = event.getKeyCode();
            boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
            switch (code) {
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_BUTTON_B:
                case KeyEvent.KEYCODE_ESCAPE:
                    if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                        onBack();
                    }
                    return true;
                case KeyEvent.KEYCODE_BUTTON_Y:
                    if (down && event.getRepeatCount() == 0) {
                        onY(findFocus());
                    }
                    return true;
                case KeyEvent.KEYCODE_BUTTON_X:
                case KeyEvent.KEYCODE_BUTTON_L1:
                case KeyEvent.KEYCODE_BUTTON_R1:
                    return true; // nothing here, and it must not reach the page underneath
                default:
                    break;
            }
            if (findFocus() == null && down) {
                // After a touch nothing in the page has focus: the first key pulls it in
                View f = defaultFocus();
                if (f != null) {
                    f.requestFocus();
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (handleKey(event)) {
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        // The controller focus stays inside the page while it is open
        @Override
        public View focusSearch(View focused, int direction) {
            View next = FocusFinder.getInstance().findNextFocus(this, focused, direction);
            return next != null ? next : focused;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                android.window.OnBackInvokedDispatcher d = findOnBackInvokedDispatcher();
                if (d != null) {
                    android.window.OnBackInvokedCallback cb = () -> {
                        if (!closing) {
                            onBack();
                        }
                    };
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
            getViewTreeObserver().removeOnGlobalFocusChangeListener(focusListener);
            super.onDetachedFromWindow();
        }
    }

    /** The top overlay page open over {@code root}, or null. */
    static Overlay top(ViewGroup root) {
        for (int i = root == null ? -1 : root.getChildCount() - 1; i >= 0; i--) {
            View v = root.getChildAt(i);
            if (v instanceof Overlay) {
                return (Overlay) v;
            }
        }
        return null;
    }

    /** For the activity's dispatchKeyEvent, after {@link StepOut#dispatchKey}: an open page's keys. */
    static boolean dispatchKey(ViewGroup root, KeyEvent event) {
        Overlay o = top(root);
        if (o == null || StepOut.isOpen(root)) {
            return false;
        }
        return o.handleKey(event);
    }

    // ---------- step-out menus with icons (.menu-row) ----------

    static final class Item {
        final int icon; // 0: no icon, -1: an empty icon slot (unchecked choice)
        final CharSequence label, sub;
        final boolean danger;
        final Runnable action;

        Item(int icon, CharSequence label, CharSequence sub, boolean danger, Runnable action) {
            this.icon = icon;
            this.label = label;
            this.sub = sub;
            this.danger = danger;
            this.action = action;
        }
    }

    /**
     * Opens a step-out grown from {@code anchor} (mockups' {@code Clue.stepOut}): one row per item,
     * {@code width} dp wide, {@code focusIndex} focused. When a row is chosen the panel folds back,
     * focus returns to {@code refocus} and then the item's action runs.
     */
    static StepOut menu(Activity activity, FrameLayout root, View anchor, float anchorCornerDp, List<Item> items,
                        int widthDp, int focusIndex, View refocus) {
        if (StepOut.isOpen(root) || items.isEmpty()) {
            return null;
        }
        Context c = activity;
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = ClueUi.dp(c, 8);
        panel.setPadding(pad, pad, pad, pad);
        final StepOut[] open = new StepOut[1];
        final Item[] chosen = new Item[1];
        View[] rows = new View[items.size()];
        for (int i = 0; i < items.size(); i++) {
            final Item it = items.get(i);
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(ClueUi.dp(c, 52));
            row.setPadding(ClueUi.dp(c, 16), ClueUi.dp(c, 6), ClueUi.dp(c, 16), ClueUi.dp(c, 6));
            row.setBackground(ringBackground(c, 12));
            row.setFocusable(true);
            row.setClickable(true);
            int col = it.danger ? ClueUi.DANGER : ClueUi.TEXT;
            if (it.icon != 0) {
                ImageView icon = ClueUi.icon(c, it.icon > 0 ? it.icon : R.drawable.clue_ic_check,
                        it.danger ? ClueUi.DANGER : (it.icon == R.drawable.clue_ic_check ? ClueUi.ACCENT : ClueUi.SET_ICON), 20);
                if (it.icon < 0) {
                    icon.setVisibility(View.INVISIBLE);
                }
                ((LinearLayout.LayoutParams) icon.getLayoutParams()).rightMargin = ClueUi.dp(c, 14);
                row.addView(icon);
            }
            LinearLayout texts = new LinearLayout(c);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView label = ClueUi.text(c, 17, col, 500);
            label.setText(it.label);
            texts.addView(label);
            if (it.sub != null && it.sub.length() > 0) {
                TextView sub = ClueUi.text(c, 13, ClueUi.TEXT_DIM, 400);
                sub.setText(it.sub);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = ClueUi.dp(c, 3);
                texts.addView(sub, slp);
            }
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setOnClickListener(v -> {
                chosen[0] = it;
                open[0].close();
            });
            panel.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            rows[i] = row;
        }
        View focus = rows[Math.max(0, Math.min(rows.length - 1, focusIndex))];
        open[0] = StepOut.open(root, anchor, ClueUi.ACCENT, ClueUi.dpf(c, anchorCornerDp), panel, ClueUi.dp(c, widthDp),
                rows, focus, () -> {
                    if (refocus != null && refocus.isAttachedToWindow()) {
                        refocus.requestFocus();
                    }
                    if (chosen[0] != null && chosen[0].action != null) {
                        chosen[0].action.run();
                    }
                });
        open[0].setTranslationZ(ClueUi.dpf(c, 40));
        return open[0];
    }

    // ---------- M10 dialog ----------

    /**
     * A Clue dialog (title, text, buttons right-aligned, the last one focused). {@code labels} and
     * {@code actions} pair up; a null action just closes. Up to three buttons.
     */
    static AlertDialog dialog(Activity activity, CharSequence title, CharSequence text, View extra,
                              CharSequence[] labels, Runnable[] actions) {
        AlertDialog.Builder b = new AlertDialog.Builder(activity, R.style.ClueDialog).setTitle(title);
        if (text != null) {
            b.setMessage(text);
        }
        if (extra != null) {
            b.setView(extra);
        }
        int n = labels == null ? 0 : labels.length;
        if (n == 0) {
            b.setPositiveButton(android.R.string.ok, null);
        } else if (n == 1) {
            b.setPositiveButton(labels[0], (d, w) -> run(actions, 0));
        } else if (n == 2) {
            b.setNegativeButton(labels[0], (d, w) -> run(actions, 0));
            b.setPositiveButton(labels[1], (d, w) -> run(actions, 1));
        } else {
            b.setNeutralButton(labels[0], (d, w) -> run(actions, 0));
            b.setNegativeButton(labels[1], (d, w) -> run(actions, 1));
            b.setPositiveButton(labels[2], (d, w) -> run(actions, 2));
        }
        AlertDialog d = b.create();
        d.setOnShowListener(x -> {
            Button last = d.getButton(AlertDialog.BUTTON_POSITIVE);
            if (last != null && extra == null) {
                last.requestFocus();
            }
        });
        d.show();
        return d;
    }

    private static void run(Runnable[] actions, int i) {
        if (actions != null && i < actions.length && actions[i] != null) {
            actions[i].run();
        }
    }

    // ---------- drawables and small views ----------

    /** gp-row / menu-row focus: 14% accent wash with a 2dp accent ring, fading 160 ms. */
    public static Drawable ringBackground(Context c, float radiusDp) {
        return ClueUi.states(null, ClueUi.round(ClueUi.alpha(ClueUi.ACCENT, 0.14f), ClueUi.dpf(c, radiusDp), ClueUi.ACCENT, ClueUi.dp(c, 2)),
                null, 160, 160);
    }

    /** M5 ring-host: 1.04 when focused (220 ms, Clue ease), back to 1.0 when pressed (90 ms). */
    public static StateListAnimator ringScale() {
        StateListAnimator s = new StateListAnimator();
        s.addState(new int[]{android.R.attr.state_pressed}, scaleTo(1f, 90));
        s.addState(new int[]{android.R.attr.state_focused}, scaleTo(1.04f, 220));
        s.addState(new int[]{}, scaleTo(1f, 220));
        return s;
    }

    private static AnimatorSet scaleTo(float v, long ms) {
        AnimatorSet set = new AnimatorSet();
        set.playTogether(ObjectAnimator.ofFloat(null, View.SCALE_X, v), ObjectAnimator.ofFloat(null, View.SCALE_Y, v));
        set.setDuration(ms);
        set.setInterpolator(ClueUi.EASE);
        return set;
    }

    /**
     * A CSS linear-gradient: {@code angleDeg} as in CSS (180 = top to bottom, 90 = left to right),
     * colours at {@code stops} (0..1).
     */
    static Drawable linear(final float angleDeg, final int[] colors, final float[] stops, float radiusPx) {
        PaintDrawable d = new PaintDrawable();
        d.setShape(new RectShape());
        if (radiusPx > 0) {
            d.setCornerRadius(radiusPx);
        }
        d.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override
            public Shader resize(int w, int h) {
                double a = Math.toRadians(angleDeg);
                float dx = (float) Math.sin(a), dy = (float) -Math.cos(a);
                float len = Math.abs(w * dx) + Math.abs(h * dy);
                float cx = w / 2f, cy = h / 2f;
                return new LinearGradient(cx - dx * len / 2, cy - dy * len / 2, cx + dx * len / 2, cy + dy * len / 2,
                        colors, stops, Shader.TileMode.CLAMP);
            }
        });
        return d;
    }

    /** Layers drawables bottom to top. */
    static Drawable layers(Drawable... ds) {
        return new LayerDrawable(ds);
    }

    static Drawable color(int c) {
        return new ColorDrawable(c);
    }

    /** .chip / .chip.muted: 26dp, 7dp corners, 13sp; an optional 14dp icon. */
    static LinearLayout chip(Context c, int icon, CharSequence text, boolean muted) {
        LinearLayout chip = new LinearLayout(c);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(ClueUi.dp(c, 10), 0, ClueUi.dp(c, 10), 0);
        int col = muted ? ClueUi.TEXT_DIM : ClueUi.TEXT;
        if (icon != 0) {
            ImageView i = ClueUi.icon(c, icon, col, 14);
            ((LinearLayout.LayoutParams) i.getLayoutParams()).rightMargin = ClueUi.dp(c, 6);
            chip.addView(i);
        }
        TextView t = ClueUi.text(c, 13, col, 500);
        t.setText(text);
        chip.addView(t);
        styleChip(c, chip, muted);
        return chip;
    }

    static void styleChip(Context c, View chip, boolean muted) {
        float r = ClueUi.dpf(c, 7);
        chip.setBackground(muted ? ClueUi.round(ClueUi.SURFACE_RAISED, r, ClueUi.LINE2, ClueUi.dp(c, 1))
                : ClueUi.round(ClueUi.alpha(ClueUi.ACCENT, 0.16f), r, 0, 0));
    }

    /** A view's rectangle in {@code root}'s coordinates, following its scale (a focused tile is scaled up). */
    static float[] rectIn(View root, View v) {
        int[] a = new int[2], b = new int[2];
        v.getLocationInWindow(a);
        root.getLocationInWindow(b);
        float l = a[0] - b[0], t = a[1] - b[1];
        return new float[]{l, t, l + v.getWidth() * v.getScaleX(), t + v.getHeight() * v.getScaleY()};
    }

    // ---------- the vertical track: scroll just enough to show the focused section ----------

    /**
     * {@code view} scrolls {@code track} (320 ms, Clue ease) so the focused section fits between
     * {@code topDp} and {@code bottomDp} from the edges (mockups' reveal()). A section is the
     * nearest ancestor tagged {@link #SECTION}, or the focused view itself. It scrolls rather than
     * translates, so the focus search sees where things really are.
     */
    static final class VTrack {
        static final Object SECTION = new Object();
        private final View view, track;
        private final float topInset, bottomInset;
        private float y;
        private ObjectAnimator anim;

        VTrack(View view, View track, float topPx, float bottomPx) {
            this.view = view;
            this.track = track;
            this.topInset = topPx;
            this.bottomInset = bottomPx;
        }

        void reveal(View focused, boolean animate) {
            View sec = focused;
            for (View v = focused; v != null && v != track; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
                if (v.getTag(R.id.clue_page_section) == SECTION) {
                    sec = v;
                    break;
                }
            }
            float top = 0;
            View n = sec;
            while (n != null && n != track) {
                top += n.getTop();
                n = n.getParent() instanceof View ? (View) n.getParent() : null;
            }
            if (n != track) {
                return; // not in the track
            }
            float bottom = top + sec.getHeight(), vh = view.getHeight();
            float ny = y;
            if (top - topInset < y) {
                ny = top - topInset;
            } else if (bottom + bottomInset > y + vh) {
                ny = bottom + bottomInset - vh;
            }
            float max = Math.max(0, track.getHeight() - vh);
            ny = Math.max(0, Math.min(max, ny));
            if (ny != y) {
                y = ny;
                if (anim != null) {
                    anim.cancel();
                }
                if (animate) {
                    anim = ObjectAnimator.ofInt(view, "scrollY", view.getScrollY(), Math.round(y));
                    anim.setDuration(320);
                    anim.setInterpolator(ClueUi.EASE);
                    anim.start();
                } else {
                    view.setScrollY(Math.round(y));
                }
            }
        }
    }

    /** A FrameLayout whose children may be taller than it (it scrolls them with scrollY). */
    static final class Viewport extends FrameLayout {
        Viewport(Context c) {
            super(c);
        }

        @Override
        protected void measureChildWithMargins(View child, int parentWidthSpec, int widthUsed, int parentHeightSpec, int heightUsed) {
            MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            int w = getChildMeasureSpec(parentWidthSpec, getPaddingLeft() + getPaddingRight() + lp.leftMargin + lp.rightMargin + widthUsed, lp.width);
            child.measure(w, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
    }

    static List<Item> list() {
        return new ArrayList<>();
    }
}
