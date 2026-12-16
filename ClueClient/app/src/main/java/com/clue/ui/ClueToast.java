package com.clue.ui;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.R;

import java.lang.ref.WeakReference;

/**
 * CLUE: the redesign's toast (mockups' {@code .toast}): a dark glass pill at the bottom, an icon in
 * the accent and up to three lines of text. It rises 12dp while fading in (260 ms on the Clue
 * ease), stays 1.8 s (longer for a longer text, see {@link #holdMs}) and fades out in 160 ms.
 * Shown over the quick menu while it is open (centred on the stream area left of the panel), or
 * over the activity: over the stream, it is a view in the stream activity, not a window.
 * <p>
 * {@link #done} (a check: something happened) and {@link #note} (an info mark: something to
 * know, or something that failed) may be called from any thread and with any context. When the
 * context's activity is finishing (a stream that just ended), the toast goes to the activity the
 * user is looking at, or to the next one that comes up within 1.5 s; with no Clue activity in
 * front, the system toast says it.
 */
public final class ClueToast {
    private static final long SHOW_MS = 1800;
    private static final long MAX_SHOW_MS = 4000;
    /** Texts up to this long stay {@link #SHOW_MS}; each character more adds {@link #MS_PER_CHAR}. */
    private static final int SHORT_CHARS = 40;
    private static final long MS_PER_CHAR = 40;

    private static Handler main; // made on first use, so the JVM tests can load this class
    // The activity in front, so a toast from a finishing one still shows (main thread only)
    private static WeakReference<Activity> resumed = new WeakReference<>(null);
    private static boolean tracking;

    private ClueToast() {
    }

    /** A check toast over the activity's content, centred at the bottom. */
    public static void show(Activity activity, String text) {
        done(activity, text);
    }

    /** A check toast: something the user asked for happened. Any thread. */
    public static void done(Context context, CharSequence text) {
        post(context, text, R.drawable.clue_ic_check);
    }

    /** An info toast: something to know, or something that did not work. Any thread. */
    public static void note(Context context, CharSequence text) {
        post(context, text, R.drawable.clue_ic_info);
    }

    public static void note(Context context, int textRes) {
        note(context, context.getText(textRes));
    }

    /**
     * Starts following which activity is in front, so a toast from a finishing activity (the
     * stream's results after it closes) lands on the next one. Cheap and idempotent; the stream
     * calls it when it opens.
     */
    public static void track(Context context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main().post(() -> track(context));
            return;
        }
        if (tracking || !(context.getApplicationContext() instanceof Application)) {
            return;
        }
        tracking = true;
        ((Application) context.getApplicationContext()).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(Activity activity) {
                resumed = new WeakReference<>(activity);
                showPending(activity);
            }

            @Override
            public void onActivityPaused(Activity activity) {
                if (resumed.get() == activity) {
                    resumed = new WeakReference<>(null);
                }
            }

            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
    }

    /**
     * How long a toast stays, by the length of its text: {@link #SHOW_MS} up to
     * {@link #SHORT_CHARS} characters, then {@link #MS_PER_CHAR} more for each, up to
     * {@link #MAX_SHOW_MS}.
     */
    static long holdMs(int chars) {
        long extra = Math.max(0, chars - SHORT_CHARS) * MS_PER_CHAR;
        return Math.min(MAX_SHOW_MS, SHOW_MS + extra);
    }

    private static synchronized Handler main() {
        if (main == null) {
            main = new Handler(Looper.getMainLooper());
        }
        return main;
    }

    private static void post(Context context, CharSequence text, int icon) {
        if (context == null || TextUtils.isEmpty(text)) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            place(context, text, icon);
        } else {
            main().post(() -> place(context, text, icon));
        }
    }

    private static void place(Context context, CharSequence text, int icon) {
        track(context);
        Activity own = activityOf(context);
        FrameLayout host = hostOf(own);
        if (host == null) {
            host = hostOf(resumed.get());
        }
        if (host != null) {
            show(host, text, -1, icon);
            return;
        }
        final Context app = context.getApplicationContext();
        if (own == null) {
            // A service with no Clue screen in front
            systemToast(app, text);
            return;
        }
        // Between two activities (one finished, the next not resumed yet): the next one shows it,
        // or the system toast if none comes up in time
        dropPending();
        pendingText = text;
        pendingIcon = icon;
        pendingTimeout = () -> {
            pendingText = null;
            pendingTimeout = null;
            systemToast(app, text);
        };
        main().postDelayed(pendingTimeout, PENDING_MS);
    }

    private static void systemToast(Context app, CharSequence text) {
        Toast.makeText(app, text, holdMs(text.length()) > SHOW_MS ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
    }

    /** How long a toast waits for the next activity before the system toast says it instead. */
    private static final long PENDING_MS = 1500;
    private static CharSequence pendingText;
    private static int pendingIcon;
    private static Runnable pendingTimeout;

    // A waiting toast goes to the activity that just came up
    private static void showPending(Activity activity) {
        if (pendingText == null) {
            return;
        }
        FrameLayout host = hostOf(activity);
        if (host != null) {
            show(host, pendingText, -1, pendingIcon);
            dropPending();
        }
    }

    private static void dropPending() {
        pendingText = null;
        if (pendingTimeout != null) {
            main().removeCallbacks(pendingTimeout);
            pendingTimeout = null;
        }
    }

    private static Activity activityOf(Context c) {
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return (Activity) c;
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    private static FrameLayout hostOf(Activity a) {
        if (a == null || a.isFinishing() || a.isDestroyed()) {
            return null;
        }
        View content = a.findViewById(android.R.id.content);
        return content instanceof FrameLayout ? (FrameLayout) content : null;
    }

    /**
     * @param centreX the x the toast is centred on, in {@code host}'s pixels; -1 for the middle
     */
    public static void show(FrameLayout host, String text, int centreX) {
        show(host, text, centreX, R.drawable.clue_ic_check);
    }

    static void show(FrameLayout host, CharSequence text, int centreX, int icon) {
        float dp = host.getResources().getDisplayMetrics().density;
        // One toast at a time: a new one replaces the one showing
        for (int i = host.getChildCount() - 1; i >= 0; i--) {
            View v = host.getChildAt(i);
            if ("clue-toast".equals(v.getTag())) {
                v.animate().cancel();
                host.removeViewAt(i);
            }
        }
        LinearLayout pill = new LinearLayout(host.getContext());
        pill.setTag("clue-toast");
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Math.round(12 * dp), Math.round(9 * dp), Math.round(16 * dp), Math.round(9 * dp));
        pill.setMinimumHeight(Math.round(40 * dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xD90C0E11);
        bg.setCornerRadius(20 * dp);
        bg.setStroke(Math.max(1, Math.round(dp)), 0x12FFFFFF);
        pill.setBackground(bg);
        pill.setElevation(10 * dp);

        ImageView mark = new ImageView(host.getContext());
        mark.setImageResource(icon);
        mark.setColorFilter(host.getContext().getColor(R.color.clue_accent));
        pill.addView(mark, new LinearLayout.LayoutParams(Math.round(18 * dp), Math.round(18 * dp)));

        TextView t = new TextView(host.getContext());
        t.setText(text);
        t.setMaxLines(3);
        t.setEllipsize(TextUtils.TruncateAt.END);
        // Long messages (connection warnings) wrap instead of running off the screen
        t.setMaxWidth(Math.round(host.getResources().getDisplayMetrics().widthPixels * 0.6f));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setTextColor(host.getContext().getColor(R.color.clue_launcher_text));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.setMarginStart(Math.round(10 * dp));
        pill.addView(t, tl);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lp.bottomMargin = Math.round(22 * dp);
        host.addView(pill, lp);
        pill.setAlpha(0f);
        pill.setTranslationY(12 * dp);
        long hold = holdMs(text.length());
        pill.post(() -> {
            int cx = centreX >= 0 ? centreX : host.getWidth() / 2;
            pill.setTranslationX(cx - pill.getWidth() / 2f);
            pill.animate().alpha(1f).translationY(0).setDuration(260)
                    .setInterpolator(AnimationUtils.loadInterpolator(host.getContext(), R.interpolator.clue_ease))
                    .withEndAction(() -> pill.animate().alpha(0f).translationY(12 * dp).setStartDelay(hold).setDuration(160)
                            .withEndAction(() -> host.removeView(pill)).start())
                    .start();
        });
    }
}
