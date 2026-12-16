package com.clue.ui;

import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.AbsListView;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;

import com.limelight.R;

/**
 * Keeps a focused control's ring whole. Clue's controls lift when focused (scale 1.02 to 1.04 with
 * the accent ring at their edge), so the ring reaches past their bounds; a container that clips its
 * children to their bounds, or to its padding, cut it off (the game menu's edge tiles, the footer
 * buttons, dialog pills). On every focus change this works out how far the focused view reaches
 * and opens only the containers on its way up that would cut it: a container's padding clip, or
 * the clip its parent puts on it. It stops at the first container that holds the lifted view, and
 * at a scrolling container (its viewport must clip; such a list keeps room for the lift with its
 * own padding) or one tagged {@code R.id.clue_keep_clip}. UI only.
 */
public final class FocusRoom {
    /** The lift assumed for a view with a press/focus animator and no {@code R.id.clue_focus_lift} tag. */
    private static final float DEFAULT_LIFT = 1.04f;

    private FocusRoom() {
    }

    /** Watches the focus in {@code root}'s window for the rest of its life. */
    public static void install(View root) {
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus, newFocus) -> {
            if (newFocus == null) {
                return;
            }
            if (newFocus.getWidth() == 0) {
                newFocus.post(() -> makeRoom(newFocus));
            } else {
                makeRoom(newFocus);
            }
        });
    }

    /** Marks how far {@code v} grows when focused (its scale), for a lift other than the default. */
    public static void setLift(View v, float scale) {
        v.setTag(R.id.clue_focus_lift, scale);
    }

    /** Opens the containers that would clip {@code v} lifted. */
    public static void makeRoom(View v) {
        float lift = liftOf(v);
        float gx = (lift - 1f) * v.getWidth() / 2f + 1f;
        float gy = (lift - 1f) * v.getHeight() / 2f + 1f;
        RectF r = new RectF(v.getLeft() - gx, v.getTop() - gy, v.getRight() + gx, v.getBottom() + gy);
        r.offset(v.getTranslationX(), v.getTranslationY());
        ViewParent p = v.getParent();
        for (int depth = 0; depth < 16 && p instanceof ViewGroup; depth++) {
            ViewGroup g = (ViewGroup) p;
            r.offset(-g.getScrollX(), -g.getScrollY());
            if (keepsClip(g)) {
                return;
            }
            boolean inPadding = r.left >= g.getPaddingLeft() && r.top >= g.getPaddingTop()
                    && r.right <= g.getWidth() - g.getPaddingRight() && r.bottom <= g.getHeight() - g.getPaddingBottom();
            if (!inPadding && g.getClipToPadding()) {
                g.setClipToPadding(false);
            }
            if (r.left >= 0 && r.top >= 0 && r.right <= g.getWidth() && r.bottom <= g.getHeight()) {
                return; // it holds the lifted view: nothing above cuts it
            }
            ViewParent gp = g.getParent();
            if (!(gp instanceof ViewGroup)) {
                return;
            }
            ViewGroup pg = (ViewGroup) gp;
            if (pg.getClipChildren()) {
                pg.setClipChildren(false); // it clipped g, and so the lifted view, to g's bounds
            }
            r.offset(g.getLeft() + g.getTranslationX(), g.getTop() + g.getTranslationY());
            p = gp;
        }
    }

    private static float liftOf(View v) {
        Object tag = v.getTag(R.id.clue_focus_lift);
        if (tag instanceof Float) {
            return (Float) tag;
        }
        return v.getStateListAnimator() != null ? DEFAULT_LIFT : 1f;
    }

    private static boolean keepsClip(ViewGroup g) {
        return g instanceof ScrollView || g instanceof HorizontalScrollView || g instanceof AbsListView
                || g.getClass().getName().endsWith("RecyclerView") || g.getTag(R.id.clue_keep_clip) != null;
    }
}
