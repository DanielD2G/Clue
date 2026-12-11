package com.clue.launcher;

import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.TextView;

import com.limelight.R;

// CLUE: shared bits of Clue's full-screen screens (launcher, settings, add PC)
public final class ClueScreen {
    private ClueScreen() {}

    // Wires clue_screen_header.xml: back button, title and the tappable B hint
    public static void setupHeader(final Activity activity, CharSequence title) {
        ((TextView) activity.findViewById(R.id.screen_title)).setText(title);
        View.OnClickListener back = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                activity.onBackPressed();
            }
        };
        activity.findViewById(R.id.screen_back).setOnClickListener(back);
        activity.findViewById(R.id.screen_hint_b).setOnClickListener(back);
    }

    public interface Condition {
        boolean met();
    }

    /**
     * Keeps {@code activity}'s window from drawing its first frame until {@code ready} is met, for
     * at most {@code maxMs}, so a screen whose content arrives a moment after onCreate (a
     * service bind, a cache read) first appears complete. The system keeps showing whatever was
     * on screen before meanwhile (the starting window on a cold start). {@code then} runs as the
     * first frame is let through.
     */
    public static void holdFirstFrame(final Activity activity, final long maxMs, final Condition ready, final Runnable then) {
        final View view = activity.getWindow().getDecorView();
        final long start = android.os.SystemClock.uptimeMillis();
        final long until = android.os.SystemClock.uptimeMillis() + maxMs;
        view.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (!ready.met() && android.os.SystemClock.uptimeMillis() < until) {
                    // Skipping a draw schedules another pass, so this is asked again next frame
                    return false;
                }
                view.getViewTreeObserver().removeOnPreDrawListener(this);
                com.limelight.LimeLog.info("Clue first frame of " + activity.getClass().getSimpleName()
                        + ": held " + (android.os.SystemClock.uptimeMillis() - start) + " ms, content ready=" + ready.met());
                if (then != null) {
                    then.run();
                }
                return true;
            }
        });
    }

    // Hides the system bars and drops the status bar padding UiHelper.notifyNewRootView() adds
    public static void applyImmersive(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                v.setPadding(0, 0, 0, 0);
                return insets;
            }
        });
        content.setPadding(0, 0, 0, 0);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = activity.getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        }
        else {
            activity.getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                    View.SYSTEM_UI_FLAG_FULLSCREEN |
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }
}
