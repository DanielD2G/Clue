package com.clue.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.R;

/**
 * CLUE: the controller legend at the bottom right of every launcher page (clue.css {@code .legend}):
 * 40dp tappable hints, a white 24dp key and a dim label, 6dp apart, 24dp from the right and 16dp
 * from the bottom. The page sets the hints for whatever holds focus; a tap runs the hint's action.
 */
public final class ClueLegend {
    public static final class Hint {
        final String key;
        final String label;
        final Runnable action;

        public Hint(String key, String label, Runnable action) {
            this.key = key;
            this.label = label;
            this.action = action;
        }
    }

    private final LinearLayout root;
    private String signature = "";

    public ClueLegend(FrameLayout parent) {
        Context c = parent.getContext();
        root = new LinearLayout(c);
        root.setId(R.id.clue_legend);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        lp.rightMargin = ClueUi.dp(c, 24);
        lp.bottomMargin = ClueUi.dp(c, 16);
        parent.addView(root, lp);
    }

    public LinearLayout getView() {
        return root;
    }

    /** Replaces the hints (a no-op when they are the same keys and labels). */
    public void set(Hint... hints) {
        StringBuilder sig = new StringBuilder();
        for (Hint h : hints) {
            sig.append(h.key).append('\u0001').append(h.label).append('\u0002');
        }
        String s = sig.toString();
        Context c = root.getContext();
        if (s.equals(signature)) {
            // Same hints: only the actions may differ
            for (int i = 0; i < hints.length && i < root.getChildCount(); i++) {
                final Runnable a = hints[i].action;
                root.getChildAt(i).setOnClickListener(a != null ? v -> a.run() : null);
            }
            return;
        }
        signature = s;
        root.removeAllViews();
        for (Hint h : hints) {
            LinearLayout hint = new LinearLayout(c);
            hint.setOrientation(LinearLayout.HORIZONTAL);
            hint.setGravity(Gravity.CENTER_VERTICAL);
            hint.setPadding(ClueUi.dp(c, 8), 0, ClueUi.dp(c, 12), 0);
            float r = ClueUi.dpf(c, 14);
            hint.setBackground(ClueUi.states(null, null, ClueUi.round(ClueUi.WHITE_5, r, 0, 0), 120, 120));
            hint.setFocusable(false);
            ClueUi.press(hint);
            TextView key = ClueUi.text(c, 12, ClueUi.BG, 500);
            key.setGravity(Gravity.CENTER);
            key.setText(h.key);
            GradientDrawable circle = new GradientDrawable();
            circle.setColor(0xFFFFFFFF);
            circle.setCornerRadius(ClueUi.dpf(c, 12));
            key.setBackground(circle);
            int kw = h.key.length() > 1 ? ViewGroup.LayoutParams.WRAP_CONTENT : ClueUi.dp(c, 24);
            if (h.key.length() > 1) {
                key.setPadding(ClueUi.dp(c, 5), 0, ClueUi.dp(c, 5), 0);
                key.setMinWidth(ClueUi.dp(c, 24));
            }
            hint.addView(key, new LinearLayout.LayoutParams(kw, ClueUi.dp(c, 24)));
            if (h.label != null && !h.label.isEmpty()) {
                TextView label = ClueUi.text(c, 14, ClueUi.TEXT_DIM, 500);
                label.setText(h.label);
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                llp.leftMargin = ClueUi.dp(c, 8);
                hint.addView(label, llp);
            }
            final Runnable a = h.action;
            hint.setClickable(a != null);
            if (a != null) {
                hint.setOnClickListener(v -> a.run());
            }
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 40));
            hlp.leftMargin = ClueUi.dp(c, 6);
            root.addView(hint, hlp);
            hint.setAlpha(0f);
            hint.animate().alpha(1f).setDuration(160).start();
        }
    }
}
