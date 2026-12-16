package com.clue.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.limelight.R;

/**
 * Clue's dialogs (mockups' M10 dialog): title, text, an optional view under the text and up to
 * three buttons, right-aligned, the last one the positive action and focused, so a controller
 * user lands on it. Back (B on a controller) cancels. Every dialog keeps the system bars hidden,
 * so one shown over the stream leaves it immersive. Upstream screens reach these through
 * {@code com.limelight.utils.Dialog}, {@code SpinnerDialog} and {@code UiHelper}.
 */
public final class ClueDialog {
    private ClueDialog() {
    }

    /**
     * A dialog with {@code labels.length} buttons (up to three). {@code labels} and
     * {@code actions} pair up; a null action just closes. No labels gives a single OK. The last
     * button is focused unless {@code extra} is given (a field in it takes the focus instead).
     */
    public static AlertDialog show(Activity activity, CharSequence title, CharSequence text, View extra,
                                   CharSequence[] labels, Runnable[] actions) {
        AlertDialog d = build(activity, title, text, extra, labels, actions);
        d.setOnShowListener(x -> {
            if (extra == null) {
                focusPositive(d);
            }
        });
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
        AlertDialog d = build(activity, title, text, null,
                new CharSequence[]{activity.getString(R.string.clue_gp_cancel), action},
                new Runnable[]{onCancel, onAction});
        d.setOnCancelListener(x -> run(onCancel));
        d.setOnShowListener(x -> {
            Button b = d.getButton(AlertDialog.BUTTON_POSITIVE);
            if (b != null && danger) {
                b.setTextColor(ClueUi.DANGER);
            }
            focusPositive(d);
        });
        showImmersive(activity, d);
        return d;
    }

    /**
     * A busy dialog: title, text and the connect screen's segmented bar running without end.
     * {@link #setBusyProgress} turns the bar into a fill when the work knows how far it got.
     * With {@code onCancel} it has a focused Cancel button and Back cancels; without it, it can't
     * be dismissed by the user and closes when the work ends.
     */
    public static AlertDialog busy(Activity activity, CharSequence title, CharSequence text, Runnable onCancel) {
        SegmentedProgressView bar = new SegmentedProgressView(activity, null);
        bar.setIndeterminate(true);
        bar.setId(R.id.clue_busy_bar);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int side = ClueUi.dp(activity, 24);
        box.setPadding(side, ClueUi.dp(activity, 14), side, ClueUi.dp(activity, onCancel != null ? 4 : 20));
        box.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.setFocusable(false);

        AlertDialog d;
        if (onCancel != null) {
            d = build(activity, title, text, box, new CharSequence[]{activity.getString(R.string.clue_gp_cancel)},
                    new Runnable[]{onCancel});
            d.setCancelable(true);
            d.setCanceledOnTouchOutside(false);
            d.setOnCancelListener(x -> onCancel.run());
            d.setOnShowListener(x -> focusPositive(d));
        } else {
            d = new AlertDialog.Builder(activity, R.style.ClueDialog).setTitle(title).setMessage(text).setView(box).create();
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
        field.setTextSize(18);
        field.setTextColor(ClueUi.TEXT);
        field.setHintTextColor(ClueUi.TEXT_DIM);
        field.setHint(hint);
        field.setPadding(ClueUi.dp(c, 16), 0, ClueUi.dp(c, 16), 0);
        field.setBackground(ClueUi.round(0xFF0F2236, ClueUi.dpf(c, 10), ClueUi.ACCENT, ClueUi.dp(c, 2)));
        return field;
    }

    /** {@code field} in a padded box, to pass as a dialog's extra view. */
    public static LinearLayout fieldBox(Context c, EditText field) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int side = ClueUi.dp(c, 24);
        box.setPadding(side, 0, side, 0);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(c, 52));
        flp.topMargin = ClueUi.dp(c, 16);
        box.addView(field, flp);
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

    private static AlertDialog build(Activity activity, CharSequence title, CharSequence text, View extra,
                                     CharSequence[] labels, Runnable[] actions) {
        AlertDialog.Builder b = new AlertDialog.Builder(activity, R.style.ClueDialog);
        if (title != null) {
            b.setTitle(title);
        }
        if (text != null) {
            b.setMessage(text);
        }
        if (extra != null) {
            b.setView(extra);
        }
        int n = labels == null ? 0 : labels.length;
        if (n == 0) {
            b.setPositiveButton(android.R.string.ok, null);
        }
        int[] buttons = buttonsFor(n);
        for (int i = 0; i < n; i++) {
            final int index = i;
            DialogInterface.OnClickListener l = (dialog, which) -> run(actions, index);
            if (buttons[i] == DialogInterface.BUTTON_POSITIVE) {
                b.setPositiveButton(labels[i], l);
            } else if (buttons[i] == DialogInterface.BUTTON_NEGATIVE) {
                b.setNegativeButton(labels[i], l);
            } else {
                b.setNeutralButton(labels[i], l);
            }
        }
        return b.create();
    }

    private static void focusPositive(AlertDialog d) {
        Button b = d.getButton(AlertDialog.BUTTON_POSITIVE);
        if (b != null) {
            b.setFocusable(true);
            b.requestFocus();
        }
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
}
