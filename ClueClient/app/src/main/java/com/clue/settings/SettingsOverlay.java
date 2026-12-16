package com.clue.settings;

import android.app.Activity;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.clue.ui.ClueLegend;
import com.clue.ui.ClueUi;

/**
 * CLUE: a layer the Settings screen opens over itself (the controller test page, the shortcut
 * editor). It covers the screen under the legend, eats the touches meant for what is under it, and
 * keeps the D-pad's focus inside itself as a step-out does. {@link ClueSettingsPage} hands it the
 * keys, the joystick motion and Back before anything else, and gives it the legend while it is up.
 */
abstract class SettingsOverlay extends FrameLayout {
    interface Host {
        /** It closed; {@code swallowKey}'s release, still to come, must do nothing (KEYCODE_UNKNOWN: none). */
        void closed(SettingsOverlay overlay, int swallowKey);
    }

    final Activity a;
    final ClueLegend legend;
    private Host host;
    private boolean closing;

    SettingsOverlay(Activity a, ClueLegend legend) {
        super(a);
        this.a = a;
        this.legend = legend;
        setClickable(true); // touches stop here
        setClipChildren(false);
    }

    /** Shows it under the legend in {@code root}. */
    final void show(FrameLayout root, Host host) {
        this.host = host;
        root.addView(this, root.indexOfChild(legend.getView()),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setAlpha(0f);
        animate().alpha(1f).setDuration(180).setInterpolator(ClueUi.EASE).start();
        onShown();
        updateLegend();
    }

    final void close(int swallowKey) {
        if (closing) {
            return;
        }
        closing = true;
        onClosing();
        animate().cancel();
        animate().alpha(0f).setDuration(140).setInterpolator(ClueUi.EASE).withEndAction(() -> {
            if (getParent() instanceof ViewGroup) {
                ((ViewGroup) getParent()).removeView(this);
            }
        }).start();
        host.closed(this, swallowKey);
    }

    final boolean isClosing() {
        return closing;
    }

    /** Laid out and attached: take the focus. */
    void onShown() {
    }

    /** Going away: stop listening. */
    void onClosing() {
    }

    /** A key, before the focus moves with it. True when it was used. */
    abstract boolean dispatchKey(KeyEvent e);

    /** A generic motion event (the sticks, the triggers, a hat D-pad). True when it was used. */
    boolean dispatchMotion(MotionEvent e) {
        return false;
    }

    /** Whether the D-pad and A move and click through its views (false: every key stops at it). */
    abstract boolean usesFocus();

    /** B or Back that it did not take itself. */
    abstract void back();

    /** The legend for what it shows now. */
    abstract void updateLegend();

    @Override
    public View focusSearch(View focused, int direction) {
        // Focus moves only among its own views
        View next = FocusFinder.getInstance().findNextFocus(this, focused, direction);
        return next != null ? next : focused;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        super.onTouchEvent(event);
        return true;
    }
}
