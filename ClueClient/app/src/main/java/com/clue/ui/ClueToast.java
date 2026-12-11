package com.clue.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.R;

/**
 * CLUE: the redesign's toast (mockups' {@code .toast}): a dark glass pill at the bottom, a check in
 * the accent and one line of text. It rises 12dp while fading in (260 ms on the Clue ease), stays
 * 1.8 s and fades out in 160 ms. Shown over the quick menu while it is open (centred on the stream
 * area left of the panel), or over the activity after the menu has closed.
 */
public final class ClueToast {
    private static final long SHOW_MS = 1800;

    private ClueToast() {
    }

    /** Over the activity's content, centred at the bottom. */
    public static void show(Activity activity, String text) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        View content = activity.findViewById(android.R.id.content);
        if (content instanceof FrameLayout) {
            show((FrameLayout) content, text, -1);
        }
    }

    /**
     * @param centreX the x the toast is centred on, in {@code host}'s pixels; -1 for the middle
     */
    public static void show(FrameLayout host, String text, int centreX) {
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
        pill.setPadding(Math.round(12 * dp), 0, Math.round(16 * dp), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xD90C0E11);
        bg.setCornerRadius(20 * dp);
        bg.setStroke(Math.max(1, Math.round(dp)), 0x12FFFFFF);
        pill.setBackground(bg);
        pill.setElevation(10 * dp);

        ImageView check = new ImageView(host.getContext());
        check.setImageResource(R.drawable.clue_ic_check);
        check.setColorFilter(host.getContext().getColor(R.color.clue_accent));
        pill.addView(check, new LinearLayout.LayoutParams(Math.round(18 * dp), Math.round(18 * dp)));

        TextView t = new TextView(host.getContext());
        t.setText(text);
        t.setSingleLine(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setTextColor(host.getContext().getColor(R.color.clue_launcher_text));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.setMarginStart(Math.round(10 * dp));
        pill.addView(t, tl);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(40 * dp),
                Gravity.BOTTOM | Gravity.START);
        lp.bottomMargin = Math.round(22 * dp);
        host.addView(pill, lp);
        pill.setAlpha(0f);
        pill.setTranslationY(12 * dp);
        pill.post(() -> {
            int cx = centreX >= 0 ? centreX : host.getWidth() / 2;
            pill.setTranslationX(cx - pill.getWidth() / 2f);
            pill.animate().alpha(1f).translationY(0).setDuration(260)
                    .setInterpolator(AnimationUtils.loadInterpolator(host.getContext(), R.interpolator.clue_ease))
                    .withEndAction(() -> pill.animate().alpha(0f).translationY(12 * dp).setStartDelay(SHOW_MS).setDuration(160)
                            .withEndAction(() -> host.removeView(pill)).start())
                    .start();
        });
    }
}
