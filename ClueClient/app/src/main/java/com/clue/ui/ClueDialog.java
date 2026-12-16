package com.clue.ui;

import android.animation.AnimatorInflater;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.R;

/**
 * Clue's dialogs (mockups' M10 dialog), drawn by Clue rather than the stock alert layout: a dark
 * rounded card with the title, the text, an optional view under the text and up to three pill
 * buttons, right-aligned, the last one the action and focused, so a controller user lands on it.
 * The pills are the in-stream game menu's: the action in the accent gradient (coral for a danger
 * action), the others dark, each with the accent ring when focused. Back (B on a controller)
 * cancels. Every dialog keeps the system bars hidden, so one shown over the stream leaves it
 * immersive. Upstream screens reach these through {@code com.limelight.utils.Dialog},
 * {@code SpinnerDialog} and {@code UiHelper}.
 *
 * The dialogs are still {@link AlertDialog}s: {@link AlertDialog#getButton}, {@code setTitle} and
 * {@code setMessage} work on them as on a stock one.
 */
public final class ClueDialog {
    private ClueDialog() {
    }

    /**
     * A dialog with {@code labels.length} buttons (up to three). {@code labels} and
     * {@code actions} pair up; a null action just closes. No labels gives a single OK. The last
     * button is focused unless {@code extra} has something to focus (a field in it takes the focus instead).
     */
    public static AlertDialog show(Activity activity, CharSequence title, CharSequence text, View extra,
                                   CharSequence[] labels, Runnable[] actions) {
        Card d = build(activity, title, text, extra, labels != null && labels.length == 0 ? null : labels, actions,
                Card.PRIMARY);
        // An extra view with nothing to focus (the pairing PIN) leaves the focus to the button
        d.focusAction = extra == null || !extra.hasFocusable();
        showImmersive(activity, d);
        return d;
    }

    /**
     * The confirm dialog: Cancel and the action, the action focused. A {@code danger} action
     * (quit a game, reset, remove) is drawn in the danger colour. Cancel, Back and a tap outside
     * all run {@code onCancel} (which may be null).
     */
    public static AlertDialog confirm(Activity activity, CharSequence title, CharSequence text, CharSequence action,
                                      boolean danger, Runnable onAction, Runnable onCancel) {
        Card d = build(activity, title, text, null,
                new CharSequence[]{activity.getString(R.string.clue_gp_cancel), action},
                new Runnable[]{onCancel, onAction}, danger ? Card.DANGER : Card.PRIMARY);
        d.cancelAction = onCancel;
        d.focusAction = true;
        showImmersive(activity, d);
        return d;
    }

    /**
     * A busy dialog: title, text and the connect screen's segmented bar, across the dialog,
     * running without end. {@link #setBusyProgress} turns the bar into a fill when the work knows
     * how far it got. With {@code onCancel} it has a focused Cancel button and Back cancels;
     * without it, it can't be dismissed by the user and closes when the work ends.
     */
    public static AlertDialog busy(Activity activity, CharSequence title, CharSequence text, Runnable onCancel) {
        SegmentedProgressView bar = new SegmentedProgressView(activity, null);
        bar.setIndeterminate(true);
        bar.setId(R.id.clue_busy_bar);
        FrameLayout box = new FrameLayout(activity);
        box.setPadding(0, ClueUi.dp(activity, 6), 0, ClueUi.dp(activity, onCancel != null ? 0 : 4));
        box.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(activity, 4)));
        box.setFocusable(false);

        Card d;
        if (onCancel != null) {
            // Cancel is the only button, and a way out rather than an action: a dark pill
            d = build(activity, title, text, box, new CharSequence[]{activity.getString(R.string.clue_gp_cancel)},
                    new Runnable[]{onCancel}, Card.QUIET);
            d.setCancelable(true);
            d.setCanceledOnTouchOutside(false);
            d.cancelAction = onCancel;
            d.focusAction = true;
        } else {
            d = build(activity, title, text, box, new CharSequence[0], null, Card.QUIET);
            d.setCancelable(false);
        }
        showImmersive(activity, d);
        return d;
    }

    /** How far the work of a {@link #busy} dialog got, 0..1, once it is known: its bar stops sweeping and fills. UI thread. */
    public static void setBusyProgress(android.app.Dialog busy, float fraction) {
        View bar = busy.findViewById(R.id.clue_busy_bar);
        if (bar instanceof SegmentedProgressView) {
            ((SegmentedProgressView) bar).setFraction(fraction);
        }
    }

    /** The single-line text field Clue's dialogs use (PCs page's Add PC, Library search). */
    public static EditText field(Context c, CharSequence hint, int imeAction) {
        EditText field = new EditText(c);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setImeOptions(imeAction);
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        field.setTextColor(ClueUi.TEXT);
        field.setHintTextColor(ClueUi.alpha(ClueUi.TEXT_DIM, 0.7f));
        field.setHint(hint);
        field.setTypeface(ClueUi.font(500));
        field.setPadding(ClueUi.dp(c, 18), 0, ClueUi.dp(c, 18), 0);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            field.setTextCursorDrawable(null); // the text colour
        }
        float r = ClueUi.dpf(c, 14);
        // The field shows as one even when not focused (a touch user has no focus): a line at rest, the accent ring when focused
        field.setBackground(ClueUi.states(ClueUi.round(0x0DFFFFFF, r, 0x24FFFFFF, ClueUi.dp(c, 1)),
                ClueUi.round(0x14FFFFFF, r, ClueUi.ACCENT, ClueUi.dp(c, 2)), null, 120, 120));
        return field;
    }

    /** {@code field} in a box sized for a dialog, to pass as a dialog's extra view. */
    public static LinearLayout fieldBox(Context c, EditText field) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(c, 56)));
        return box;
    }

    // ---------- shared ----------

    /**
     * Which AlertDialog button each of {@code n} labels takes, left to right: the last label is
     * always the positive button, a second-to-last the negative and a first of three the neutral.
     */
    static int[] buttonsFor(int n) {
        switch (n) {
            case 0:
                return new int[0];
            case 1:
                return new int[]{DialogInterface.BUTTON_POSITIVE};
            case 2:
                return new int[]{DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_POSITIVE};
            case 3:
                return new int[]{DialogInterface.BUTTON_NEUTRAL, DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_POSITIVE};
            default:
                throw new IllegalArgumentException("A Clue dialog has at most three buttons, not " + n);
        }
    }

    // A null labels array gives the single OK; an empty one (busy without Cancel) none
    private static Card build(Activity activity, CharSequence title, CharSequence text, View extra,
                              CharSequence[] labels, Runnable[] actions, int actionKind) {
        Card d = new Card(activity);
        d.setTitle(title);
        d.setMessage(text);
        d.setExtra(extra);
        if (labels == null) {
            labels = new CharSequence[]{activity.getString(android.R.string.ok)};
            actions = null;
        }
        int[] buttons = buttonsFor(labels.length);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            final Runnable[] acts = actions;
            boolean last = buttons[i] == DialogInterface.BUTTON_POSITIVE;
            d.addButton(buttons[i], labels[i], last ? actionKind : Card.QUIET, () -> run(acts, index));
        }
        return d;
    }

    // Shows the dialog with the system bars hidden in its window too: a dialog window that asks
    // for nothing brings the navigation bar back over an immersive screen (the stream, the launcher)
    // Not shown over a screen that is going away (a result that arrives late): showing then threw
    // BadTokenException, or leaked the window
    @SuppressWarnings("deprecation")
    static void showImmersive(Activity activity, android.app.Dialog d) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        // X, Y, LB, RB and Start mean nothing here (the buttons take A, Back takes B); unhandled,
        // Android turned X into A on the focused button, "Quit game" included
        d.setOnKeyListener((dialog, code, event) -> StepOut.isUnusedPadKey(code));
        Window w = d.getWindow();
        if (w != null) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
        d.show();
        track(activity, d);
    }

    // The dialogs on screen and their screens, so one still open when its screen is destroyed is
    // closed with it instead of leaking its window. UI thread only.
    private static final java.util.ArrayList<android.app.Dialog> open = new java.util.ArrayList<>();
    private static final java.util.ArrayList<Activity> owners = new java.util.ArrayList<>();
    private static boolean watching;

    private static void track(Activity activity, android.app.Dialog d) {
        for (int i = open.size() - 1; i >= 0; i--) {
            if (!open.get(i).isShowing()) {
                open.remove(i);
                owners.remove(i);
            }
        }
        open.add(d);
        owners.add(activity);
        if (watching) {
            return;
        }
        watching = true;
        activity.getApplication().registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityDestroyed(Activity a) {
                for (int i = open.size() - 1; i >= 0; i--) {
                    if (owners.get(i) == a) {
                        android.app.Dialog gone = open.remove(i);
                        owners.remove(i);
                        if (gone.isShowing()) {
                            gone.dismiss();
                        }
                    }
                }
            }

            @Override
            public void onActivityCreated(Activity a, android.os.Bundle state) {
            }

            @Override
            public void onActivityStarted(Activity a) {
            }

            @Override
            public void onActivityResumed(Activity a) {
            }

            @Override
            public void onActivityPaused(Activity a) {
            }

            @Override
            public void onActivityStopped(Activity a) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity a, android.os.Bundle state) {
            }
        });
    }

    private static void run(Runnable r) {
        if (r != null) {
            r.run();
        }
    }

    private static void run(Runnable[] actions, int i) {
        if (actions != null && i < actions.length && actions[i] != null) {
            actions[i].run();
        }
    }

    /**
     * The dialog itself: an AlertDialog whose window shows Clue's card instead of the stock alert
     * layout (which drew a grey bar behind the buttons). Its views exist from construction, so
     * {@link #getButton} works before it shows.
     */
    private static final class Card extends AlertDialog {
        /** The action pill: accent gradient (the game menu's Return to stream). */
        static final int PRIMARY = 0;
        /** The action pill for a danger action: coral (the game menu's Quit). */
        static final int DANGER = 1;
        /** A dark pill: Cancel, Later, Help. */
        static final int QUIET = 2;

        private final Context ctx;
        private final LinearLayout card;
        private final TextView title;
        private final ScrollView textScroll;
        private final TextView text;
        private final FrameLayout extraBox;
        private final LinearLayout buttons;
        private Button positive, negative, neutral;
        private View extra;
        /** Focus the last button when shown (else a view in {@link #extra} takes the focus). */
        boolean focusAction;
        /** Run on Cancel by Back or a tap outside; null for nothing. */
        Runnable cancelAction;

        Card(Activity activity) {
            super(activity, R.style.ClueDialog);
            ctx = activity;
            int side = dp(28);
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(side, dp(26), side, dp(22));
            // A focused pill lifts 2% past the button row and the card's padding line; nothing may clip its ring
            card.setClipChildren(false);
            card.setClipToPadding(false);
            card.setBackground(ClueUi.round(0xF7121417, ClueUi.dpf(ctx, 22), 0x14FFFFFF, Math.max(1, dp(1))));

            title = ClueUi.text(ctx, 24, ClueUi.TEXT, 700);
            title.setSingleLine(false);
            title.setMaxLines(2);
            title.setLetterSpacing(-0.01f);
            title.setVisibility(View.GONE);
            card.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // A long text (Help) scrolls inside the card, up to half the screen
            final int cap = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.5f);
            textScroll = new ScrollView(ctx) {
                @Override
                protected void onMeasure(int w, int h) {
                    super.onMeasure(w, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
                }
            };
            textScroll.setFocusable(false);
            textScroll.setVerticalScrollBarEnabled(false);
            textScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            textScroll.setVerticalFadingEdgeEnabled(true);
            textScroll.setFadingEdgeLength(dp(24));
            text = ClueUi.text(ctx, 16, 0xFFB4BCC7, 400);
            text.setSingleLine(false);
            text.setMaxLines(Integer.MAX_VALUE);
            text.setEllipsize(null);
            text.setLineSpacing(dp(4), 1f);
            textScroll.addView(text, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            textScroll.setVisibility(View.GONE);
            card.addView(textScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            extraBox = new FrameLayout(ctx);
            extraBox.setClipChildren(false);
            extraBox.setClipToPadding(false);
            extraBox.setVisibility(View.GONE);
            card.addView(extraBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            buttons = new LinearLayout(ctx);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            buttons.setClipChildren(false);
            buttons.setClipToPadding(false);
            buttons.setVisibility(View.GONE);
            card.addView(buttons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            setOnShowListener(x -> {
                if (focusAction && positive != null) {
                    positive.setFocusable(true);
                    positive.requestFocus();
                }
            });
            setOnCancelListener(x -> run(cancelAction));
        }

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            // The card replaces the stock alert layout
            setContentView(card);
            FocusRoom.install(card);
            Window w = getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(0));
                int screen = ctx.getResources().getDisplayMetrics().widthPixels;
                int width = Math.min(screen - dp(48), Math.max(dp(460), Math.min(dp(600), Math.round(screen * 0.42f))));
                w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
                // The stock layout had no field, so the window was kept from the keyboard; a field here needs it
                if (hasEditor(extra)) {
                    w.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                    riseAboveKeyboard(w);
                }
            }
        }

        // The window is immersive (fullscreen), so the keyboard can't resize it and it stayed
        // centred under the keyboard: while the keyboard shows, the card moves to the top instead
        private void riseAboveKeyboard(Window w) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
                return;
            }
            w.getDecorView().setOnApplyWindowInsetsListener((v, insets) -> {
                boolean up = insets.isVisible(WindowInsets.Type.ime());
                WindowManager.LayoutParams lp = w.getAttributes();
                int gravity = up ? Gravity.TOP | Gravity.CENTER_HORIZONTAL : Gravity.CENTER;
                int y = up ? dp(32) : 0;
                if (lp.gravity != gravity || lp.y != y) {
                    lp.gravity = gravity;
                    lp.y = y;
                    w.setAttributes(lp);
                }
                return v.onApplyWindowInsets(insets);
            });
        }

        @Override
        public void setTitle(CharSequence t) {
            super.setTitle(t); // the window's title, for accessibility
            title.setText(t);
            title.setVisibility(t != null && t.length() > 0 ? View.VISIBLE : View.GONE);
            space();
        }

        @Override
        public void setMessage(CharSequence m) {
            text.setText(m);
            textScroll.setVisibility(m != null && m.length() > 0 ? View.VISIBLE : View.GONE);
            space();
        }

        void setExtra(View v) {
            extra = v;
            extraBox.removeAllViews();
            if (v != null) {
                extraBox.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            extraBox.setVisibility(v != null ? View.VISIBLE : View.GONE);
            space();
        }

        @Override
        public Button getButton(int which) {
            switch (which) {
                case BUTTON_POSITIVE:
                    return positive;
                case BUTTON_NEGATIVE:
                    return negative;
                case BUTTON_NEUTRAL:
                    return neutral;
                default:
                    return null;
            }
        }

        void addButton(int which, CharSequence label, int kind, Runnable action) {
            Button b = pill(label, kind);
            b.setOnClickListener(v -> {
                // Once: a second tap before the dialog is gone does nothing
                if (!isShowing()) {
                    return;
                }
                action.run();
                dismiss();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52));
            if (buttons.getChildCount() > 0) {
                lp.setMarginStart(dp(8));
            }
            buttons.addView(b, lp);
            buttons.setVisibility(View.VISIBLE);
            if (which == BUTTON_POSITIVE) {
                positive = b;
            } else if (which == BUTTON_NEGATIVE) {
                negative = b;
            } else {
                neutral = b;
            }
            space();
        }

        // The gaps between the parts that show: title, text, extra view, buttons
        private void space() {
            View prev = null;
            for (int i = 0; i < card.getChildCount(); i++) {
                View v = card.getChildAt(i);
                if (v.getVisibility() == View.GONE) {
                    continue;
                }
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
                int top = 0;
                if (prev != null) {
                    top = v == buttons ? dp(26) : v == textScroll && prev == title ? dp(10) : dp(20);
                }
                lp.topMargin = top;
                v.setLayoutParams(lp);
                prev = v;
            }
        }

        // The in-stream game menu's footer buttons (QuickMenuPanel.footerButton) at dialog size: a 46dp
        // pill inside a 3dp margin that holds the focus halo, so the ring is drawn inside the button
        private Button pill(CharSequence label, int kind) {
            Button b = new Button(ctx, null, 0, 0);
            b.setText(label);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setGravity(Gravity.CENTER);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            b.setIncludeFontPadding(false);
            b.setMinWidth(dp(120));
            b.setMinimumWidth(dp(120));
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setPadding(dp(28), 0, dp(28), 0);
            b.setFocusable(true);
            float r = dp(23);
            int inset = dp(3);
            Drawable rest, focused, pressed;
            if (kind == PRIMARY) {
                b.setTextColor(ClueUi.INK);
                b.setTypeface(ClueUi.font(700));
                GradientDrawable lit = ClueUi.gradient(ClueUi.ACCENT_FOCUS_A, ClueUi.ACCENT_FOCUS_B, r);
                rest = inset(ClueUi.gradient(ClueUi.ACCENT, ClueUi.ACCENT_DARK, r), inset);
                focused = halo(lit, inset);
                pressed = inset(ClueUi.gradient(ClueUi.ACCENT_DARK, ClueUi.ACCENT_DARK, r), inset);
            } else if (kind == DANGER) {
                b.setTextColor(ClueUi.DANGER);
                b.setTypeface(ClueUi.font(700));
                rest = inset(ClueUi.round(ClueUi.alpha(ClueUi.DANGER, 0.08f), r, ClueUi.alpha(ClueUi.DANGER, 0.45f), dp(1)), inset);
                focused = inset(ClueUi.round(ClueUi.alpha(ClueUi.DANGER, 0.16f), r, ClueUi.DANGER, dp(2)), inset);
                pressed = inset(ClueUi.round(ClueUi.alpha(ClueUi.DANGER, 0.24f), r, ClueUi.DANGER, dp(2)), inset);
            } else {
                b.setTextColor(ClueUi.TEXT);
                b.setTypeface(ClueUi.font(500));
                rest = inset(ClueUi.round(0x0DFFFFFF, r, 0x1FFFFFFF, dp(1)), inset);
                focused = inset(ClueUi.round(0x17FFFFFF, r, ClueUi.ACCENT, dp(2)), inset);
                pressed = inset(ClueUi.round(0x24FFFFFF, r, ClueUi.ACCENT, dp(2)), inset);
            }
            b.setBackground(ClueUi.states(rest, focused, pressed, 160, 160));
            b.setStateListAnimator(AnimatorInflater.loadStateListAnimator(ctx, R.animator.clue_press));
            return b;
        }

        private static Drawable inset(Drawable d, int px) {
            LayerDrawable l = new LayerDrawable(new Drawable[]{d});
            l.setLayerInset(0, px, px, px, px);
            return l;
        }

        // The lit pill with the accent halo (35%) in the 3dp margin around it
        private Drawable halo(Drawable lit, int px) {
            GradientDrawable ring = ClueUi.round(0, dp(26), ClueUi.alpha(ClueUi.ACCENT, 0.35f), px);
            LayerDrawable l = new LayerDrawable(new Drawable[]{ring, lit});
            l.setLayerInset(1, px, px, px, px);
            return l;
        }

        // D-pad up or down with nowhere to move the focus scrolls a long text instead
        @Override
        public boolean onKeyDown(int keyCode, KeyEvent event) {
            if ((keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN)
                    && textScroll.getVisibility() == View.VISIBLE) {
                int dir = keyCode == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                View f = getCurrentFocus();
                View next = f != null ? f.focusSearch(dir < 0 ? View.FOCUS_UP : View.FOCUS_DOWN) : null;
                if ((next == null || next == f) && textScroll.canScrollVertically(dir)) {
                    textScroll.smoothScrollBy(0, dir * dp(96));
                    return true;
                }
            }
            return super.onKeyDown(keyCode, event);
        }

        private int dp(float v) {
            return ClueUi.dp(ctx, v);
        }

        private static boolean hasEditor(View v) {
            if (v == null) {
                return false;
            }
            if (v.onCheckIsTextEditor()) {
                return true;
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    if (hasEditor(g.getChildAt(i))) {
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
