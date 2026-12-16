package com.clue.ui;

import android.animation.AnimatorInflater;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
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
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.limelight.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * In-stream quick menu, as design/mockups/stream.html draws it: a card that floats over the stream
 * 16dp from the top, right and bottom edges (not a sheet glued to the edge), with
 * <ul>
 *   <li>a header saying what is streaming (art tile, title, a live line) and a round close button;</li>
 *   <li>text tabs in a capsule between LB and RB key caps, with the gliding pill ({@link GlidePill});
 *   the tab follows the controller focus, and LB/RB step through them;</li>
 *   <li>the tab's content: a 2-column grid of tiles (on = accent tint, opens something = chevron),
 *   rows grouped in cards (value, switch, chip or action), or key chips;</li>
 *   <li>a footer: Return to stream (primary), Disconnect and Quit (coral).</li>
 * </ul>
 * Motion (mockup timings): the stream dims in 240 ms; the card fades in 160 ms while it comes in
 * from 28dp to the right and scales from 0.985 on an overshooting curve (0.2, 1.25, 0.35, 1) over
 * 420 ms, and leaves the same way in 380 ms; tab pages slide 12dp and fade in 220 ms; tiles, rows
 * and buttons fade their focus ring in 160 ms and lift (clue_press animators).
 *
 * Only the presentation lives here; GameMenu decides the entries. Views are built when the menu
 * opens; nothing runs while streaming unless it is open.
 */
public final class QuickMenuPanel {
    /** The header's second line, read when the menu opens and then once a second. */
    public interface Ticker {
        String line();
    }

    /** Called with the index of the chosen entry of a step-out choice list. */
    public interface OnChoice {
        void chosen(int index);
    }

    private static final long OPEN_MS = 420, CLOSE_MS = 380, CARD_FADE_IN_MS = 160, CARD_FADE_OUT_MS = 180, DIM_MS = 240;

    private final Activity activity;
    private final float dp;
    private final Interpolator ease, overshoot = new PathInterpolator(0.2f, 1.25f, 0.35f, 1f);
    private final int accent, accentDark, focusA, focusB, ink, danger, text, dim, icon;

    private final Dialog dialog;
    private final FrameLayout root;
    private final View dimView;
    private final LinearLayout card;
    private final LinearLayout header;
    private final ImageView art;
    private final TextView title, subtitle;
    private final View close;
    private final LinearLayout tabRow;
    private final FrameLayout strip;
    private final LinearLayout tabLine;
    private final GlidePill pill;
    private final ScrollView scroll;
    private final FrameLayout pageHolder;
    private final LinearLayout footer;

    private final List<TextView> tabViews = new ArrayList<>();
    private final List<LinearLayout> pages = new ArrayList<>();
    private final List<Page> pageState = new ArrayList<>();
    private int selected = -1;
    private Ticker ticker;
    private Runnable onClosed;
    private final CloseGate gate = new CloseGate(); // what runs once the closing card is out
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (ticker != null) {
                setSubtitle(ticker.line());
            }
            handler.postDelayed(this, 1000);
        }
    };

    // What is being added to a page: the open tile row (2 per row) and the open card of rows
    private static final class Page {
        LinearLayout tileRow;
        RowCard rowCard;
        boolean afterSection;
        final List<View> firstLine = new ArrayList<>();
        int itemCount;
    }

    public QuickMenuPanel(Activity activity) {
        this.activity = activity;
        Context ctx = activity;
        dp = ctx.getResources().getDisplayMetrics().density;
        ease = AnimationUtils.loadInterpolator(ctx, R.interpolator.clue_ease);
        accent = ctx.getColor(R.color.clue_accent);
        accentDark = ctx.getColor(R.color.clue_accent_dark);
        focusA = ctx.getColor(R.color.clue_accent_focus_a);
        focusB = ctx.getColor(R.color.clue_accent_focus_b);
        ink = ctx.getColor(R.color.clue_ink);
        danger = ctx.getColor(R.color.clue_danger);
        text = ctx.getColor(R.color.clue_launcher_text);
        dim = ctx.getColor(R.color.clue_launcher_text_dim);
        icon = 0xFFC9CED6;

        root = new FrameLayout(ctx);
        // The stream dims behind the card (rgba(4,5,7,.42)); a tap there closes the menu
        dimView = new View(ctx);
        dimView.setBackgroundColor(0x6B040507);
        dimView.setOnClickListener(v -> close(null));
        root.addView(dimView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(16), px(16), px(16), px(14));
        card.setClipToPadding(false); // edge buttons lift past the padding line when focused; the scroll clips itself
        card.setClickable(true); // taps inside the card don't reach the dim
        GradientDrawable cardBg = shape(0xF2101215, 22, 1, 0x14FFFFFF);
        card.setBackground(cardBg);
        card.setElevation(px(20));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(px(404), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        cl.topMargin = px(16);
        cl.bottomMargin = px(16);
        cl.rightMargin = px(16);
        root.addView(card, cl);

        // Header: art tile, title and live line, round close
        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(px(2), 0, px(2), 0);
        card.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        art = new ImageView(ctx);
        art.setScaleType(ImageView.ScaleType.CENTER);
        art.setClipToOutline(true);
        header.addView(art, new LinearLayout.LayoutParams(px(52), px(52)));
        LinearLayout titles = new LinearLayout(ctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.setMarginStart(px(12));
        tl.setMarginEnd(px(12));
        header.addView(titles, tl);
        title = label("", 20, text, true);
        titles.addView(title);
        subtitle = label("", 13, dim, false);
        subtitle.setFontFeatureSettings("tnum");
        subtitle.setPadding(0, px(3), 0, 0);
        subtitle.setGravity(Gravity.CENTER_VERTICAL);
        titles.addView(subtitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(21)));
        close = roundClose();
        header.addView(close, new LinearLayout.LayoutParams(px(40), px(40)));

        // Tabs: LB cap, the capsule with the pill and the tabs, RB cap
        tabRow = new LinearLayout(ctx);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(44));
        trl.topMargin = px(14);
        card.addView(tabRow, trl);
        tabRow.addView(keyCap("LB", ctx.getString(R.string.clue_qm_prev_tab), -1), new LinearLayout.LayoutParams(px(34), px(26)));
        strip = new FrameLayout(ctx);
        strip.setPadding(px(4), px(4), px(4), px(4));
        strip.setBackground(shape(0x0AFFFFFF, 22, 1, 0x0FFFFFFF));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, px(44), 1);
        sl.setMarginStart(px(6));
        sl.setMarginEnd(px(6));
        tabRow.addView(strip, sl);
        tabLine = new LinearLayout(ctx);
        tabLine.setOrientation(LinearLayout.HORIZONTAL);
        pill = new GlidePill(ctx, GlidePill.X, withAlpha(accent, 0.14f), withAlpha(accent, 0.35f), Math.max(1, dp), px(18));
        // The pill and the tabs share the padded frame, so tab lefts are in the pill's coordinates
        FrameLayout inner = new FrameLayout(ctx);
        inner.addView(pill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        inner.addView(tabLine, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        strip.addView(inner, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tabRow.addView(keyCap("RB", ctx.getString(R.string.clue_qm_next_tab), 1), new LinearLayout.LayoutParams(px(34), px(26)));

        // Body: the selected page, scrolling when it is taller, fading out at the bottom
        scroll = new BottomFadeScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(px(18));
        scroll.setClipToPadding(false);
        scroll.setPadding(px(8), px(4), px(8), px(12)); // room for a lifted full-width tile; the margins below keep the page aligned
        pageHolder = new FrameLayout(ctx);
        pageHolder.setClipChildren(false); // lifted tiles may use the scroll padding; the scroll still clips
        scroll.addView(pageHolder, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        bl.topMargin = px(10);
        bl.leftMargin = -px(6);
        bl.rightMargin = -px(6);
        card.addView(scroll, bl);

        footer = new LinearLayout(ctx);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setClipChildren(false);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.topMargin = px(12);
        card.addView(footer, fl);

        dialog = new Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen);
        dialog.setContentView(root);
        FocusRoom.install(root);
        dialog.setCancelable(true);
        dialog.setOnKeyListener((d, keyCode, event) -> onKey(keyCode, event));
        dialog.setOnDismissListener(d -> {
            handler.removeCallbacks(tick);
            if (onClosed != null) onClosed.run();
        });

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            w.setWindowAnimations(0); // the card animates itself
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            // Keep the stream immersive while the menu is up
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                w.getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
        }
    }

    // ---------- header and footer ----------

    /** Art tile background and icon, title, and the live second line. */
    public void setHeader(Drawable artBackground, int iconRes, String titleText, Ticker line) {
        art.setBackground(artBackground);
        if (iconRes != 0) {
            art.setImageResource(iconRes);
            art.setColorFilter(0xFFFFFFFF);
        }
        title.setText(titleText);
        ticker = line;
        if (line != null) setSubtitle(line.line());
    }

    // Roboto runs wider than the mockups' font: the line shrinks (down to 11sp) rather than lose
    // the session clock at its end
    private void setSubtitle(String s) {
        subtitle.setText(s);
        int avail = subtitle.getWidth() - subtitle.getPaddingLeft() - subtitle.getPaddingRight();
        if (avail <= 0) {
            subtitle.post(() -> {
                if (subtitle.getWidth() > 0) setSubtitle(s);
            });
            return;
        }
        float sp = activity.getResources().getDisplayMetrics().scaledDensity;
        Paint p = new Paint(subtitle.getPaint());
        p.setTextSize(13 * sp);
        float w = p.measureText(s);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, w > avail ? Math.max(11f, 13f * avail / w) : 13f);
    }

    /** The art tile's gradient (135 degrees, 13dp corners, a light hairline), for the caller. */
    public Drawable artGradient(int from, int to) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        g.setCornerRadius(px(13));
        g.setStroke(Math.max(1, Math.round(dp)), 0x1FFFFFFF);
        return g;
    }

    public void setFooter(String returnLabel, Runnable onReturn, String disconnectLabel, Runnable onDisconnect,
                          String quitLabel, Runnable onQuit) {
        footer.removeAllViews();
        LinearLayout ret = footerButton(returnLabel, R.drawable.clue_ic_play, 0);
        ret.setOnClickListener(v -> close(onReturn));
        footer.addView(ret, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(60)));
        LinearLayout pair = new LinearLayout(activity);
        pair.setOrientation(LinearLayout.HORIZONTAL);
        pair.setClipChildren(false); // a focused button lifts 2% past the row
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(48));
        pl.topMargin = px(7); // 10dp gap minus the primary button's 3dp ring inset
        footer.addView(pair, pl);
        LinearLayout disc = footerButton(disconnectLabel, R.drawable.clue_ic_logout, 1);
        disc.setOnClickListener(v -> onDisconnect.run());
        pair.addView(disc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        LinearLayout quit = footerButton(quitLabel, R.drawable.clue_ic_power, 2);
        quit.setOnClickListener(v -> onQuit.run());
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        ql.setMarginStart(px(10));
        pair.addView(quit, ql);
        disc.setNextFocusDownId(disc.getId());
        quit.setNextFocusDownId(quit.getId());
    }

    // ---------- tabs ----------

    /** Adds a text tab and returns its index. The first tab is selected. */
    public int addTab(String label) {
        final int index = tabViews.size();
        TextView t = label(label, 14, dim, false);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setId(View.generateViewId());
        t.setFocusable(true);
        t.setClickable(true);
        StateListDrawable ring = new StateListDrawable();
        ring.setEnterFadeDuration(160);
        ring.setExitFadeDuration(160);
        ring.addState(new int[]{android.R.attr.state_focused}, shape(0, 18, 2, accent));
        ring.addState(new int[0], shape(0, 18, 0, 0));
        t.setBackground(ring);
        t.setOnClickListener(v -> {
            selectTab(index, true);
            focusFirst();
        });
        t.setOnFocusChangeListener((v, has) -> {
            if (has) selectTab(index, true);
            tint(t, index == selected, has);
        });
        t.setNextFocusUpId(close.getId());
        tabLine.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        tabViews.add(t);

        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        pages.add(page);
        pageState.add(new Page());
        if (selected < 0) {
            selectTab(index, false);
        }
        return index;
    }

    public void selectTab(int index, boolean animate) {
        if (index < 0 || index >= pages.size() || index == selected) {
            return;
        }
        int dir = index > selected ? 1 : -1;
        TextView from = selected >= 0 ? tabViews.get(selected) : null;
        if (selected >= 0) {
            LinearLayout old = pages.get(selected);
            old.animate().cancel();
            pageHolder.removeView(old);
        }
        selected = index;
        for (int i = 0; i < tabViews.size(); i++) {
            tint(tabViews.get(i), i == selected, tabViews.get(i).isFocused());
        }
        TextView to = tabViews.get(index);
        if (animate && from != null) pill.glideTo(from, to);
        else pill.snapTo(to);
        close.setNextFocusDownId(to.getId());
        LinearLayout page = pages.get(index);
        page.setAlpha(1f);
        page.setTranslationX(0f);
        pageHolder.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.scrollTo(0, 0);
        updateDefaultFocus();
        wireFirstLine();
        if (animate) {
            page.setAlpha(0f);
            page.setTranslationX(dir * 12 * dp);
            page.animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(ease).start();
        }
    }

    // The selected page's first line goes up to its tab. Again in show(): the first tab is
    // selected before its entries exist
    private void wireFirstLine() {
        if (selected < 0) return;
        int up = tabViews.get(selected).getId();
        for (View v : pageState.get(selected).firstLine) {
            v.setNextFocusUpId(up);
        }
    }

    private void tint(TextView t, boolean current, boolean focused) {
        int to = current ? accent : focused ? text : dim;
        Object running = t.getTag(R.id.clue_qm_tint);
        if (running instanceof android.animation.ValueAnimator) ((android.animation.ValueAnimator) running).cancel();
        int fromColor = t.getCurrentTextColor();
        if (fromColor == to) return;
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofArgb(fromColor, to);
        a.setDuration(200);
        a.addUpdateListener(v -> t.setTextColor((int) v.getAnimatedValue()));
        t.setTag(R.id.clue_qm_tint, a);
        a.start();
    }

    private void stepTab(int d, boolean fromKeys) {
        int n = tabViews.size();
        if (n == 0) return;
        int next = ((selected + d) % n + n) % n;
        selectTab(next, true);
        if (fromKeys) tabViews.get(next).requestFocusFromTouch();
        else tabViews.get(next).requestFocus();
    }

    /** Focuses the first entry of the selected page (or the tab when the page is empty). */
    // Leaving touch mode with the D-pad focuses the window's default view: make that the selected
    // page's first entry, not the header's close button
    private View defaultFocus;

    private void updateDefaultFocus() {
        if (selected < 0) return;
        View first = firstFocusable(pages.get(selected));
        if (first == null) first = tabViews.get(selected);
        if (defaultFocus != null && defaultFocus != first) defaultFocus.setFocusedByDefault(false);
        first.setFocusedByDefault(true);
        defaultFocus = first;
    }

    /** Like {@link #focusFirst} for controller and keyboard input: it leaves touch mode, so the focus ring shows. */
    private void focusFirstFromKeys() {
        if (selected < 0) return;
        View first = firstFocusable(pages.get(selected));
        (first != null ? first : tabViews.get(selected)).requestFocusFromTouch();
    }

    public void focusFirst() {
        if (selected < 0) return;
        View first = firstFocusable(pages.get(selected));
        if (first != null) first.requestFocus();
        else tabViews.get(selected).requestFocus();
    }

    private static View firstFocusable(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE) continue;
            if (c.isFocusable()) return c;
            if (c instanceof ViewGroup) {
                View f = firstFocusable((ViewGroup) c);
                if (f != null) return f;
            }
        }
        return null;
    }

    // ---------- tiles ----------

    /** A Quick tile. Update it later with {@link Tile#set}. */
    public final class Tile {
        final LinearLayout view;
        final ImageView ic;
        final TextView state;
        boolean on;

        Tile(LinearLayout view, ImageView ic, TextView state) {
            this.view = view;
            this.ic = ic;
            this.state = state;
        }

        public View view() {
            return view;
        }

        public void set(String stateText, boolean isOn) {
            on = isOn;
            state.setText(stateText);
            state.setVisibility(TextUtils.isEmpty(stateText) ? View.GONE : View.VISIBLE);
            state.setTextColor(isOn ? accent : dim);
            ic.setColorFilter(isOn ? accent : icon);
            view.setBackground(tileBackground(isOn));
        }
    }

    public Tile addTile(int tab, int iconRes, String labelText, String stateText, boolean on, boolean chevron, View.OnClickListener click) {
        Page p = pageState.get(tab);
        LinearLayout page = pages.get(tab);
        p.rowCard = null;
        if (p.tileRow == null || p.tileRow.getChildCount() >= 2) {
            p.tileRow = new LinearLayout(activity);
            p.tileRow.setOrientation(LinearLayout.HORIZONTAL);
            p.tileRow.setClipChildren(false); // a focused tile lifts 2% past the row
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(68));
            rl.topMargin = page.getChildCount() == 0 ? 0 : px(10);
            page.addView(p.tileRow, rl);
        }
        LinearLayout t = new LinearLayout(activity);
        t.setOrientation(LinearLayout.HORIZONTAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(px(14), 0, px(12), 0);
        t.setFocusable(true);
        t.setClickable(true);
        t.setId(View.generateViewId());
        t.setStateListAnimator(AnimatorInflater.loadStateListAnimator(activity, R.animator.clue_press));
        ImageView ic = new ImageView(activity);
        ic.setImageResource(iconRes);
        t.addView(ic, new LinearLayout.LayoutParams(px(22), px(22)));
        LinearLayout tx = new LinearLayout(activity);
        tx.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams txl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        txl.setMarginStart(px(12));
        t.addView(tx, txl);
        TextView l = label(labelText, 15, text, false);
        l.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tx.addView(l);
        TextView st = label("", 12, dim, false);
        st.setPadding(0, px(2), 0, 0);
        tx.addView(st);
        if (chevron) {
            ImageView ch = new ImageView(activity);
            ch.setImageResource(R.drawable.clue_ic_chevron_right);
            ch.setColorFilter(dim);
            LinearLayout.LayoutParams chl = new LinearLayout.LayoutParams(px(18), px(18));
            chl.setMarginStart(px(6));
            t.addView(ch, chl);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        if (p.tileRow.getChildCount() == 1) lp.setMarginStart(px(10));
        p.tileRow.addView(t, lp);
        Tile tile = new Tile(t, ic, st);
        tile.set(stateText, on);
        t.setOnClickListener(click);
        noteItem(p, t, p.tileRow.getChildCount() == 1 ? p.itemCount < 1 : p.itemCount < 2);
        return tile;
    }

    private Drawable tileBackground(boolean on) {
        StateListDrawable s = new StateListDrawable();
        s.setEnterFadeDuration(160);
        s.setExitFadeDuration(160);
        int fill = on ? withAlpha(accent, 0.13f) : 0x0AFFFFFF;
        int fillFocused = on ? withAlpha(accent, 0.18f) : 0x12FFFFFF;
        int line = on ? withAlpha(accent, 0.45f) : 0x12FFFFFF;
        s.addState(new int[]{android.R.attr.state_focused}, shape(fillFocused, 14, 2, accent));
        s.addState(new int[0], shape(fill, 14, 1, line));
        return s;
    }

    // ---------- rows ----------

    /** A row in a card. Update its control with {@link #setValue} or {@link #setSwitch}. */
    public final class Row {
        final LinearLayout view;
        TextView value;
        ClueSwitchView sw;

        Row(LinearLayout view) {
            this.view = view;
        }

        public View view() {
            return view;
        }

        /** The value pill (a choice row): the anchor a choice list steps out of. */
        public View anchor() {
            return value != null ? value : view;
        }

        public void setValue(String v) {
            if (value != null) value.setText(v);
        }

        public void setSwitch(boolean on) {
            if (sw != null) sw.setOn(on, true);
        }
    }

    /** Starts a new group of rows under an uppercase label. */
    public void addSection(int tab, String labelText) {
        Page p = pageState.get(tab);
        LinearLayout page = pages.get(tab);
        p.tileRow = null;
        p.rowCard = null;
        TextView l = label(labelText.toUpperCase(Locale.ROOT), 12, dim, true);
        l.setLetterSpacing(0.18f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = page.getChildCount() == 0 ? px(2) : px(16);
        lp.bottomMargin = px(8);
        lp.setMarginStart(px(6));
        page.addView(l, lp);
    }

    public Row addValueRow(int tab, String titleText, String sub, String value, View.OnClickListener click) {
        Row r = row(tab, titleText, sub, click);
        TextView v = label(value, 14, dim, false);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(px(12), 0, px(6), 0);
        v.setCompoundDrawablePadding(px(2));
        Drawable chev = activity.getDrawable(R.drawable.clue_ic_chevron_right).mutate();
        chev.setBounds(0, 0, px(18), px(18));
        v.setCompoundDrawablesRelative(null, null, chev, null);
        v.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(dim));
        v.setDuplicateParentStateEnabled(true);
        v.setMaxWidth(px(200));
        // The pill lights up with the row's focus (mockups' .set-val): text to white, a faint fill
        StateListDrawable pillBg = new StateListDrawable();
        pillBg.setEnterFadeDuration(160);
        pillBg.setExitFadeDuration(160);
        pillBg.addState(new int[]{android.R.attr.state_focused}, shape(0x0FFFFFFF, 10, 0, 0));
        pillBg.addState(new int[0], shape(0, 10, 0, 0));
        v.setBackground(pillBg);
        android.content.res.ColorStateList tc = new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {}}, new int[]{text, dim});
        v.setTextColor(tc);
        v.setCompoundDrawableTintList(tc);
        r.view.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(32)));
        r.value = v;
        return r;
    }

    public Row addSwitchRow(int tab, String titleText, String sub, boolean on, View.OnClickListener click) {
        Row r = row(tab, titleText, sub, click);
        ClueSwitchView s = new ClueSwitchView(activity);
        s.setOn(on, false);
        s.setScaleX(0.9f);
        s.setScaleY(0.9f);
        s.setPivotX(px(52));
        s.setPivotY(px(15));
        r.view.addView(s);
        r.sw = s;
        return r;
    }

    public Row addChipRow(int tab, String titleText, String sub, String chip, View.OnClickListener click) {
        Row r = row(tab, titleText, sub, click);
        TextView c = label(chip, 11, text, false);
        c.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        c.setGravity(Gravity.CENTER);
        c.setPadding(px(8), 0, px(8), 0);
        c.setBackground(shape(withAlpha(accent, 0.16f), 7, 0, 0));
        r.view.addView(c, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(22)));
        return r;
    }

    public Row addActionRow(int tab, int iconRes, String titleText, String sub, View.OnClickListener click) {
        Row r = row(tab, titleText, sub, click);
        if (iconRes != 0) {
            ImageView ic = new ImageView(activity);
            ic.setImageResource(iconRes);
            ic.setColorFilter(dim);
            r.view.addView(ic, new LinearLayout.LayoutParams(px(20), px(20)));
        }
        return r;
    }

    private Row row(int tab, String titleText, String sub, View.OnClickListener click) {
        Page p = pageState.get(tab);
        LinearLayout page = pages.get(tab);
        p.tileRow = null;
        if (p.rowCard == null) {
            p.rowCard = new RowCard(activity);
            p.rowCard.setOrientation(LinearLayout.VERTICAL);
            p.rowCard.setPadding(px(3), px(3), px(3), px(3));
            p.rowCard.setBackground(shape(0x09FFFFFF, 14, 1, 0x12FFFFFF));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (page.getChildCount() > 0 && !(page.getChildAt(page.getChildCount() - 1) instanceof TextView)) {
                cl.topMargin = px(10);
            }
            page.addView(p.rowCard, cl);
        }
        LinearLayout r = new LinearLayout(activity);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(px(52));
        r.setPadding(px(14), px(7), px(12), px(7));
        r.setId(View.generateViewId());
        StateListDrawable bg = new StateListDrawable();
        bg.setEnterFadeDuration(160);
        bg.setExitFadeDuration(160);
        bg.addState(new int[]{android.R.attr.state_focused}, shape(withAlpha(accent, 0.08f), 10, 2, accent));
        bg.addState(new int[0], shape(0, 10, 0, 0));
        r.setBackground(bg);
        if (click != null) {
            r.setFocusable(true);
            r.setClickable(true);
            r.setOnClickListener(click);
            r.setStateListAnimator(AnimatorInflater.loadStateListAnimator(activity, R.animator.clue_press_subtle));
        }
        LinearLayout tx = new LinearLayout(activity);
        tx.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams txl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        txl.setMarginEnd(px(12));
        r.addView(tx, txl);
        TextView t = label(titleText, 15, text, false);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tx.addView(t);
        if (!TextUtils.isEmpty(sub)) {
            TextView s = label(sub, 12, dim, false);
            s.setPadding(0, px(2), 0, 0);
            tx.addView(s);
        }
        p.rowCard.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        r.setOnFocusChangeListener((v, has) -> p.rowCard.invalidate());
        if (click != null) noteItem(p, r, p.itemCount == 0);
        return new Row(r);
    }

    /** A card of rows that draws its hairlines between rows, hiding the two next to the focused row. */
    private final class RowCard extends LinearLayout {
        private final Paint line = new Paint();

        RowCard(Context c) {
            super(c);
            setWillNotDraw(false);
            line.setColor(0x12FFFFFF);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            float h = Math.max(1f, dp);
            for (int i = 1; i < getChildCount(); i++) {
                View above = getChildAt(i - 1), below = getChildAt(i);
                if (above.isFocused() || below.isFocused()) continue;
                float y = below.getTop();
                canvas.drawRect(below.getLeft() + 14 * dp, y, below.getRight() - 14 * dp, y + h, line);
            }
        }
    }

    // ---------- key chips ----------

    /** One key chip: the key caps to draw and what it sends. */
    public static final class Key {
        final String[] parts;
        final View.OnClickListener click;

        public Key(String[] parts, View.OnClickListener click) {
            this.parts = parts;
            this.click = click;
        }

        int span() {
            if (parts.length >= 4) return 3;
            if (parts.length == 3) return 2;
            return parts.length == 1 && parts[0].length() > 10 ? 2 : 1;
        }
    }

    /**
     * Key chips, three columns. A three-key chip spans two columns and a longer one the row; rows
     * are filled first-fit so a wide chip shares its row with a short one instead of leaving a gap.
     */
    public void addKeys(int tab, List<Key> keys) {
        Page p = pageState.get(tab);
        LinearLayout page = pages.get(tab);
        p.tileRow = null;
        p.rowCard = null;
        List<Key> left = new ArrayList<>(keys);
        boolean firstRow = true;
        while (!left.isEmpty()) {
            LinearLayout rowView = new LinearLayout(activity);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setClipChildren(false); // a focused chip lifts 3% past the row
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(50));
            rl.topMargin = page.getChildCount() == 0 ? 0 : px(8);
            page.addView(rowView, rl);
            int used = 0;
            for (int i = 0; i < left.size() && used < 3; ) {
                Key k = left.get(i);
                if (used + k.span() > 3) {
                    i++;
                    continue;
                }
                left.remove(i);
                View chip = keyChip(k);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, k.span());
                if (used > 0) lp.setMarginStart(px(8));
                rowView.addView(chip, lp);
                if (firstRow) noteItem(p, chip, true);
                used += k.span();
            }
            if (used < 3) {
                // keep the columns aligned on a short last row
                View pad = new View(activity);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3 - used);
                lp.setMarginStart(px(8));
                rowView.addView(pad, lp);
            }
            firstRow = false;
        }
    }

    private View keyChip(Key k) {
        LinearLayout c = new LinearLayout(activity);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER);
        c.setFocusable(true);
        c.setClickable(true);
        c.setId(View.generateViewId());
        StateListDrawable bg = new StateListDrawable();
        bg.setEnterFadeDuration(160);
        bg.setExitFadeDuration(160);
        bg.addState(new int[]{android.R.attr.state_pressed}, shape(withAlpha(accent, 0.18f), 12, 2, accent));
        bg.addState(new int[]{android.R.attr.state_focused}, shape(0x12FFFFFF, 12, 2, accent));
        bg.addState(new int[0], shape(0x0AFFFFFF, 12, 1, 0x12FFFFFF));
        c.setBackground(bg);
        c.setStateListAnimator(AnimatorInflater.loadStateListAnimator(activity, R.animator.clue_press_key));
        for (int i = 0; i < k.parts.length; i++) {
            if (i > 0) {
                TextView plus = label("+", 11, dim, false);
                plus.setPadding(px(4), 0, px(4), 0);
                c.addView(plus);
            }
            TextView kbd = label(k.parts[i], 13, text, false);
            kbd.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            kbd.setPadding(px(6), px(3), px(6), px(3));
            kbd.setBackground(shape(0x14FFFFFF, 6, 0, 0));
            c.addView(kbd);
        }
        c.setOnClickListener(k.click);
        return c;
    }

    // Remembers the entries on a page's first line, which go up to the current tab
    private void noteItem(Page p, View v, boolean firstLine) {
        if (firstLine) p.firstLine.add(v);
        p.itemCount++;
    }

    // ---------- choices, toasts ----------

    /**
     * A choice list that steps out of {@code anchor} (a row's value pill), the current entry
     * checked, as the mockups' choose(). The panel is as wide as its longest entry needs.
     */
    public void choose(View anchor, String[] choices, int current, OnChoice onChoice) {
        if (StepOut.isOpen(root)) return;
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = px(8);
        panel.setPadding(pad, pad, pad, pad);
        View[] items = new View[choices.length];
        final StepOut[] open = new StepOut[1];
        final int[] chosen = {-1};
        View focus = null;
        int longest = 0;
        android.view.LayoutInflater inflater = android.view.LayoutInflater.from(activity);
        for (int i = 0; i < choices.length; i++) {
            final int index = i;
            longest = Math.max(longest, choices[i].length());
            View row = inflater.inflate(R.layout.clue_menu_row, panel, false);
            ((TextView) row.findViewById(R.id.clue_menu_row_label)).setText(choices[i]);
            row.findViewById(R.id.clue_menu_row_check).setVisibility(i == current ? View.VISIBLE : View.GONE);
            row.setOnClickListener(v -> {
                chosen[0] = index;
                open[0].close();
            });
            panel.addView(row);
            items[i] = row;
            if (i == current || focus == null) focus = row;
        }
        if (current >= 0 && current < items.length) focus = items[current];
        View row = anchorRow(anchor);
        int width = px(Math.max(220, 96 + 8 * longest));
        open[0] = StepOut.open(root, anchor, accent, px(10), panel, width, items, focus, () -> {
            if (row != null) row.requestFocus();
            if (chosen[0] >= 0) onChoice.chosen(chosen[0]);
        }, true);
        // Above the card, which is lifted by its elevation
        if (open[0] != null) open[0].setTranslationZ(px(40));
    }

    private static View anchorRow(View anchor) {
        View v = anchor;
        while (v != null && !v.isFocusable()) {
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return v;
    }

    /** A toast over the stream, centred left of the card while the menu is open. */
    public void toast(String message) {
        if (dialog.isShowing() && !gate.closing()) {
            int streamWidth = root.getWidth() - px(436);
            ClueToast.show(root, message, Math.max(0, streamWidth / 2));
        } else {
            ClueToast.show(activity, message);
        }
    }

    /**
     * An info toast over the stream (something that did not work), left of the card while the
     * menu is open. Waits for the menu's first layout, so it can follow {@link #show}.
     */
    public void note(String message) {
        root.post(() -> {
            if (dialog.isShowing() && !gate.closing()) {
                int streamWidth = root.getWidth() - px(436);
                ClueToast.show(root, message, Math.max(0, streamWidth / 2), R.drawable.clue_ic_info);
            } else {
                ClueToast.note(activity, message);
            }
        });
    }

    // ---------- open / close ----------

    public void setOnClosed(Runnable r) {
        onClosed = r;
    }

    public Dialog dialog() {
        return dialog;
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    /** Opens it; {@code fromKeys} (opened with a controller or keyboard) focuses the first entry. */
    public void show(boolean fromKeys) {
        backDown.clear(); // keys held as it opens close nothing when released
        updateDefaultFocus();
        wireFirstLine();
        dialog.show();
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1000);
        dimView.setAlpha(0f);
        dimView.animate().alpha(1f).setDuration(DIM_MS).setInterpolator(new LinearInterpolator()).start();
        card.setAlpha(0f);
        card.setTranslationX(28 * dp);
        card.setScaleX(0.985f);
        card.setScaleY(0.985f);
        card.post(() -> {
            card.setPivotX(card.getWidth());
            card.setPivotY(card.getHeight() / 2f);
            card.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(OPEN_MS).setInterpolator(overshoot).start();
            fade(card, 1f, CARD_FADE_IN_MS);
            if (selected >= 0) pill.snapTo(tabViews.get(selected));
        });
        if (fromKeys) card.post(this::focusFirstFromKeys);
    }

    /**
     * Animates the card out, dismisses, then runs {@code then} (may be null). A second close while
     * the card goes out keeps the first one's action ({@link CloseGate}).
     */
    public void close(Runnable then) {
        if (!gate.closing() && !dialog.isShowing()) {
            if (then != null) then.run();
            return;
        }
        if (gate.close(then)) {
            animateOut();
        }
    }

    /**
     * Closes the menu, then runs a confirmed action (Quit, Disconnect, End session) exactly once:
     * while the card already goes out, it runs after that close's own action.
     */
    public void closeThenRun(Runnable confirmed) {
        if (!gate.closing() && !dialog.isShowing()) {
            confirmed.run();
            return;
        }
        if (gate.closeThenRun(confirmed)) {
            animateOut();
        }
    }

    /** Forgets what a running close would do once the card is out (the menu went away for PiP or stop). */
    public void dropPending() {
        gate.drop();
    }

    private void animateOut() {
        handler.removeCallbacks(tick);
        card.animate().translationX(28 * dp).scaleX(0.985f).scaleY(0.985f).setDuration(CLOSE_MS).setInterpolator(overshoot).start();
        fade(card, 0f, CARD_FADE_OUT_MS);
        dimView.animate().alpha(0f).setDuration(DIM_MS).setInterpolator(new LinearInterpolator()).withEndAction(() -> {
            if (dialog.isShowing()) dialog.dismiss();
            Runnable r = gate.finished();
            if (r != null) r.run();
        }).start();
    }

    // Card opacity on its own linear timeline (the transform has its own curve and length)
    private void fade(View v, float to, long ms) {
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, View.ALPHA, v.getAlpha(), to);
        a.setDuration(ms);
        a.setInterpolator(new LinearInterpolator());
        a.start();
    }

    // The back keys pressed in the menu (by key code). A shortcut opens the menu while its buttons
    // are still held: their releases come here, and only a release whose press was seen closes it.
    private final java.util.BitSet backDown = new java.util.BitSet();

    private boolean onKey(int keyCode, KeyEvent event) {
        // Start (the button that opened it) closes it too
        boolean back = keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_ESCAPE
                || keyCode == KeyEvent.KEYCODE_BUTTON_START || keyCode == KeyEvent.KEYCODE_MENU;
        if (StepOut.isOpen(root)) {
            return StepOut.dispatchKey(root, event);
        }
        if (back) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                backDown.set(keyCode);
            } else if (event.getAction() == KeyEvent.ACTION_UP && backDown.get(keyCode)) {
                backDown.clear(keyCode);
                close(null);
            }
            return true;
        }
        // The first D-pad or A press after touching the screen (or after a touch-opened menu) lands
        // on the page's first entry instead of whatever the window would pick (the close button)
        if (event.getAction() == KeyEvent.ACTION_DOWN && card.findFocus() == null && isNavigationKey(keyCode)) {
            focusFirstFromKeys();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_BUTTON_R1) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                stepTab(keyCode == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1, true);
            }
            return true;
        }
        return false;
    }

    private static boolean isNavigationKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                return true;
            default:
                return false;
        }
    }

    // ---------- small builders ----------

    private View roundClose() {
        ImageView b = new ImageView(activity);
        b.setImageResource(R.drawable.clue_ic_close);
        b.setColorFilter(icon);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(px(10), px(10), px(10), px(10));
        b.setId(View.generateViewId());
        b.setFocusable(true);
        b.setClickable(true);
        b.setContentDescription(activity.getString(android.R.string.cancel));
        StateListDrawable bg = new StateListDrawable();
        bg.setEnterFadeDuration(160);
        bg.setExitFadeDuration(160);
        GradientDrawable on = new GradientDrawable();
        on.setShape(GradientDrawable.OVAL);
        on.setColor(0x0DFFFFFF);
        on.setStroke(px(2), accent);
        GradientDrawable off = new GradientDrawable();
        off.setShape(GradientDrawable.OVAL);
        off.setColor(0x0DFFFFFF);
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[0], off);
        b.setBackground(bg);
        b.setStateListAnimator(AnimatorInflater.loadStateListAnimator(activity, R.animator.clue_press_round));
        b.setOnClickListener(v -> close(null));
        return b;
    }

    private View keyCap(String capLabel, String description, int dir) {
        TextView b = label(capLabel, 11, dim, true);
        b.setGravity(Gravity.CENTER);
        b.setContentDescription(description);
        b.setBackground(shape(0, 8, 1, 0xFF343A43));
        b.setOnClickListener(v -> stepTab(dir, false));
        return b;
    }

    // kind: 0 primary (Return), 1 neutral (Disconnect), 2 coral (Quit)
    // The icon sits next to the label and both are centred (mockups' .qm-btn), so it is a row, not a
    // TextView with a compound drawable (which pins the icon to the edge)
    private LinearLayout footerButton(String labelText, int iconRes, int kind) {
        int ink0 = kind == 0 ? ink : kind == 2 ? danger : text;
        LinearLayout b = new LinearLayout(activity);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setId(View.generateViewId());
        b.setFocusable(true);
        b.setClickable(true);
        b.setContentDescription(labelText);
        ImageView ic = new ImageView(activity);
        ic.setImageResource(iconRes);
        ic.setColorFilter(ink0);
        b.addView(ic, new LinearLayout.LayoutParams(px(20), px(20)));
        TextView t = label(labelText, kind == 0 ? 16 : 15, ink0, kind == 0);
        if (kind != 0) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.setMarginStart(px(10));
        b.addView(t, tl);
        StateListDrawable bg = new StateListDrawable();
        bg.setEnterFadeDuration(160);
        bg.setExitFadeDuration(160);
        if (kind == 0) {
            // 54dp pill inside a 3dp ring; the ring (accent 35%) shows when focused
            GradientDrawable normal = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{accent, accentDark});
            normal.setCornerRadius(px(27));
            GradientDrawable lit = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{focusA, focusB});
            lit.setCornerRadius(px(27));
            GradientDrawable ring = shape(0, 30, px(3) / dp, withAlpha(accent, 0.35f));
            LayerDrawable focused = new LayerDrawable(new Drawable[]{ring, lit});
            focused.setLayerInset(1, px(3), px(3), px(3), px(3));
            LayerDrawable idle = new LayerDrawable(new Drawable[]{normal});
            idle.setLayerInset(0, px(3), px(3), px(3), px(3));
            bg.addState(new int[]{android.R.attr.state_focused}, focused);
            bg.addState(new int[0], idle);
            b.setOutlineProvider(null);
            b.setStateListAnimator(AnimatorInflater.loadStateListAnimator(activity, R.animator.clue_press));
        } else if (kind == 2) {
            bg.addState(new int[]{android.R.attr.state_focused}, shape(withAlpha(danger, 0.12f), 24, 2, danger));
            bg.addState(new int[0], shape(withAlpha(danger, 0.06f), 24, 1, withAlpha(danger, 0.35f)));
            b.setStateListAnimator(AnimatorInflater.loadStateListAnimator(activity, R.animator.clue_press));
        } else {
            bg.addState(new int[]{android.R.attr.state_focused}, shape(0x14FFFFFF, 24, 2, accent));
            bg.addState(new int[0], shape(0x0DFFFFFF, 24, 1, 0x17FFFFFF));
            b.setStateListAnimator(AnimatorInflater.loadStateListAnimator(activity, R.animator.clue_press));
        }
        b.setBackground(bg);
        return b;
    }

    private TextView label(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        return t;
    }

    private GradientDrawable shape(int fill, float radiusDp, float strokeDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusDp * dp);
        if (strokeDp > 0) g.setStroke(Math.max(1, Math.round(strokeDp * dp)), strokeColor);
        return g;
    }

    static int withAlpha(int color, float alpha) {
        return (Math.round(255 * alpha) << 24) | (color & 0x00FFFFFF);
    }

    private int px(float dps) {
        return Math.round(dps * dp);
    }

    /** A ScrollView that fades only its bottom edge (the mockups' mask), never the top. */
    private static final class BottomFadeScrollView extends ScrollView {
        BottomFadeScrollView(Context c) {
            super(c);
        }

        @Override
        protected float getTopFadingEdgeStrength() {
            return 0f;
        }
    }
}
