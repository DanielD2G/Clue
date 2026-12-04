package com.clue.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;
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
import java.util.Locale;

/**
 * In-stream quick menu in DroidDeck's layout: a sheet that slides in from the right with
 * <ul>
 *   <li>a header row: round close button on the left, round buttons on the right and the power
 *   button with a coral ring, which opens a "Stop session?" popover anchored under it;</li>
 *   <li>a tab row of icon tabs between LB and RB key caps (L1/R1 or a tap on the caps switch
 *   tabs);</li>
 *   <li>the selected tab's collapsible cards: uppercase title, optional chip, a summary line and a
 *   rotating chevron;</li>
 *   <li>up to two big bordered buttons at the bottom.</li>
 * </ul>
 * Only the presentation lives here; the actions are the Artemis menu entries built by GameMenu.
 * Views are built once when the panel is created; nothing runs while streaming unless it is open.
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

    /** Builds the items of a card the first time it is expanded. */
    public interface ItemSource {
        List<Item> items();
    }

    private static final int TEXT = 0xFFF2F4F7;
    private static final int DIM = 0xFF9AA3AF;
    private static final int ACCENT = 0xFF1A9FFF;
    private static final int CORAL = 0xFFFF8A80;
    private static final int LINE = 0xFF262A31;

    private static final class Tab {
        final ImageButton button;
        final LinearLayout page;

        Tab(ImageButton button, LinearLayout page) {
            this.button = button;
            this.page = page;
        }
    }

    private final Context ctx;
    private final float dp;
    private final Interpolator ease;
    private final Dialog dialog;
    private final FrameLayout root;
    private final LinearLayout column;
    private final LinearLayout header;
    private final LinearLayout tabRow;
    private final LinearLayout tabStrip;
    private final ScrollView scroll;
    private final FrameLayout pageHolder;
    private final LinearLayout bottomBar;
    private final List<Tab> tabs = new ArrayList<>();
    private int selected = -1;
    private View popover;
    private View powerButton;
    private Runnable onCancel;

    public QuickMenuPanel(Context context, String title) {
        ctx = context;
        dp = context.getResources().getDisplayMetrics().density;
        ease = AnimationUtils.loadInterpolator(ctx, R.interpolator.clue_ease);

        root = new FrameLayout(ctx);
        column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(16), px(16), px(16), 0);
        root.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Header: round close on the left, round buttons on the right (DroidDeck shows no title)
        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        column.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(52)));

        View close = roundButton(R.drawable.ic_clue_close, ctx.getString(android.R.string.cancel), false);
        close.setOnClickListener(v -> dialog().cancel());
        header.addView(close);
        header.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1));

        // Tab row: LB, the icon tabs, RB. Hidden until a tab is added.
        tabRow = new LinearLayout(ctx);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);
        tabRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams trl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(44));
        trl.topMargin = px(14);
        column.addView(tabRow, trl);

        tabRow.addView(keyCap("LB", ctx.getString(R.string.clue_qm_prev_tab), -1));
        tabStrip = new LinearLayout(ctx);
        tabStrip.setOrientation(LinearLayout.HORIZONTAL);
        tabStrip.setGravity(Gravity.CENTER);
        tabRow.addView(tabStrip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        tabRow.addView(keyCap("RB", ctx.getString(R.string.clue_qm_next_tab), 1));

        scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, px(14), 0, px(16));
        pageHolder = new FrameLayout(ctx);
        scroll.addView(pageHolder, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        bottomBar = new LinearLayout(ctx);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setPadding(0, px(4), 0, px(16));
        bottomBar.setVisibility(View.GONE);
        column.addView(bottomBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        dialog = new Dialog(ctx, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        dialog.setTitle(title);
        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnCancelListener(d -> {
            if (onCancel != null) onCancel.run();
        });
        dialog.setOnKeyListener((d, keyCode, event) -> {
            boolean back = keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B;
            if (popover != null) {
                // B / Back closes the popover first
                if (back && event.getAction() == KeyEvent.ACTION_UP) {
                    closePopover();
                }
                return back;
            }
            // L1 / R1 switch tabs
            if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_BUTTON_R1) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    stepTab(keyCode == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1);
                }
                return !tabs.isEmpty();
            }
            return false;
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

    public void setOnCancel(Runnable r) {
        onCancel = r;
    }

    /** A round header button (right side, before the power button). */
    public void addHeaderButton(int iconRes, String description, Runnable action) {
        View b = roundButton(iconRes, description, false);
        b.setOnClickListener(v -> action.run());
        ((LinearLayout.LayoutParams) b.getLayoutParams()).setMarginStart(px(8));
        header.addView(b);
    }

    /**
     * The power button with its confirm popover: a title, a cancel entry and {@code actions}
     * (the last one is drawn as the destructive, coral action).
     */
    public void setPower(String description, String confirmTitle, String cancelLabel, Item... actions) {
        View b = roundButton(R.drawable.ic_clue_power, description, true);
        ((LinearLayout.LayoutParams) b.getLayoutParams()).setMarginStart(px(8));
        b.setOnClickListener(v -> openPopover(confirmTitle, cancelLabel, actions));
        header.addView(b);
        powerButton = b;
    }

    /** Adds an icon tab and returns its index. The first tab added is selected. */
    public int addTab(int iconRes, String label) {
        ImageButton b = new ImageButton(ctx);
        b.setImageResource(iconRes);
        b.setColorFilter(DIM);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(px(10), px(8), px(10), px(8));
        b.setBackgroundResource(R.drawable.clue_qm_tab);
        b.setContentDescription(label);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b.setTooltipText(label);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(44), px(40));
        lp.setMarginStart(px(2));
        lp.setMarginEnd(px(2));
        tabStrip.addView(b, lp);

        LinearLayout page = new LinearLayout(ctx);
        page.setOrientation(LinearLayout.VERTICAL);
        int index = tabs.size();
        tabs.add(new Tab(b, page));
        b.setOnClickListener(v -> selectTab(index, true));
        tabRow.setVisibility(View.VISIBLE);
        if (selected < 0) {
            selectTab(index, false);
        }
        return index;
    }

    /** Selects a tab, moving the controller focus to its icon. */
    public void selectTab(int index) {
        selectTab(index, true);
        if (index >= 0 && index < tabs.size()) {
            tabs.get(index).button.requestFocus();
        }
    }

    /**
     * A collapsible card in {@code tab}. Its rows are built on first expand. A null
     * {@code source} makes a static card: just the title, chip and summary.
     */
    public void addCard(int tab, String title, String summary, String chip, ItemSource source) {
        addCard(tab, title, summary, chip, source, false);
    }

    public void addCard(int tab, String title, String summary, String chip, ItemSource source, boolean expanded) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.clue_qm_section);

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(18), px(16), px(16), px(16));
        head.setMinimumHeight(px(60));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView tt = text(title.toUpperCase(Locale.ROOT), 15, DIM, "sans-serif-medium", 0);
        tt.setLetterSpacing(0.15f);
        tt.setSingleLine(true);
        tt.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(tt, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        if (chip != null) {
            TextView c = text(chip, 13, ACCENT, "sans-serif-medium", R.drawable.clue_chip);
            c.setSingleLine(true);
            c.setPadding(px(8), px(4), px(8), px(4));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.setMarginStart(px(10));
            titleRow.addView(c, cl);
        }
        texts.addView(titleRow);
        if (summary != null) {
            TextView s = text(summary, 15, DIM, "sans-serif", 0);
            s.setAlpha(0.85f);
            s.setPadding(0, px(8), 0, 0);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(s);
        }
        head.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        if (source != null) {
            head.setBackgroundResource(R.drawable.clue_qm_card_head);
            head.setFocusable(true);
            head.setClickable(true);

            ImageView chevron = new ImageView(ctx);
            chevron.setImageResource(R.drawable.ic_clue_chevron_down);
            chevron.setColorFilter(DIM);
            LinearLayout.LayoutParams chl = new LinearLayout.LayoutParams(px(24), px(24));
            chl.setMarginStart(px(8));
            head.addView(chevron, chl);

            LinearLayout body = new LinearLayout(ctx);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(px(4), 0, px(4), px(6));
            body.setVisibility(View.GONE);
            card.addView(body);

            if (expanded) {
                fill(body, source);
                body.setVisibility(View.VISIBLE);
                chevron.setRotation(180f);
            }

            head.setOnClickListener(v -> {
                boolean expand = body.getVisibility() != View.VISIBLE;
                if (expand && body.getChildCount() == 0) {
                    fill(body, source);
                }
                // DroidDeck turns the caret on an underdamped spring (0.6): a small overshoot
                chevron.animate().rotation(expand ? 180f : 0f).setDuration(260)
                        .setInterpolator(new OvershootInterpolator(1.1f)).start();
                if (expand) {
                    body.setAlpha(0f);
                    body.setTranslationY(-px(6));
                    body.setVisibility(View.VISIBLE);
                    body.animate().alpha(1f).translationY(0).setDuration(260).setInterpolator(ease).start();
                } else {
                    body.animate().cancel();
                    body.setVisibility(View.GONE);
                }
            });
        }

        LinearLayout page = tabs.get(tab).page;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = page.getChildCount() == 0 ? 0 : px(10);
        page.addView(card, lp);
    }

    /** A big bordered button at the bottom of the panel (two fit side by side). */
    public void addBottomButton(String label, Runnable action) {
        TextView b = text(label, 16, ACCENT, "sans-serif-medium", R.drawable.clue_qm_big_button);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setPadding(px(12), 0, px(12), 0);
        b.setFocusable(true);
        b.setClickable(true);
        b.setStateListAnimator(android.animation.AnimatorInflater.loadStateListAnimator(ctx, R.animator.clue_press_subtle));
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(64), 1);
        if (bottomBar.getChildCount() > 0) {
            lp.setMarginStart(px(12));
        }
        bottomBar.addView(b, lp);
        bottomBar.setVisibility(View.VISIBLE);
    }

    private void fill(LinearLayout body, ItemSource source) {
        for (Item item : source.items()) {
            body.addView(childRow(item));
        }
    }

    private void stepTab(int dir) {
        int n = tabs.size();
        if (n == 0) {
            return;
        }
        selectTab(((selected + dir) % n + n) % n);
    }

    private void selectTab(int index, boolean animate) {
        if (index < 0 || index >= tabs.size() || index == selected) {
            return;
        }
        int dir = index > selected ? 1 : -1;
        if (selected >= 0) {
            Tab old = tabs.get(selected);
            old.button.setSelected(false);
            old.button.setColorFilter(DIM);
            old.page.animate().cancel();
            pageHolder.removeView(old.page);
        }
        selected = index;
        Tab t = tabs.get(index);
        t.button.setSelected(true);
        t.button.setColorFilter(ACCENT);
        t.page.setAlpha(1f);
        t.page.setTranslationX(0f);
        pageHolder.addView(t.page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.scrollTo(0, 0);
        if (animate) {
            t.page.setAlpha(0f);
            t.page.setTranslationX(dir * px(16));
            t.page.animate().alpha(1f).translationX(0f).setDuration(200).setInterpolator(ease).start();
        }
    }

    private View keyCap(String label, String description, int dir) {
        TextView b = text(label, 14, DIM, "sans-serif", R.drawable.clue_qm_keycap);
        b.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setContentDescription(description);
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(v -> stepTab(dir));
        b.setLayoutParams(new LinearLayout.LayoutParams(px(40), px(34)));
        return b;
    }

    private View childRow(Item item) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        View rule = new View(ctx);
        rule.setBackgroundColor(LINE);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, px(1)));
        rl.setMarginStart(px(14));
        rl.setMarginEnd(px(14));
        wrap.addView(rule, rl);

        TextView row = text(item.label, 16, TEXT, "sans-serif", R.drawable.clue_qm_row);
        row.setPadding(px(14), px(13), px(14), px(13));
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
        box.setPadding(px(22), px(18), px(12), px(12));
        box.setMinimumWidth(px(280));
        box.setElevation(px(12));
        box.setClickable(true);
        TextView t = text(title, 20, TEXT, "sans-serif", 0);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        t.setPadding(0, 0, px(10), px(16));
        box.addView(t);

        LinearLayout buttons = new LinearLayout(ctx);
        buttons.setGravity(Gravity.END);
        View first = popoverButton(cancelLabel, TEXT, this::closePopover);
        buttons.addView(first);
        for (int i = 0; i < actions.length; i++) {
            Item a = actions[i];
            boolean last = i == actions.length - 1;
            buttons.addView(popoverButton(a.label, last ? CORAL : TEXT, a.action));
        }
        box.addView(buttons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lp.topMargin = px(72);
        lp.rightMargin = px(16);
        lp.leftMargin = px(16);
        // Only the popover takes the controller focus while it is open
        column.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        root.addView(box, lp);
        popover = box;

        box.setAlpha(0f);
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.post(() -> {
            box.setPivotX(box.getWidth() - px(22));
            box.setPivotY(0);
            box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(ease).start();
            first.requestFocus();
        });
    }

    private void closePopover() {
        if (popover == null) {
            return;
        }
        root.removeView(popover);
        popover = null;
        column.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (powerButton != null) {
            powerButton.requestFocus();
        }
    }

    private View popoverButton(String label, int color, Runnable action) {
        TextView b = text(label, 16, color, "sans-serif-medium", R.drawable.clue_text_button);
        b.setMinHeight(px(44));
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
        b.setColorFilter(danger ? CORAL : TEXT);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(px(12), px(12), px(12), px(12));
        b.setBackgroundResource(danger ? R.drawable.clue_round_button_danger : R.drawable.clue_round_button);
        b.setContentDescription(description);
        b.setStateListAnimator(android.animation.AnimatorInflater.loadStateListAnimator(ctx, R.animator.clue_press));
        b.setLayoutParams(new LinearLayout.LayoutParams(px(46), px(46)));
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

    private int px(float dps) {
        return Math.round(dps * dp);
    }

    public void show() {
        dialog.show();
        // The first card of the selected tab gets the controller focus, else the tab itself
        if (selected < 0) {
            return;
        }
        Tab t = tabs.get(selected);
        for (int i = 0; i < t.page.getChildCount(); i++) {
            View head = ((ViewGroup) t.page.getChildAt(i)).getChildAt(0);
            if (head.isFocusable()) {
                head.requestFocus();
                return;
            }
        }
        t.button.requestFocus();
    }

    public Dialog dialog() {
        return dialog;
    }

    /** Collects the items of a card into a list (helper for callers). */
    public static List<Item> items() {
        return new ArrayList<>();
    }
}
