package com.clue.ui;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.widget.TextView;

import com.limelight.R;

/**
 * Drives the connecting screen in activity_game (DroidDeck's loading layout): title, the current
 * stage, a segmented bar that advances with moonlight-common-c's connection stages and a halo
 * that breathes behind the logo. Same calls as the SpinnerDialog it replaces (setMessage, dismiss),
 * callable from any thread. Once dismissed the views are GONE and nothing animates.
 */
public final class ConnectingScreen {
    /** moonlight-common-c STAGE_PLATFORM_INIT .. STAGE_INPUT_STREAM_START */
    static final int STAGES = 11;

    private final Activity activity;
    private final View root;
    private final TextView title;
    private final TextView stage;
    private final SegmentedProgressView progress;
    private final ObjectAnimator breathe;
    private int stagesSeen;
    private boolean dismissed;

    public ConnectingScreen(Activity activity, Runnable onCancel) {
        this.activity = activity;
        root = activity.findViewById(R.id.connectingOverlay);
        title = activity.findViewById(R.id.connectingTitle);
        stage = activity.findViewById(R.id.connectingStage);
        progress = activity.findViewById(R.id.connectingProgress);
        activity.findViewById(R.id.connectingCancel).setOnClickListener(v -> onCancel.run());

        View glow = activity.findViewById(R.id.connectingGlow);
        breathe = ObjectAnimator.ofPropertyValuesHolder(glow,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1.0f, 1.35f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.0f, 1.35f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 1.0f, 0.35f));
        breathe.setDuration(1400);
        breathe.setRepeatMode(ValueAnimator.REVERSE);
        breathe.setRepeatCount(ValueAnimator.INFINITE);
        breathe.start();

        progress.setProgress(0.04f);
        root.setVisibility(View.VISIBLE);
    }

    public void setPcName(String pcName) {
        if (pcName != null) {
            activity.runOnUiThread(() -> title.setText(
                    activity.getString(R.string.clue_connect_title, pcName)));
        }
    }

    /** A connection stage started: show its name and advance the bar. */
    public void onStage(String message) {
        activity.runOnUiThread(() -> {
            if (dismissed) return;
            stagesSeen++;
            stage.setText(message);
            progress.setProgress(progressFor(stagesSeen));
        });
    }

    static float progressFor(int stagesSeen) {
        // Each stage fills its share; the bar never shows full before the stream starts
        return Math.min(0.96f, 0.04f + 0.92f * stagesSeen / STAGES);
    }

    public void setMessage(String message) {
        activity.runOnUiThread(() -> {
            if (!dismissed) stage.setText(message);
        });
    }

    public boolean isShowing() {
        return !dismissed;
    }

    /** Fills the bar and fades the screen out over the first frames of the stream. */
    public void dismiss() {
        activity.runOnUiThread(() -> {
            if (dismissed) return;
            dismissed = true;
            progress.setProgress(1f);
            root.animate().alpha(0f).setStartDelay(120).setDuration(220)
                    .setInterpolator(new AccelerateInterpolator())
                    .withEndAction(() -> {
                        breathe.cancel();
                        root.setVisibility(View.GONE);
                    }).start();
        });
    }

    /** Hides at once (activity finishing or an error dialog taking over). */
    public void hideNow() {
        activity.runOnUiThread(() -> {
            dismissed = true;
            breathe.cancel();
            root.animate().cancel();
            root.setVisibility(View.GONE);
        });
    }
}
