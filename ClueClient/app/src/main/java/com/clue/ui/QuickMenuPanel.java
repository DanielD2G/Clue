package com.clue.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AnimationUtils;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.R;

import java.util.ArrayList;
import java.util.List;

/**
 * In-stream quick menu in DroidDeck's layout: a panel that slides in from the right with round
 * header buttons (close, keyboard, power with a red ring), action cards, and collapsible
 * sections with uppercase titles, a summary line and a rotating chevron. Power opens a small
 * confirm popover anchored under it.
 *
 * Only the presentation lives here; the actions are the Artemis menu entries built by GameMenu.
 * Nothing here runs while streaming unless the panel is open.
 */
public final class QuickMenuPanel {
    public static final class Item {
        final String label;
        final Runnable action;

        public Item(String label, Runnable action) {
            this.label = label;
            this.action = action;
        }
    }

    /** Builds the items of a section the first time it is expanded. */
    public interface ItemSource {
        List<Item> items();
    }


    private final Context ctx;
    private final float dp;
    private final Dialog dialog;
    private final FrameLayout root;
    private final LinearLayout header;
    private final LinearLayout list;
    private View popover;
    private View powerButton;
    private Runnable onCancel;

    public QuickMenuPanel(Context context, String title) {
        ctx = context;
        dp = context.getResources().getDisplayMetrics().density;

        root = new FrameLayout(ctx);
        LinearLayout column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(16), px(16), px(16), 0);
        root.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Header: close on the left, title, then the round buttons on the right
        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        column.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(52)));

        View close = roundButton(R.drawable.ic_clue_close, ctx.getString(android.R.string.cancel), false);
        close.setOnClickListener(v -> cancelPanel());
        header.addView(close);

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(0xFFF2F4F7);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        t.setSingleLine(true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.setMarginStart(px(12));
        header.addView(t, tl);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, px(10), 0, px(24));
        list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        dialog = new Dialog(ctx, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnCancelListener(d -> {
            if (onCancel != null) onCancel.run();
        });
        dialog.setOnKeyListener((d, keyCode, event) -> {
            // B / Back closes the popover first
            if (popover != null && event.getAction() == KeyEvent.ACTION_UP
                    && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B)) {
                closePopover();
                return true;
            }
            return popover != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B);
        });

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(R.drawable.clue_qm_panel);
            w.setWindowAnimations(R.style.CluePanel_Animation);
            w.setGravity(Gravity.END | Gravity.FILL_VERTICAL);
            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(px(460), (int) (screenW * 0.46f)), ViewGroup.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.35f);
            // Keep the stream immersive while the panel is up
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    private void cancelPanel() {
        dialog.cancel();
    }

    public void setOnCancel(Runnable r) {
        onCancel = r;
    }

    /** A round header button (right side). */
    public void addHeaderButton(int iconRes, String description, Runnable action) {
        View b = roundButton(iconRes, description, false);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
        lp.setMarginStart(px(6));
        header.addView(b);
    }

    /**
     * The power button with its confirm popover: a title, a cancel entry and {@code actions}
     * (the last one is drawn as the destructive, red action).
     */
    public void setPower(String description, String confirmTitle, String cancelLabel, Item... actions) {
        View b = roundButton(R.drawable.ic_clue_power, description, true);
        ((LinearLayout.LayoutParams) b.getLayoutParams()).setMarginStart(px(6));
        b.setOnClickListener(v -> openPopover(confirmTitle, cancelLabel, actions));
        header.addView(b);
        powerButton = b;
    }

    /** A single-action card. */
    public void addAction(String title, String summary, Runnable action) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.clue_qm_card);
        card.setPadding(px(16), px(14), px(16), px(14));
        card.setMinimumHeight(px(52));
        card.setFocusable(true);
        card.setClickable(true);
        card.setStateListAnimator(android.animation.AnimatorInflater.loadStateListAnimator(ctx, R.animator.clue_press_subtle));
        card.addView(text(title, 15, 0xFFF2F4F7, "sans-serif-medium", 0));
        if (summary != null) {
            TextView s = text(summary, 13, 0xFF9AA3AF, "sans-serif", 0);
            s.setPadding(0, px(4), 0, 0);
            card.addView(s);
        }
        card.setOnClickListener(v -> action.run());
        list.addView(card, cardParams());
    }

    /** A collapsible section; its items are built on first expand. */
    public void addSection(String title, String summary, String chip, ItemSource source) {
        LinearLayout section = new LinearLayout(ctx);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setBackgroundResource(R.drawable.clue_qm_section);
        section.setPadding(px(4), px(4), px(4), px(4));

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundResource(R.drawable.clue_qm_row);
        head.setPadding(px(16), px(12), px(14), px(12));
        head.setFocusable(true);
        head.setClickable(true);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView tt = text(title.toUpperCase(java.util.Locale.ROOT), 12, 0xFF9AA3AF, "sans-serif-medium", 0);
        tt.setLetterSpacing(0.125f);
        titleRow.addView(tt);
        if (chip != null) {
            TextView c = text(chip, 12, 0xFF1A9FFF, "sans-serif-medium", R.drawable.clue_chip);
            c.setPadding(px(8), px(3), px(8), px(3));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.setMarginStart(px(10));
            titleRow.addView(c, cl);
        }
        texts.addView(titleRow);
        if (summary != null) {
            TextView s = text(summary, 13, 0xFF9AA3AF, "sans-serif", 0);
            s.setPadding(0, px(6), 0, 0);
            s.setSingleLine(true);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(s);
        }
        head.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        ImageView chevron = new ImageView(ctx);
        chevron.setImageResource(R.drawable.ic_clue_chevron_down);
        chevron.setColorFilter(0xFF9AA3AF);
        head.addView(chevron, new LinearLayout.LayoutParams(px(24), px(24)));
        section.addView(head);

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        section.addView(body);

        head.setOnClickListener(v -> {
            boolean expand = body.getVisibility() != View.VISIBLE;
            if (expand && body.getChildCount() == 0) {
                for (Item item : source.items()) {
                    body.addView(childRow(item));
                }
            }
            // DroidDeck turns the caret on an underdamped spring (0.6): a small overshoot
            chevron.animate().rotation(expand ? 180f : 0f).setDuration(260)
                    .setInterpolator(new OvershootInterpolator(1.1f)).start();
            if (expand) {
                body.setAlpha(0f);
                body.setTranslationY(-px(6));
                body.setVisibility(View.VISIBLE);
                body.animate().alpha(1f).translationY(0).setDuration(260)
                        .setInterpolator(AnimationUtils.loadInterpolator(ctx, R.interpolator.clue_ease)).start();
            } else {
                body.animate().cancel();
                body.setVisibility(View.GONE);
            }
        });
        list.addView(section, cardParams());
    }

    private View childRow(Item item) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        View rule = new View(ctx);
        rule.setBackgroundColor(0xFF262A31);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, px(1)));
        rl.setMarginStart(px(16));
        rl.setMarginEnd(px(16));
        wrap.addView(rule, rl);

        TextView row = text(item.label, 15, 0xFFF2F4F7, "sans-serif", R.drawable.clue_qm_row);
        row.setPadding(px(16), px(12), px(16), px(12));
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnClickListener(v -> {
            if (item.action != null) item.action.run();
        });
        wrap.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private void openPopover(String title, String cancelLabel, Item[] actions) {
        if (popover != null) {
            return;
        }
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.clue_popover);
        box.setPadding(px(18), px(16), px(12), px(12));
        box.setElevation(px(12));
        box.setClickable(true);
        TextView t = text(title, 16, 0xFFF2F4F7, "sans-serif-medium", 0);
        t.setPadding(0, 0, 0, px(12));
        box.addView(t);

        LinearLayout buttons = new LinearLayout(ctx);
        buttons.setGravity(Gravity.END);
        View first = popoverButton(cancelLabel, 0xFFF2F4F7, this::closePopover);
        buttons.addView(first);
        for (int i = 0; i < actions.length; i++) {
            Item a = actions[i];
            boolean last = i == actions.length - 1;
            buttons.addView(popoverButton(a.label, last ? 0xFFFF8A80 : 0xFFF2F4F7, a.action));
        }
        box.addView(buttons);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lp.topMargin = px(70);
        lp.rightMargin = px(16);
        root.addView(box, lp);
        popover = box;

        box.setPivotX(0);
        box.setAlpha(0f);
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.post(() -> {
            box.setPivotX(box.getWidth() - px(30));
            box.setPivotY(0);
            box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180)
                    .setInterpolator(AnimationUtils.loadInterpolator(ctx, R.interpolator.clue_ease)).start();
            first.requestFocus();
        });
    }

    private void closePopover() {
        if (popover == null) {
            return;
        }
        root.removeView(popover);
        popover = null;
        if (powerButton != null) {
            powerButton.requestFocus();
        }
    }

    private View popoverButton(String label, int color, Runnable action) {
        TextView b = text(label, 14, color, "sans-serif-medium", R.drawable.clue_text_button);
        b.setMinHeight(px(40));
        b.setGravity(Gravity.CENTER);
        b.setPadding(px(16), px(10), px(16), px(10));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(v -> {
            if (action != null) action.run();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(px(4));
        b.setLayoutParams(lp);
        return b;
    }

    private View roundButton(int iconRes, String description, boolean danger) {
        ImageButton b = new ImageButton(ctx);
        b.setImageResource(iconRes);
        b.setColorFilter(danger ? 0xFFFF8A80 : 0xFFF2F4F7);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(px(12), px(12), px(12), px(12));
        b.setBackgroundResource(danger ? R.drawable.clue_round_button_danger : R.drawable.clue_round_button);
        b.setContentDescription(description);
        b.setStateListAnimator(android.animation.AnimatorInflater.loadStateListAnimator(ctx, R.animator.clue_press));
        b.setLayoutParams(new LinearLayout.LayoutParams(px(44), px(44)));
        return b;
    }

    private TextView text(String s, int sp, int color, String family, int bg) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(family, Typeface.NORMAL));
        if (bg != 0) t.setBackgroundResource(bg);
        return t;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(8);
        return lp;
    }

    private int px(float dps) {
        return Math.round(dps * dp);
    }

    public void show() {
        dialog.show();
        // First card gets the controller focus
        if (list.getChildCount() > 0) {
            View first = list.getChildAt(0);
            if (!first.isFocusable() && first instanceof ViewGroup) {
                first = ((ViewGroup) first).getChildAt(0);
            }
            first.requestFocus();
        }
    }

    public Dialog dialog() {
        return dialog;
    }

    /** Collects the items of a section into a list (helper for callers). */
    public static List<Item> items() {
        return new ArrayList<>();
    }
}
