package com.clue.launcher;

import android.app.Activity;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.clue.ui.ClueUi;
import com.clue.ui.GlidePill;
import com.limelight.R;

import java.lang.ref.WeakReference;

/**
 * CLUE: the redesign's persistent top row (option-1-v2-topbar.html, {@code .topbar}): the tab capsule
 * Home / Library / Settings with a pill that glides sideways (M7 springs), then update (while a newer
 * Clue is out), help, search, power
 * (while the PC offers a power action), the PC chip and the status cluster on the right. It floats
 * over every launcher page at 10dp from the top, from the content start (44dp) to 32dp from the right
 * edge.
 *
 * Home and Library are pages of the same screen. Settings is a screen of its own opened over the
 * launcher without a window animation: both draw this bar in the same place, so it never moves. The
 * pill starts gliding on the tap and the next screen carries the glide on ({@link #leave},
 * {@link #onResume}); that screen's page fades in rising 12dp (M8), and going back the page below
 * rises 12dp while the one on top fades away.
 */
public final class TopBar {
    public static final int HOME = 0, LIBRARY = 1, SETTINGS = 2;
    /** {@code HOST_CHECKING}: not known yet whether the PC is on (just opened); its dot pulses. */
    public static final int HOST_ONLINE = 0, HOST_ASLEEP = 1, HOST_OFFLINE = 2, HOST_CHECKING = 3;

    public interface Listener {
        /** A tab was chosen (tap or A). {@code tab} is never the current one. */
        void onTab(int tab);

        void onHelp();

        void onSearch();

        void onHost(View chip);

        /** The power button (left of the PC chip): Sleep, Restart, Shut down and Hibernate. */
        default void onPower(View button) {
        }
    }

    private static final int[] TAB_ICONS = {R.drawable.clue_ic_home, R.drawable.clue_ic_grid, R.drawable.clue_ic_settings};
    private static final int[] TAB_LABELS = {R.string.clue_tab_home, R.string.clue_tab_library, R.string.clue_tab_settings};
    private static final int[] TAB_IDS = {R.id.clue_tab_home, R.id.clue_tab_library, R.id.clue_tab_settings};

    // The tab the last screen left, when (uptime), and the page below to rise when going back to it
    private static int leavingTab = -1;
    private static long leavingAt;
    private static WeakReference<View> pageBelow = new WeakReference<>(null);
    private static WeakReference<TabsBelow> tabsBelow = new WeakReference<>(null);
    // Whether the PC offers power actions, so Settings draws the bar with the same buttons as the launcher
    private static boolean powerShown;
    // Settings' power button was pressed: Settings closes and the launcher opens its power menu
    private static boolean powerOnReturn;

    /** From a screen over the launcher (Settings): the launcher opens the power menu when it is back. */
    public static void openPowerOnReturn() {
        powerOnReturn = true;
    }

    /** For the launcher's onResume: whether to open the power menu now (asked once). */
    public static boolean takePowerOnReturn() {
        boolean p = powerOnReturn;
        powerOnReturn = false;
        return p;
    }

    /** The launcher tab the last screen left from (Home or Library), to go back to it. */
    public static int launcherTab() {
        return leavingTab == LIBRARY ? LIBRARY : HOME;
    }

    /** The launcher under a screen opened over it, which can show a tab before that screen closes. */
    public interface TabsBelow {
        void show(int tab);
    }

    private final Activity activity;
    private final Listener listener;
    private final FrameLayout root;
    private final GlidePill pill;
    private final LinearLayout[] tabs = new LinearLayout[3];
    private final TextView[] tabText = new TextView[3];
    private final ImageView[] tabIcon = new ImageView[3];
    private final LinearLayout update, help, search, power, host;
    // Held here: UpdateCheck keeps it weakly, so the bar gets the calls while it lives
    private final Runnable updateChanged = this::refreshUpdate;
    private final View hostDot;
    private Runnable hostDotPulse; // stops the dot's pulse (HOST_CHECKING)
    private final TextView hostName;
    private int current;
    private boolean pillBehind;

    public TopBar(Activity activity, FrameLayout parent, int currentTab, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        this.current = currentTab;
        final android.content.Context c = activity;

        root = new FrameLayout(c);
        root.setId(R.id.clue_topbar);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(c, 56));
        rlp.topMargin = ClueUi.dp(c, 10);
        rlp.leftMargin = ClueUi.dp(c, 44);
        rlp.rightMargin = ClueUi.dp(c, 32);
        rlp.gravity = Gravity.TOP;
        parent.addView(root, rlp);

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        root.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Tab capsule: #0E1013 at 82% with a hairline and a soft shadow, no blur (brand: no glass)
        FrameLayout bar = new FrameLayout(c);
        bar.setBackground(ClueUi.round(0xD10E1013, ClueUi.dpf(c, 14), ClueUi.STROKE, ClueUi.dp(c, 1)));
        bar.setElevation(ClueUi.dpf(c, 8));
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        row.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 56)));

        pill = new GlidePill(c, GlidePill.X, ClueUi.alpha(ClueUi.ACCENT, 0.14f), ClueUi.alpha(ClueUi.ACCENT, 0.28f),
                ClueUi.dpf(c, 1), ClueUi.dpf(c, 10));
        bar.addView(pill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout tabRow = new LinearLayout(c);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        int p4 = ClueUi.dp(c, 4);
        tabRow.setPadding(p4, p4, p4, p4);
        tabRow.setClipChildren(false);
        tabRow.setClipToPadding(false);
        bar.addView(tabRow, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        for (int i = 0; i < 3; i++) {
            final int tab = i;
            LinearLayout t = new LinearLayout(c);
            t.setId(TAB_IDS[i]);
            t.setOrientation(LinearLayout.HORIZONTAL);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(ClueUi.dp(c, 14), 0, ClueUi.dp(c, 18), 0);
            float r = ClueUi.dpf(c, 10);
            int ring = ClueUi.dp(c, 2);
            // Focused: 2dp ring; a focused tab that is not the current one also gets the 5% wash
            t.setBackground(ClueUi.states(null, ClueUi.round(ClueUi.WHITE_5, r, ClueUi.ACCENT, ring),
                    ClueUi.round(0, r, ClueUi.ACCENT, ring), null, 160, 160));
            t.setFocusable(true);
            t.setClickable(true);
            ClueUi.press(t);
            ImageView icon = ClueUi.icon(c, TAB_ICONS[i], i == current ? ClueUi.ACCENT : ClueUi.TEXT_DIM, 20);
            t.addView(icon);
            TextView label = ClueUi.text(c, 15, i == current ? ClueUi.ACCENT : ClueUi.TEXT_DIM, 500);
            label.setText(TAB_LABELS[i]);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.leftMargin = ClueUi.dp(c, 8);
            t.addView(label, llp);
            t.setSelected(i == current);
            t.setOnClickListener(v -> {
                if (tab != current) {
                    listener.onTab(tab);
                }
            });
            t.setOnFocusChangeListener((v, has) -> refreshTab(tab, true));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 48));
            if (i > 0) {
                tlp.leftMargin = ClueUi.dp(c, 2);
            }
            tabRow.addView(t, tlp);
            tabs[i] = t;
            tabText[i] = label;
            tabIcon[i] = icon;
            t.setNextFocusUpId(TAB_IDS[i]);
        }
        tabs[0].setNextFocusLeftId(TAB_IDS[0]);

        row.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));

        // A newer Clue is out (com.clue.appupdate.AppUpdateCheck): a download arrow lit in the accent
        update = iconButton(R.drawable.clue_ic_download, R.string.clue_app_update_button, ClueUi.ACCENT);
        update.setId(R.id.clue_top_update);
        update.setBackground(ClueUi.litBoxButton(c));
        update.setOnClickListener(v -> showUpdate());
        row.addView(update, boxParams(c, 44, 0));
        help = iconButton(R.drawable.clue_ic_help, R.string.clue_tab_help);
        help.setId(R.id.clue_top_help);
        help.setOnClickListener(v -> listener.onHelp());
        row.addView(help, boxParams(c, 44, 12));
        search = iconButton(R.drawable.clue_ic_search, R.string.launcher_search);
        search.setId(R.id.clue_top_search);
        search.setOnClickListener(v -> listener.onSearch());
        row.addView(search, boxParams(c, 44, 12));
        power = iconButton(R.drawable.clue_ic_power, R.string.clue_top_power);
        power.setId(R.id.clue_top_power);
        power.setOnClickListener(v -> listener.onPower(power));
        power.setVisibility(powerShown ? View.VISIBLE : View.GONE);
        row.addView(power, boxParams(c, 44, 12));

        host = new LinearLayout(c);
        host.setId(R.id.clue_top_host);
        host.setOrientation(LinearLayout.HORIZONTAL);
        host.setGravity(Gravity.CENTER_VERTICAL);
        host.setPadding(ClueUi.dp(c, 12), 0, ClueUi.dp(c, 10), 0);
        host.setBackground(ClueUi.boxButton(c));
        host.setFocusable(true);
        host.setClickable(true);
        ClueUi.press(host);
        hostDot = new View(c);
        hostDot.setBackground(ClueUi.round(ClueUi.ONLINE, ClueUi.dpf(c, 4), 0, 0));
        host.addView(hostDot, new LinearLayout.LayoutParams(ClueUi.dp(c, 8), ClueUi.dp(c, 8)));
        hostName = ClueUi.text(c, 15, ClueUi.TEXT, 500);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = ClueUi.dp(c, 10);
        host.addView(hostName, nlp);
        ImageView caret = ClueUi.icon(c, R.drawable.clue_ic_caret, ClueUi.TEXT_DIM, 16);
        ((LinearLayout.LayoutParams) caret.getLayoutParams()).leftMargin = ClueUi.dp(c, 8);
        host.addView(caret);
        host.setOnClickListener(v -> listener.onHost(host));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 44));
        hlp.leftMargin = ClueUi.dp(c, 12);
        row.addView(host, hlp);
        host.setNextFocusRightId(R.id.clue_top_host);

        View status = LayoutInflater.from(c).inflate(R.layout.clue_status_cluster, row, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = ClueUi.dp(c, 30); // gap 12 + a 6dp spacer + gap 12
        row.addView(status, slp);

        for (View v : new View[]{update, help, search, power, host}) {
            v.setNextFocusUpId(v.getId());
        }
        refreshUpdate();
        com.clue.appupdate.AppUpdateCheck.listen(c, updateChanged);
        com.clue.appupdate.AppUpdateCheck.checkOnce(c);

        // The pill steps back to 35% while another tab holds focus, so the ring and the pill never
        // read as two chosen tabs
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus, newFocus) -> updatePillBehind(newFocus));

        whenLaidOut(tabs[current], () -> pill.snapTo(tabs[current]));
    }

    private LinearLayout iconButton(int icon, int description) {
        return iconButton(icon, description, ClueUi.TEXT);
    }

    private LinearLayout iconButton(int icon, int description, int tint) {
        LinearLayout b = new LinearLayout(activity);
        b.setGravity(Gravity.CENTER);
        b.setBackground(ClueUi.boxButton(activity));
        b.setFocusable(true);
        b.setClickable(true);
        b.setContentDescription(activity.getString(description));
        ClueUi.press(b);
        b.addView(ClueUi.icon(activity, icon, tint, 20));
        return b;
    }

    private static LinearLayout.LayoutParams boxParams(android.content.Context c, int size, int left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ClueUi.dp(c, size), ClueUi.dp(c, 44));
        lp.leftMargin = ClueUi.dp(c, left);
        return lp;
    }

    private void refreshTab(int i, boolean animate) {
        int col = i == current ? ClueUi.ACCENT : tabs[i].isFocused() ? ClueUi.TEXT : ClueUi.TEXT_DIM;
        ClueUi.tint(tabText[i], tabIcon[i], col, animate ? 220 : 0);
    }

    private void updatePillBehind(View focus) {
        boolean behind = false;
        for (int i = 0; i < 3; i++) {
            if (focus == tabs[i] && i != current) {
                behind = true;
            }
        }
        if (behind != pillBehind) {
            pillBehind = behind;
            pill.animate().cancel();
            pill.animate().alpha(behind ? 0.35f : 1f).setDuration(200).setInterpolator(null).start();
        }
    }

    public View getView() {
        return root;
    }

    public View tab(int tab) {
        return tabs[tab];
    }

    public View help() {
        return help;
    }

    public View search() {
        return search;
    }

    public View host() {
        return host;
    }

    public View power() {
        return power;
    }

    // The update button shows while a newer Clue is out and checks are on
    private void refreshUpdate() {
        boolean shown = com.clue.appupdate.AppUpdateCheck.available(activity) != null;
        if (!shown && update.hasFocus()) {
            help.requestFocus();
        }
        update.setVisibility(shown ? View.VISIBLE : View.GONE);
    }

    // What the update button says: the new version, and the release page to get it from
    private void showUpdate() {
        String version = com.clue.appupdate.AppUpdateCheck.available(activity);
        if (version == null) {
            refreshUpdate();
            return;
        }
        com.clue.ui.ClueDialog.show(activity, activity.getString(R.string.clue_app_update_title, version),
                activity.getString(R.string.clue_app_update_text, com.limelight.BuildConfig.VERSION_NAME), null,
                new CharSequence[]{activity.getString(R.string.clue_app_update_later), activity.getString(R.string.clue_app_update_download)},
                new Runnable[]{null, () -> {
                    try {
                        activity.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(com.clue.appupdate.AppUpdateCheck.RELEASE_PAGE)));
                    } catch (android.content.ActivityNotFoundException e) {
                        com.clue.ui.ClueToast.show(activity, activity.getString(R.string.clue_app_update_no_browser));
                    }
                }});
    }

    /** Shows the power button while the PC offers this device a power action; Settings keeps the same. */
    public void setPowerShown(boolean shown) {
        powerShown = shown;
        power.setVisibility(shown ? View.VISIBLE : View.GONE);
    }

    public int current() {
        return current;
    }

    /** Makes {@code tab} the current one; the pill glides there (or snaps when not animated). */
    public void setCurrent(int tab, boolean animate) {
        if (tab == current) {
            return;
        }
        int from = current;
        current = tab;
        for (int i = 0; i < 3; i++) {
            tabs[i].setSelected(i == current);
            refreshTab(i, animate);
        }
        if (animate) {
            pill.glideTo(tabs[from], tabs[tab]);
        } else {
            pill.snapTo(tabs[tab]);
        }
        updatePillBehind(activity.getCurrentFocus());
    }

    /** The PC chip: its name and the dot (online green, asleep dim, offline coral, checking dim and pulsing). */
    public void setHost(CharSequence name, int state) {
        hostName.setText(name);
        int col = state == HOST_ONLINE ? ClueUi.ONLINE : state == HOST_OFFLINE ? ClueUi.DANGER : ClueUi.TEXT_DIM;
        hostDot.setBackground(ClueUi.round(col, ClueUi.dpf(activity, 4), 0, 0));
        if (state == HOST_CHECKING && hostDotPulse == null) {
            hostDotPulse = ClueUi.breathe(hostDot);
        } else if (state != HOST_CHECKING && hostDotPulse != null) {
            hostDotPulse.run();
            hostDotPulse = null;
        }
    }

    /** Down from any control of the bar goes to {@code target} (the page's first control). */
    public void setNextFocusDown(int id) {
        for (View v : new View[]{tabs[0], tabs[1], tabs[2], update, help, search, power, host}) {
            v.setNextFocusDownId(id);
        }
    }

    /** Whether {@code v} is one of the bar's controls. */
    public boolean contains(View v) {
        while (v != null) {
            if (v == root) {
                return true;
            }
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    /** True when focus is on one of the tabs themselves (LB/RB then move along the bar). */
    public boolean tabFocused() {
        View f = activity.getCurrentFocus();
        return f == tabs[0] || f == tabs[1] || f == tabs[2];
    }

    // ---------- moving between screens ----------

    /**
     * Leaves this screen for the one that shows {@code toTab}: the pill starts gliding now and
     * {@code go} opens (or returns to) the other screen without a window animation. Leaving a screen
     * opened over the launcher, its {@code pages} first fade out while the page below rises.
     */
    public void leave(int toTab, View[] pages, boolean closing, final Runnable go) {
        leavingTab = current;
        leavingAt = SystemClock.uptimeMillis();
        pill.glideTo(tabs[current], tabs[toTab]);
        if (!closing) {
            go.run();
            activity.overridePendingTransition(0, 0);
            return;
        }
        // The launcher below shows the tab now, so this screen fades out onto the page it goes to
        // (switching after it closed showed the old page first, then the new one coming in)
        TabsBelow tb = tabsBelow.get();
        if (tb != null) {
            tb.show(toTab);
        }
        View below = pageBelow.get();
        if (below != null && below.isAttachedToWindow()) {
            below.animate().cancel();
            below.setAlpha(1f);
            below.setTranslationY(ClueUi.dpf(activity, 12));
            below.animate().translationY(0f).setDuration(300).setInterpolator(ClueUi.EASE).start();
        }
        if (pages == null || pages.length == 0) {
            go.run();
            activity.overridePendingTransition(0, 0);
            return;
        }
        for (int i = 0; i < pages.length; i++) {
            View page = pages[i];
            page.animate().cancel();
            page.animate().alpha(0f).setDuration(300).setInterpolator(ClueUi.EASE)
                    .withEndAction(i == pages.length - 1 ? () -> {
                        go.run();
                        activity.overridePendingTransition(0, 0);
                    } : null).start();
        }
    }

    /**
     * From onResume. A screen that was just opened by a tab tap finishes the pill's glide from where
     * it is now and returns true (its pages should fade in rising: {@link #enter}); a screen that is
     * shown again snaps the pill and returns false.
     */
    public boolean onResume() {
        final int from = leavingTab;
        final long at = leavingAt;
        leavingTab = -1;
        if (from >= 0 && from != current) {
            final float elapsed = (SystemClock.uptimeMillis() - at) / Math.max(0.01f, ClueUi.durationScale(tabs[current].getContext()));
            whenLaidOut(tabs[current], () -> pill.glideTo(tabs[from], tabs[current], elapsed));
            return true;
        }
        whenLaidOut(tabs[current], () -> pill.snapTo(tabs[current]));
        return false;
    }

    /** M8: pages fade in rising 12dp over 300ms. */
    public static void enter(View... pages) {
        for (View p : pages) {
            ClueUi.riseIn(p, 12, 300);
        }
    }

    /** The launcher registers its page, which rises 12dp when a screen on top of it closes. */
    public static void setPageBelow(View page) {
        pageBelow = new WeakReference<>(page);
    }

    /** The launcher registers how to show a tab; held weakly, so the caller keeps its own reference. */
    public static void setTabsBelow(TabsBelow tabs) {
        tabsBelow = new WeakReference<>(tabs);
    }

    public static void whenLaidOut(final View view, final Runnable then) {
        if (view.isLaidOut() && view.getWidth() > 0) {
            then.run();
            return;
        }
        view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                view.getViewTreeObserver().removeOnPreDrawListener(this);
                then.run();
                return true;
            }
        });
    }
}
