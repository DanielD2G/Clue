package com.limelight.utils;

import java.util.ArrayList;

import android.app.Activity;
import android.app.AlertDialog;

import com.clue.ui.ClueDialog;
import com.limelight.R;

public class Dialog implements Runnable {
    private final String title;
    private final String message;
    private final Activity activity;
    private final Runnable runOnDismiss;

    private AlertDialog alert;

    private static final ArrayList<Dialog> rundownDialogs = new ArrayList<>();

    private Dialog(Activity activity, String title, String message, Runnable runOnDismiss)
    {
        this.activity = activity;
        this.title = title;
        this.message = message;
        this.runOnDismiss = runOnDismiss;
    }

    public static void closeDialogs()
    {
        synchronized (rundownDialogs) {
            // CLUE: a copy, since a dismissed dialog takes itself off the list
            for (Dialog d : new ArrayList<>(rundownDialogs)) {
                if (d.alert != null && d.alert.isShowing()) {
                    d.alert.dismiss();
                }
            }

            rundownDialogs.clear();
        }
    }

    public static void displayDialog(final Activity activity, String title, String message, final boolean endAfterDismiss)
    {
        activity.runOnUiThread(new Dialog(activity, title, message, new Runnable() {
            @Override
            public void run() {
                if (endAfterDismiss) {
                    activity.finish();
                }
            }
        }));
    }

    public static void displayDialog(Activity activity, String title, String message, Runnable runOnDismiss)
    {
        activity.runOnUiThread(new Dialog(activity, title, message, runOnDismiss));
    }

    @Override
    public void run() {
        // If we're dying, don't bother creating a dialog
        if (activity.isFinishing())
            return;

        // CLUE: drawn as a Clue dialog (com.clue.ui.ClueDialog): Help and OK, OK focused. Back
        // (B on a controller) does what OK does, so a controller user is never stuck on it; a tap
        // outside still does nothing.
        final Runnable ok = () -> {
            if (runOnDismiss != null) {
                runOnDismiss.run();
            }
        };
        alert = ClueDialog.show(activity, title, message, null,
                new CharSequence[]{activity.getResources().getText(R.string.help),
                        activity.getResources().getText(android.R.string.ok)},
                new Runnable[]{() -> {
                    ok.run();
                    HelpLauncher.launchTroubleshooting(activity);
                }, ok});
        alert.setCanceledOnTouchOutside(false);
        alert.setOnCancelListener(d -> ok.run());
        alert.setOnDismissListener(d -> {
            synchronized (rundownDialogs) {
                rundownDialogs.remove(Dialog.this);
            }
        });

        synchronized (rundownDialogs) {
            rundownDialogs.add(this);
        }
    }

}
