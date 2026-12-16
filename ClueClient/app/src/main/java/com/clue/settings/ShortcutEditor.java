package com.clue.settings;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.StateListDrawable;
import android.preference.PreferenceManager;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.clue.input.Shortcut;
import com.clue.input.Shortcuts;
import com.clue.ui.ClueLegend;
import com.clue.ui.ClueUi;
import com.limelight.R;

/**
 * CLUE: the editor a shortcut row opens (Settings > Controller > Shortcuts). A card over a scrim:
 * Record, the buttons as chips (A toggles one), the gesture (together, hold, tap then hold), how
 * long the hold lasts, and Remove / Cancel / Save. A shortcut another action already uses with the
 * same buttons and gesture is refused with a message.
 *
 * Record reads the pad the way the test page does ({@link PadInput}): it keeps the largest set of
 * buttons held at once and ends when they are all let go, the chips following live. Meanwhile the
 * pad's keys and sticks only record; a tap on Record or the legend's Stop, or Back, stops it.
 */
final class ShortcutEditor extends SettingsOverlay {
    private static final int[] GESTURES = {Shortcut.TOGETHER, Shortcut.HOLD, Shortcut.TAP_HOLD};
    private static final int[] GESTURE_TITLES = {R.string.clue_shortcut_g_together, R.string.clue_shortcut_g_hold,
            R.string.clue_shortcut_g_tap_hold};
    private static final int[] GESTURE_SUBS = {R.string.clue_shortcut_g_together_sub, R.string.clue_shortcut_g_hold_sub,
            R.string.clue_shortcut_g_tap_hold_sub};
    private static final int CHIPS_PER_ROW = 7;

    /** The action names, by action (com.clue.input.Shortcuts). */
    static final int[] ACTION_TITLES = {R.string.clue_shortcut_menu, R.string.clue_shortcut_mouse, R.string.clue_shortcut_quit};

    private final int action;
    private final SharedPreferences prefs;
    private final Runnable onSaved;
    private final PadInput pad = new PadInput();

    private int buttons;
    private int gesture;
    private int holdMs;
    private boolean recording;
    private int largest;     // the largest set held at once while recording
    private boolean recordSeen;

    private final TextView record;
    private final TextView recordNote;
    private final View[] chips = new View[Shortcut.ORDER.length];
    private final View[] gestureViews = new View[GESTURES.length];
    private final LinearLayout secondsRow;
    private final SettingsSlider seconds;
    private final TextView secondsValue;
    private final TextView error;

    ShortcutEditor(Activity a, ClueLegend legend, int action, Runnable onSaved) {
        super(a, legend);
        this.action = action;
        this.onSaved = onSaved;
        prefs = PreferenceManager.getDefaultSharedPreferences(a);
        Shortcut now = Shortcuts.load(prefs, action);
        Shortcut start = now != null ? now : new Shortcut(0, Shortcut.HOLD, 1000);
        buttons = start.buttons;
        gesture = start.gesture;
        holdMs = start.gesture == Shortcut.TOGETHER ? 1000 : start.holdMs;

        setBackgroundColor(0xB3000000);
        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(22), dp(24), dp(20));
        card.setBackground(ClueUi.round(ClueUi.SURFACE, ClueUi.dpf(a, 18), ClueUi.STROKE, Math.max(1, dp(1))));
        card.setClickable(true);
        scroll.addView(card, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(600), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        slp.topMargin = slp.bottomMargin = dp(24);
        addView(scroll, slp);

        TextView title = ClueUi.text(a, 22, ClueUi.TEXT, 700);
        title.setText(ACTION_TITLES[action]);
        card.addView(title);
        TextView exact = wrap(13, ClueUi.TEXT_DIM, 400);
        exact.setText(R.string.clue_shortcut_exact);
        card.addView(exact, lp(0, 6));

        // Record, and what it is doing
        LinearLayout recordRow = new LinearLayout(a);
        recordRow.setOrientation(LinearLayout.HORIZONTAL);
        recordRow.setGravity(Gravity.CENTER_VERTICAL);
        record = button(R.string.clue_shortcut_record, false);
        record.setOnClickListener(v -> {
            if (recording) {
                stopRecording(false);
            } else {
                startRecording();
            }
        });
        recordRow.addView(record, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        recordNote = wrap(13, ClueUi.TEXT_DIM, 400);
        recordNote.setText(R.string.clue_shortcut_record_hint);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(14);
        recordRow.addView(recordNote, nlp);
        card.addView(recordRow, lp(0, 16));

        // The buttons
        card.addView(ClueUi.sectionLabel(a, a.getString(R.string.clue_shortcut_buttons)), lp(0, 18));
        LinearLayout chipRow = null;
        for (int i = 0; i < Shortcut.ORDER.length; i++) {
            if (i % CHIPS_PER_ROW == 0) {
                chipRow = new LinearLayout(a);
                chipRow.setOrientation(LinearLayout.HORIZONTAL);
                card.addView(chipRow, lp(0, 8));
            }
            final int bit = Shortcut.ORDER[i];
            TextView chip = ClueUi.text(a, 14, ClueUi.TEXT, 500);
            chip.setText(Shortcut.name(bit));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(4), 0, dp(4), 0);
            chip.setBackground(choiceBackground(18));
            chip.setTextColor(choiceText());
            chip.setFocusable(true);
            chip.setClickable(true);
            ClueUi.pressSubtle(chip);
            chip.setOnClickListener(v -> toggle(bit));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            clp.rightMargin = i % CHIPS_PER_ROW == CHIPS_PER_ROW - 1 ? 0 : dp(8);
            chipRow.addView(chip, clp);
            chips[i] = chip;
        }

        // The gesture
        card.addView(ClueUi.sectionLabel(a, a.getString(R.string.clue_shortcut_gesture)), lp(0, 18));
        LinearLayout gestureRow = new LinearLayout(a);
        gestureRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < GESTURES.length; i++) {
            final int g = GESTURES[i];
            LinearLayout pill = new LinearLayout(a);
            pill.setOrientation(LinearLayout.VERTICAL);
            pill.setPadding(dp(12), dp(10), dp(12), dp(10));
            pill.setBackground(choiceBackground(12));
            pill.setFocusable(true);
            pill.setClickable(true);
            ClueUi.pressSubtle(pill);
            TextView t = ClueUi.text(a, 14, ClueUi.TEXT, 500);
            t.setText(GESTURE_TITLES[i]);
            t.setTextColor(choiceText());
            t.setDuplicateParentStateEnabled(true);
            pill.addView(t);
            TextView s = wrap(12, ClueUi.TEXT_DIM, 400);
            s.setText(GESTURE_SUBS[i]);
            s.setTextColor(choiceSub());
            s.setDuplicateParentStateEnabled(true);
            pill.addView(s, lp(0, 3));
            pill.setOnClickListener(v -> choose(g));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            plp.rightMargin = i == GESTURES.length - 1 ? 0 : dp(8);
            gestureRow.addView(pill, plp);
            gestureViews[i] = pill;
        }
        card.addView(gestureRow, full(8, 0));

        // How long: a slider row that left and right move while it holds focus
        secondsRow = new LinearLayout(a);
        secondsRow.setOrientation(LinearLayout.HORIZONTAL);
        secondsRow.setGravity(Gravity.CENTER_VERTICAL);
        secondsRow.setMinimumHeight(dp(52));
        secondsRow.setPadding(dp(12), dp(6), dp(12), dp(6));
        secondsRow.setBackground(ClueUi.states(null, ClueUi.round(ClueUi.alpha(ClueUi.ACCENT, 0.08f), ClueUi.dpf(a, 10), ClueUi.ACCENT, dp(2)),
                null, 160, 160));
        secondsRow.setFocusable(true);
        TextView sl = ClueUi.text(a, 15, ClueUi.TEXT, 500);
        sl.setText(R.string.clue_shortcut_seconds);
        secondsRow.addView(sl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        seconds = new SettingsSlider(a);
        seconds.setOnDrag(f -> setHold(Shortcut.MIN_HOLD_MS + Math.round(f * (Shortcut.MAX_HOLD_MS - Shortcut.MIN_HOLD_MS))));
        secondsRow.addView(seconds);
        secondsValue = ClueUi.text(a, 14, ClueUi.TEXT, 500);
        secondsValue.setGravity(Gravity.END);
        secondsValue.setMinWidth(dp(56));
        secondsRow.addView(secondsValue);
        secondsRow.setOnFocusChangeListener((v, has) -> {
            seconds.setActive(has);
            updateLegend();
        });
        card.addView(secondsRow, full(10, -12));

        error = wrap(13, ClueUi.DANGER, 500);
        card.addView(error, lp(0, 10));

        // Remove, Cancel, Save
        LinearLayout actions = new LinearLayout(a);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        TextView remove = button(R.string.clue_shortcut_remove, false);
        remove.setTextColor(ClueUi.DANGER);
        remove.setOnClickListener(v -> save(null));
        remove.setVisibility(now != null ? View.VISIBLE : View.GONE);
        actions.addView(remove, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        actions.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView cancel = button(android.R.string.cancel, false);
        cancel.setOnClickListener(v -> close(KeyEvent.KEYCODE_UNKNOWN));
        actions.addView(cancel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        TextView saveButton = button(R.string.clue_shortcut_save, true);
        saveButton.setOnClickListener(v -> save(new Shortcut(buttons, gesture, holdMs)));
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        svlp.leftMargin = dp(10);
        actions.addView(saveButton, svlp);
        card.addView(actions, full(14, 0));

        // Focus changes inside move the legend (the page's listener asks this overlay)
        showState();
    }

    /** A row's summary: "Start · tap, then hold 0.75 s", or "Not set". */
    static String summary(Context c, Shortcut s) {
        if (s == null) {
            return c.getString(R.string.clue_shortcut_none);
        }
        String names = Shortcut.names(s.buttons);
        switch (s.gesture) {
            case Shortcut.TOGETHER:
                return c.getString(R.string.clue_shortcut_together, names);
            case Shortcut.HOLD:
                return c.getString(R.string.clue_shortcut_hold, names, Shortcut.seconds(s.holdMs));
            default:
                return c.getString(R.string.clue_shortcut_tap_hold, names, Shortcut.seconds(s.holdMs));
        }
    }

    // ---------- state ----------

    private void showState() {
        int shown = recording ? (pad.mask() != 0 ? pad.mask() : largest) : buttons;
        for (int i = 0; i < chips.length; i++) {
            chips[i].setSelected((shown & Shortcut.ORDER[i]) != 0);
        }
        for (int i = 0; i < GESTURES.length; i++) {
            gestureViews[i].setSelected(GESTURES[i] == gesture);
        }
        boolean hold = gesture != Shortcut.TOGETHER;
        if (!hold && secondsRow.hasFocus()) {
            gestureViews[0].requestFocus();
        }
        secondsRow.setVisibility(hold ? View.VISIBLE : View.GONE);
        seconds.setFraction((holdMs - Shortcut.MIN_HOLD_MS) / (float) (Shortcut.MAX_HOLD_MS - Shortcut.MIN_HOLD_MS), isAttachedToWindow());
        secondsValue.setText(a.getString(R.string.clue_shortcut_seconds_value, Shortcut.seconds(holdMs)));
        record.setText(recording ? R.string.clue_shortcut_legend_stop : R.string.clue_shortcut_record);
        record.setSelected(recording);
    }

    private void toggle(int bit) {
        if (!recording) {
            buttons ^= bit;
            error.setText(null);
            showState();
        }
    }

    private void choose(int g) {
        if (!recording) {
            gesture = g;
            error.setText(null);
            showState();
        }
    }

    private void setHold(int ms) {
        int n = Shortcut.clampHold(ms);
        if (n != holdMs) {
            holdMs = n;
            error.setText(null);
            showState();
        }
    }

    private void save(Shortcut s) {
        if (s != null) {
            if (s.buttons == 0) {
                error.setText(R.string.clue_shortcut_need_buttons);
                return;
            }
            if (s.gesture == Shortcut.TOGETHER && Integer.bitCount(s.buttons) < 2) {
                error.setText(R.string.clue_shortcut_need_two);
                return;
            }
            int other = Shortcuts.clash(Shortcuts.load(prefs), action, s);
            if (other >= 0) {
                error.setText(a.getString(R.string.clue_shortcut_clash, a.getString(ACTION_TITLES[other])));
                return;
            }
            if (!s.isValid()) {
                return; // the slider keeps the hold on a step and in range
            }
        }
        Shortcuts.save(prefs, action, s);
        close(KeyEvent.KEYCODE_UNKNOWN);
        onSaved.run();
    }

    // ---------- recording ----------

    private void startRecording() {
        if (!PadInput.anyPad()) {
            recordNote.setText(R.string.clue_shortcut_no_pad);
            recordNote.setTextColor(ClueUi.DANGER);
            return;
        }
        recording = true;
        pad.clear();
        largest = 0;
        recordSeen = false;
        error.setText(null);
        recordNote.setText(R.string.clue_shortcut_recording);
        recordNote.setTextColor(ClueUi.ACCENT);
        showState();
        updateLegend();
    }

    private void stopRecording(boolean took) {
        recording = false;
        if (took) {
            buttons = largest;
            // One button can't be pressed "together": a hold is what it most likely meant
            if (gesture == Shortcut.TOGETHER && Integer.bitCount(buttons) < 2) {
                gesture = Shortcut.HOLD;
            }
            recordNote.setText(R.string.clue_shortcut_recorded);
            recordNote.setTextColor(ClueUi.TEXT_DIM);
        } else {
            recordNote.setText(R.string.clue_shortcut_record_hint);
            recordNote.setTextColor(ClueUi.TEXT_DIM);
        }
        showState();
        updateLegend();
    }

    // The pad moved while recording: the largest set held at once, done when all are let go
    private void recorded() {
        int m = pad.mask();
        if (m != 0) {
            recordSeen = true;
            if (Integer.bitCount(m) > Integer.bitCount(largest)) {
                largest = m;
            }
        }
        if (m == 0 && recordSeen) {
            stopRecording(true);
            return;
        }
        showState();
    }

    // ---------- the overlay ----------

    @Override
    void onShown() {
        record.requestFocus();
    }

    @Override
    boolean usesFocus() {
        return true;
    }

    @Override
    boolean dispatchKey(KeyEvent e) {
        if (recording) {
            if (pad.onKey(e)) {
                recorded();
                return true;
            }
            int code = e.getKeyCode();
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    stopRecording(false);
                }
            }
            return true; // nothing navigates while recording
        }
        int code = e.getKeyCode();
        if (secondsRow.hasFocus() && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                setHold(holdMs + (code == KeyEvent.KEYCODE_DPAD_LEFT ? -Shortcut.HOLD_STEP_MS : Shortcut.HOLD_STEP_MS));
            }
            return true;
        }
        return false;
    }

    @Override
    boolean dispatchMotion(MotionEvent e) {
        if (recording && pad.onMotion(e)) {
            recorded();
            return true;
        }
        return false;
    }

    @Override
    void back() {
        if (recording) {
            stopRecording(false);
        } else {
            close(KeyEvent.KEYCODE_UNKNOWN);
        }
    }

    @Override
    void updateLegend() {
        if (recording) {
            legend.set(new ClueLegend.Hint("■", a.getString(R.string.clue_shortcut_legend_stop), () -> stopRecording(false)));
            return;
        }
        ClueLegend.Hint back = new ClueLegend.Hint("B", a.getString(R.string.clue_settings_legend_back), this::back);
        View f = a.getCurrentFocus();
        if (f == secondsRow) {
            legend.set(new ClueLegend.Hint("↔", a.getString(R.string.clue_settings_legend_adjust), null), back);
            return;
        }
        boolean chip = false;
        for (View c : chips) {
            chip |= c == f;
        }
        legend.set(back, new ClueLegend.Hint("A", a.getString(chip ? R.string.clue_shortcut_legend_toggle
                : R.string.clue_settings_legend_select), () -> {
            View v = a.getCurrentFocus();
            if (v != null) {
                v.performClick();
            }
        }));
    }

    // ---------- small builders ----------

    // A chip or a gesture: in the shortcut (selected) it is accent; focus adds the ring
    private StateListDrawable choiceBackground(float radiusDp) {
        float r = ClueUi.dpf(a, radiusDp);
        int line = Math.max(1, dp(1)), ring = dp(2);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_selected, android.R.attr.state_focused},
                ClueUi.round(ClueUi.ACCENT, r, ClueUi.TEXT, ring));
        s.addState(new int[]{android.R.attr.state_selected}, ClueUi.round(ClueUi.ACCENT, r, ClueUi.ACCENT, line));
        s.addState(new int[]{android.R.attr.state_focused}, ClueUi.round(ClueUi.SURFACE_RAISED, r, ClueUi.ACCENT, ring));
        s.addState(new int[]{}, ClueUi.round(ClueUi.RAIL_BG, r, ClueUi.LINE2, line));
        s.setEnterFadeDuration(120);
        s.setExitFadeDuration(120);
        return s;
    }

    private static ColorStateList choiceText() {
        return new ColorStateList(new int[][]{{android.R.attr.state_selected}, {}}, new int[]{ClueUi.INK, ClueUi.TEXT});
    }

    private static ColorStateList choiceSub() {
        return new ColorStateList(new int[][]{{android.R.attr.state_selected}, {}},
                new int[]{ClueUi.alpha(ClueUi.INK, 0.75f), ClueUi.TEXT_DIM});
    }

    private TextView button(int text, boolean primary) {
        TextView b = ClueUi.text(a, 15, primary ? ClueUi.INK : ClueUi.TEXT, primary ? 700 : 500);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(18), 0, dp(18), 0);
        if (primary) {
            b.setBackground(ClueUi.gradientButton(a, ClueUi.ACCENT, ClueUi.ACCENT_DARK, ClueUi.ACCENT_FOCUS_A, ClueUi.ACCENT_FOCUS_B, 12));
            ClueUi.pressPrimary(b);
        } else {
            b.setBackground(ClueUi.secondaryButton(a));
            ClueUi.press(b);
        }
        b.setFocusable(true);
        b.setClickable(true);
        return b;
    }

    private TextView wrap(float sp, int color, int weight) {
        TextView t = ClueUi.text(a, sp, color, weight);
        t.setSingleLine(false);
        t.setEllipsize(null);
        return t;
    }

    private int dp(float v) {
        return ClueUi.dp(a, v);
    }

    // Full width, {@code top} above, {@code sides} on each side (negative: past the card's padding)
    private LinearLayout.LayoutParams full(int top, int sides) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(top);
        p.leftMargin = p.rightMargin = dp(sides);
        return p;
    }

    private LinearLayout.LayoutParams lp(int left, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(left);
        p.topMargin = dp(top);
        return p;
    }
}
