package com.clue.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.TwoStatePreference;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.clue.launcher.TopBar;
import com.clue.ui.ClueLegend;
import com.clue.ui.ClueSwitchView;
import com.clue.ui.ClueUi;
import com.clue.ui.GlidePill;
import com.clue.ui.StepOut;
import com.limelight.AppView;
import com.limelight.R;
import com.limelight.computers.ComputerDatabaseManager;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.preferences.ConfirmDeleteOscPreference;
import com.limelight.preferences.LanguagePreference;
import com.limelight.preferences.SeekBarPreference;
import com.limelight.preferences.WebLauncherPreference;
import com.clue.launcher.HostPicker;
import com.limelight.utils.CacheHelper;
import com.limelight.utils.HelpLauncher;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * CLUE: the redesign's Settings tab (design/mockups/option-1-v2-topbar.html, {@code #page-settings}):
 * the persistent top bar with Settings current, the section list on the left (the current one on
 * a navy pill that glides vertically on the tabs' springs, the section following focus), and on the
 * right the section's rows in grouped cards, in a clip that scrolls only as far as the focused row
 * needs. Switches toggle with A, choices step out of their value pill, sliders move with left and
 * right, B goes from the rows back to the list and from the list to Home.
 *
 * The rows only draw: every value is read from and written to the real preference tree that
 * StreamSettings.SettingsFragment builds (resolution and frame-rate lists from the display, codec
 * and HDR checks, change listeners, dependencies), so that logic stays where it was.
 *
 * UI only: nothing here runs while a stream is on.
 */
public final class ClueSettingsPage {
    public interface Host {
        /** The preference with this key, or null when the screen removed it. */
        Preference find(String key);

        /** Finish the screen; the launcher shows {@code tab} (TopBar.HOME or TopBar.LIBRARY). */
        void leave(int tab);
    }

    // Remembered while the process lives, as the mockup keeps the section between visits
    private static String lastSection;

    /** The section the next Settings screen opens on (a section id from ClueSettingsSpec, e.g. "controller"). */
    public static void startAt(String sectionId) {
        lastSection = sectionId;
    }

    private final Activity a;
    private final FrameLayout root;
    private final Host host;
    private final TopBar bar;
    private final ClueLegend legend;
    private final FrameLayout page;
    private final GlidePill pill;
    private final LinearLayout navList;
    private final SettingsScroll scroll;
    private LinearLayout content;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final List<ClueSettingsSpec.Section> sections = new ArrayList<>();
    private final List<View> navItems = new ArrayList<>();
    private final List<TextView> navText = new ArrayList<>();
    private final List<ImageView> navIcon = new ArrayList<>();
    private int current;
    private boolean pillBehind;
    private final List<RowView> rows = new ArrayList<>();
    private TextView summaryValue;
    private boolean leaving;
    private boolean entered;

    // Hidden games of the current PC: app id -> name (from the cached app list)
    private String hostUuid;
    private final Map<Integer, String> appNames = new HashMap<>();

    private static final class RowView {
        ClueSettingsSpec.Row row;
        Preference pref;
        LinearLayout view;
        TextView title;
        TextView sub;
        ClueSwitchView sw;
        LinearLayout pill;
        TextView pillText;
        ImageView chevron;
        SettingsSlider slider;
        TextView num;
        boolean open; // a step-out grew from its pill
    }

    public ClueSettingsPage(Activity activity, FrameLayout root, Host host) {
        this.a = activity;
        this.root = root;
        this.host = host;
        Context c = activity;

        // The page: backdrop, section list and panel. It fades in rising over the launcher (M8)
        page = new FrameLayout(c);
        page.setId(R.id.clue_settings_page);
        page.setBackground(new Backdrop());
        page.setClipChildren(false); // a focused section grows past the nav column's left edge
        root.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout nav = new FrameLayout(c);
        nav.setId(R.id.clue_settings_nav);
        nav.setClipChildren(false);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(dp(232), ViewGroup.LayoutParams.MATCH_PARENT);
        nlp.leftMargin = dp(44);
        nlp.topMargin = dp(86);
        page.addView(nav, nlp);
        pill = new GlidePill(c, GlidePill.Y, ClueUi.SET_NAVY, 0, 0f, ClueUi.dpf(c, 23));
        nav.addView(pill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        navList = new LinearLayout(c);
        navList.setOrientation(LinearLayout.VERTICAL);
        navList.setClipChildren(false);
        navList.setClipToPadding(false);
        nav.addView(navList, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new SettingsScroll(c);
        scroll.setId(R.id.clue_settings_panel);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        slp.leftMargin = dp(308);
        slp.rightMargin = dp(32);
        slp.topMargin = dp(80);
        page.addView(scroll, slp);

        bar = new TopBar(activity, root, TopBar.SETTINGS, new TopBar.Listener() {
            @Override
            public void onTab(int tab) {
                leaveTo(tab);
            }

            @Override
            public void onHelp() {
                HelpLauncher.launchSetupGuide(a);
            }

            @Override
            public void onSearch() {
                // Search finds games: there is nothing to search on this screen
            }

            @Override
            public void onHost(View chip) {
                // The PC menu lives on Home and the Library
            }
        });
        legend = new ClueLegend(root);

        root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus, newFocus) -> onFocus(newFocus));
        loadHost();
    }

    // ---------- building ----------

    /** Builds the sections from the preference tree (again, when the screen rebuilt it). */
    public void build() {
        String keep = current < sections.size() ? sections.get(current).id : lastSection;
        View had = a.getCurrentFocus();
        boolean focusInPage = had != null && isInside(had, page);
        sections.clear();
        for (ClueSettingsSpec.Section s : ClueSettingsSpec.build()) {
            for (int g = s.groups.size() - 1; g >= 0; g--) {
                List<ClueSettingsSpec.Row> list = s.groups.get(g).rows;
                for (int i = list.size() - 1; i >= 0; i--) {
                    if (!available(list.get(i))) {
                        list.remove(i);
                    }
                }
                if (list.isEmpty()) {
                    s.groups.remove(g);
                }
            }
            if (!s.groups.isEmpty()) {
                sections.add(s);
            }
        }
        current = 0;
        for (int i = 0; i < sections.size(); i++) {
            if (sections.get(i).id.equals(keep)) {
                current = i;
            }
        }
        buildNav();
        renderSection(false);
        TopBar.whenLaidOut(navItems.get(current), () -> pill.snapTo(navItems.get(current)));
        if (focusInPage) {
            navItems.get(current).requestFocus(); // the old views are gone (a new display rebuilt the lists)
        }
    }

    private boolean available(ClueSettingsSpec.Row r) {
        switch (r.key) {
            case ClueSettingsSpec.KEY_HIDDEN:
            case ClueSettingsSpec.KEY_VERSION:
            case ClueSettingsSpec.KEY_HELP:
                return true;
            case ClueSettingsSpec.KEY_OSC_RESET:
                return oscReset() != null;
            default:
                return host.find(r.key) != null;
        }
    }

    private ConfirmDeleteOscPreference oscReset() {
        Preference cat = host.find("category_onscreen_controls");
        if (cat instanceof PreferenceGroup) {
            PreferenceGroup g = (PreferenceGroup) cat;
            for (int i = 0; i < g.getPreferenceCount(); i++) {
                if (g.getPreference(i) instanceof ConfirmDeleteOscPreference) {
                    return (ConfirmDeleteOscPreference) g.getPreference(i);
                }
            }
        }
        return null;
    }

    private void buildNav() {
        navList.removeAllViews();
        navItems.clear();
        navText.clear();
        navIcon.clear();
        for (int i = 0; i < sections.size(); i++) {
            final int index = i;
            ClueSettingsSpec.Section s = sections.get(i);
            LinearLayout item = new LinearLayout(a);
            item.setId(View.generateViewId());
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(18), 0, dp(18), 0);
            float r = ClueUi.dpf(a, 22);
            int ring = dp(2);
            // Focused: 2dp ring; a focused section that is not the current one also gets the 5% wash
            item.setBackground(ClueUi.states(null, ClueUi.round(ClueUi.WHITE_5, r, ClueUi.ACCENT, ring),
                    ClueUi.round(0, r, ClueUi.ACCENT, ring), null, 160, 160));
            item.setFocusable(true);
            item.setClickable(true);
            ClueUi.press(item);
            ImageView icon = ClueUi.icon(a, s.icon, i == current ? ClueUi.ACCENT : ClueUi.SET_ICON, 20);
            item.addView(icon);
            TextView label = ClueUi.text(a, 15, i == current ? ClueUi.ACCENT : ClueUi.TEXT_DIM, 500);
            label.setText(s.label);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            llp.leftMargin = dp(12);
            item.addView(label, llp);
            item.setSelected(i == current);
            item.setOnClickListener(v -> {
                selectSection(index);
                // A on a section goes into its rows (a tap only selects it)
                if (!v.isInTouchMode() && !rows.isEmpty()) {
                    rows.get(0).view.requestFocus();
                }
            });
            item.setOnFocusChangeListener((v, has) -> tintNav(index, true));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
            lp.bottomMargin = dp(4);
            navList.addView(item, lp);
            navItems.add(item);
            navText.add(label);
            navIcon.add(icon);
        }
        for (int i = 0; i < navItems.size(); i++) {
            View item = navItems.get(i);
            item.setNextFocusLeftId(item.getId());
            item.setNextFocusUpId(i == 0 ? R.id.clue_tab_settings : navItems.get(i - 1).getId());
            item.setNextFocusDownId(i == navItems.size() - 1 ? item.getId() : navItems.get(i + 1).getId());
        }
    }

    private void tintNav(int i, boolean animate) {
        boolean cur = i == current;
        TextView t = navText.get(i);
        int col = cur ? ClueUi.ACCENT : navItems.get(i).isFocused() ? ClueUi.TEXT : ClueUi.TEXT_DIM;
        ClueUi.tint(t, null, col, animate ? 220 : 0);
        tintIcon(navIcon.get(i), cur ? ClueUi.ACCENT : ClueUi.SET_ICON, animate ? 220 : 0);
    }

    private static void tintIcon(final ImageView icon, int to, int ms) {
        Object tag = icon.getTag(R.id.clue_qm_tint);
        if (tag instanceof android.animation.ValueAnimator) {
            ((android.animation.ValueAnimator) tag).cancel();
        }
        android.content.res.ColorStateList now = icon.getImageTintList();
        int from = now != null ? now.getDefaultColor() : to;
        if (from == to || ms <= 0) {
            icon.setImageTintList(android.content.res.ColorStateList.valueOf(to));
            return;
        }
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofArgb(from, to);
        va.setDuration(ms);
        va.addUpdateListener(v -> icon.setImageTintList(android.content.res.ColorStateList.valueOf((int) v.getAnimatedValue())));
        icon.setTag(R.id.clue_qm_tint, va);
        va.start();
    }

    private void selectSection(int index) {
        if (index == current || index < 0 || index >= sections.size()) {
            return;
        }
        View from = navItems.get(current), to = navItems.get(index);
        int was = current;
        current = index;
        lastSection = sections.get(index).id;
        from.setSelected(false);
        to.setSelected(true);
        tintNav(was, true);
        tintNav(index, true);
        pill.glideTo(from, to);
        updatePillBehind(a.getCurrentFocus());
        renderSection(true);
    }

    // The pill steps back to 45% while focus sits on another section, so only one reads as chosen
    private void updatePillBehind(View focus) {
        int i = navItems.indexOf(focus);
        boolean behind = i >= 0 && i != current;
        if (behind != pillBehind) {
            pillBehind = behind;
            pill.animate().cancel();
            pill.animate().alpha(behind ? 0.45f : 1f).setDuration(200).setInterpolator(null).start();
        }
    }

    private void renderSection(boolean animate) {
        ClueSettingsSpec.Section s = sections.get(current);
        rows.clear();
        summaryValue = null;
        scroll.removeAllViews();
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(4), dp(6), dp(4), dp(140));
        content.setClipChildren(false);
        content.setClipToPadding(false);
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView h1 = ClueUi.text(a, 30, ClueUi.TEXT, 700);
        h1.setText(s.label);
        h1.setLineSpacing(0, 1.1f);
        content.addView(h1);
        TextView line = wrapText(14, ClueUi.TEXT_DIM, 400);
        line.setText(s.line);
        content.addView(line, margins(0, 4, 0, 0));

        if (s.summary) {
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(18), dp(14), dp(18), dp(14));
            android.graphics.drawable.GradientDrawable g = ClueUi.gradient(ClueUi.alpha(ClueUi.ACCENT, 0.14f),
                    ClueUi.alpha(ClueUi.ACCENT, 0.04f), ClueUi.dpf(a, 14));
            g.setStroke(Math.max(1, dp(1)), ClueUi.alpha(ClueUi.ACCENT, 0.28f));
            card.setBackground(g);
            card.addView(ClueUi.sectionLabel(a, a.getString(R.string.clue_settings_summary_label)));
            summaryValue = ClueUi.text(a, 20, ClueUi.TEXT, 700);
            card.addView(summaryValue, margins(0, 4, 0, 0));
            TextView note = wrapText(13, ClueUi.TEXT_DIM, 400);
            note.setText(R.string.clue_settings_summary_note);
            card.addView(note, margins(0, 4, 0, 0));
            content.addView(card, margins(0, 16, 0, 0));
        }

        for (ClueSettingsSpec.Group g : s.groups) {
            content.addView(ClueUi.sectionLabel(a, a.getString(g.label)), margins(6, 22, 0, 8));
            SettingsCard card = new SettingsCard(a);
            for (ClueSettingsSpec.Row r : g.rows) {
                RowView rv = buildRow(r);
                card.addView(rv.view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                rows.add(rv);
            }
            content.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        wireFocus();
        refreshAll(false);
        scroll.scrollToAnimated(0, true);
        if (animate) {
            // The section swaps in: fade, rising 6dp, 220ms on the Clue ease
            ClueUi.riseIn(content, 6, 220);
        }
    }

    private void wireFocus() {
        View nav = navItems.get(current);
        int first = rows.isEmpty() ? nav.getId() : rows.get(0).view.getId();
        for (View item : navItems) {
            item.setNextFocusRightId(first);
        }
        bar.setNextFocusDown(nav.getId());
        for (int i = 0; i < rows.size(); i++) {
            View v = rows.get(i).view;
            v.setNextFocusLeftId(rows.get(i).row.type == ClueSettingsSpec.SLIDER ? v.getId() : nav.getId());
            v.setNextFocusRightId(v.getId());
            if (i == 0) {
                v.setNextFocusUpId(R.id.clue_tab_settings);
            }
            if (i == rows.size() - 1) {
                v.setNextFocusDownId(v.getId());
            }
        }
    }

    private RowView buildRow(ClueSettingsSpec.Row r) {
        final RowView rv = new RowView();
        rv.row = r;
        rv.pref = r.key.startsWith("clue:") ? null : host.find(r.key);
        LinearLayout row = new LinearLayout(a);
        row.setId(View.generateViewId());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(60));
        row.setPadding(dp(16), dp(9), dp(16), dp(9));
        row.setBackground(ClueUi.states(null, ClueUi.round(ClueUi.alpha(ClueUi.ACCENT, 0.08f), ClueUi.dpf(a, 10), ClueUi.ACCENT, dp(2)),
                null, 160, 160));
        row.setFocusable(true);
        row.setClickable(true);
        row.setTag(rv);
        rv.view = row;

        LinearLayout tx = new LinearLayout(a);
        tx.setOrientation(LinearLayout.VERTICAL);
        rv.title = wrapText(15, r.danger ? ClueUi.DANGER : ClueUi.TEXT, 500);
        rv.title.setText(r.title);
        tx.addView(rv.title);
        CharSequence sub = r.sub != 0 ? a.getString(r.sub)
                : r.subText != 0 ? a.getString(r.subText, com.limelight.BuildConfig.VERSION_NAME) : null;
        if (sub != null) {
            rv.sub = wrapText(13, ClueUi.TEXT_DIM, 400);
            rv.sub.setText(sub);
            tx.addView(rv.sub, margins(0, 2, 0, 0));
        }
        row.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View ctl;
        switch (r.type) {
            case ClueSettingsSpec.SWITCH:
                rv.sw = new ClueSwitchView(a);
                ctl = rv.sw;
                break;
            case ClueSettingsSpec.SLIDER: {
                LinearLayout s = new LinearLayout(a);
                s.setOrientation(LinearLayout.HORIZONTAL);
                s.setGravity(Gravity.CENTER_VERTICAL);
                rv.slider = new SettingsSlider(a);
                rv.slider.setOnDrag(f -> drag(rv, f));
                // The view keeps the knob's half past each end of the 168dp track
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.leftMargin = -dp(9);
                s.addView(rv.slider, tlp);
                rv.num = ClueUi.text(a, 14, ClueUi.TEXT, 500);
                rv.num.setGravity(Gravity.END);
                rv.num.setEllipsize(null);
                rv.num.setMinWidth(dp(64)); // 64dp, right-aligned; a longer value ("76.4 Mbps") grows it
                LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                numLp.leftMargin = dp(14 - 9);
                s.addView(rv.num, numLp);
                ctl = s;
                break;
            }
            default: {
                // The value pill: self-contained (own padding, radius and chevron), so the step-out's
                // cap, which draws it again, looks like the pill it grew from
                LinearLayout p = new LinearLayout(a);
                p.setOrientation(LinearLayout.HORIZONTAL);
                p.setGravity(Gravity.CENTER_VERTICAL);
                boolean plain = r.type == ClueSettingsSpec.INFO;
                p.setPadding(dp(12), 0, dp(plain ? 12 : 6), 0);
                rv.pillText = ClueUi.text(a, 14, ClueUi.TEXT_DIM, 500);
                rv.pillText.setMaxWidth(dp(280));
                p.addView(rv.pillText);
                if (!plain) {
                    rv.chevron = ClueUi.icon(a, R.drawable.clue_ic_chevron_right, ClueUi.TEXT_DIM, 20);
                    ((LinearLayout.LayoutParams) rv.chevron.getLayoutParams()).leftMargin = dp(2);
                    p.addView(rv.chevron);
                }
                if (r.type == ClueSettingsSpec.ACTION) {
                    rv.pillText.setVisibility(View.GONE);
                }
                rv.pill = p;
                ctl = p;
                break;
            }
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                rv.pill != null ? dp(34) : ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(16);
        row.addView(ctl, clp);

        row.setOnClickListener(v -> activate(rv));
        row.setOnFocusChangeListener((v, has) -> {
            styleRow(rv);
            ((View) v.getParent()).invalidate(); // the card's separators around it
        });
        styleRow(rv);
        return rv;
    }

    // A focused row's value pill turns text-coloured on a white 6% fill; the slider's knob lights up
    private void styleRow(RowView rv) {
        boolean focused = rv.view.isFocused();
        if (rv.pill != null) {
            int col = focused || rv.open ? ClueUi.TEXT : ClueUi.TEXT_DIM;
            rv.pillText.setTextColor(col);
            if (rv.chevron != null) {
                rv.chevron.setImageTintList(android.content.res.ColorStateList.valueOf(col));
            }
            rv.pill.setBackground(focused && !rv.open ? ClueUi.round(0x0FFFFFFF, ClueUi.dpf(a, 10), 0, 0) : null);
        }
        if (rv.slider != null) {
            rv.slider.setActive(focused);
        }
    }

    // ---------- values ----------

    private boolean enabled(RowView rv) {
        return rv.pref == null || rv.pref.isEnabled();
    }

    private void refreshAll(boolean animate) {
        for (RowView rv : rows) {
            refresh(rv, animate);
        }
        if (summaryValue != null) {
            summaryValue.setText(summary());
        }
    }

    private void refresh(RowView rv, boolean animate) {
        ClueSettingsSpec.Row r = rv.row;
        rv.view.setAlpha(enabled(rv) ? 1f : 0.4f);
        switch (r.type) {
            case ClueSettingsSpec.SWITCH:
                boolean on = checked(rv);
                if (on != rv.sw.isOn() || !animate) {
                    rv.sw.setOn(on, animate);
                }
                break;
            case ClueSettingsSpec.SLIDER: {
                SeekBarPreference sp = (SeekBarPreference) rv.pref;
                int v = sp.getValue();
                rv.slider.setFraction((v - sp.getMin()) / (float) Math.max(1, sp.getMax() - sp.getMin()), animate);
                rv.num.setText(sliderText(sp, v));
                break;
            }
            case ClueSettingsSpec.CHOICE:
                rv.pillText.setText(choiceText(rv));
                break;
            case ClueSettingsSpec.HIDDEN: {
                int n = hiddenIds().size();
                rv.pillText.setText(n > 0 ? a.getResources().getQuantityString(R.plurals.clue_settings_hidden_count, n, n)
                        : a.getString(R.string.clue_settings_hidden_none));
                break;
            }
            case ClueSettingsSpec.INFO:
                rv.pillText.setText(a.getString(R.string.clue_settings_version_value, com.limelight.BuildConfig.VERSION_NAME));
                break;
            default:
                break;
        }
    }

    private boolean checked(RowView rv) {
        boolean v = ((TwoStatePreference) rv.pref).isChecked();
        return rv.row.inverted != v;
    }

    private static String sliderText(SeekBarPreference sp, int v) {
        int d = Math.max(1, sp.getDivisor());
        String t = v % d == 0 ? String.valueOf(v / d) : String.format(Locale.getDefault(), "%.1f", v / (float) d);
        String suffix = sp.getSuffix();
        return suffix == null ? t : t + (suffix.length() > 1 ? " " + suffix : suffix);
    }

    private String[] choiceValues(RowView rv) {
        if (rv.row.values != null) {
            return rv.row.values;
        }
        CharSequence[] v = ((ListPreference) rv.pref).getEntryValues();
        String[] out = new String[v.length];
        for (int i = 0; i < v.length; i++) {
            out[i] = v[i].toString();
        }
        return out;
    }

    private String[] choiceLabels(RowView rv) {
        ListPreference lp = (ListPreference) rv.pref;
        if (rv.row.labels != null) {
            String[] out = new String[rv.row.labels.length];
            for (int i = 0; i < out.length; i++) {
                out[i] = a.getString(rv.row.labels[i]);
            }
            return out;
        }
        CharSequence[] e = lp.getEntries();
        String[] values = choiceValues(rv);
        String[] out = new String[e.length];
        String nativePrefix = a.getString(R.string.resolution_prefix_native);
        String fullscreenPrefix = a.getString(R.string.resolution_prefix_native_fullscreen);
        boolean bothNatives = false;
        if (ClueSettingsSpec.KEY_RESOLUTION.equals(rv.row.key)) {
            for (CharSequence n : e) {
                bothNatives |= n.toString().startsWith(fullscreenPrefix);
            }
        }
        for (int i = 0; i < e.length; i++) {
            String name = e[i].toString();
            if (ClueSettingsSpec.KEY_RESOLUTION.equals(rv.row.key)) {
                // As the mockup: "2560 x 1600", and the screen's own size marked as such
                String size = resolutionText(values[i]);
                if (name.startsWith(fullscreenPrefix) || (name.startsWith(nativePrefix) && !bothNatives)) {
                    name = a.getString(R.string.clue_settings_resolution_this_screen, size);
                } else if (name.startsWith(nativePrefix)) {
                    name = a.getString(R.string.clue_settings_resolution_safe_area, size);
                } else {
                    name = size;
                }
            } else if (ClueSettingsSpec.KEY_LANGUAGE.equals(rv.row.key) && "default".equals(values[i])) {
                name = a.getString(R.string.clue_settings_language_system);
            }
            out[i] = name;
        }
        return out;
    }

    private String resolutionText(String value) {
        int x = value.indexOf('x');
        if (x > 0) {
            try {
                return a.getString(R.string.clue_settings_resolution_value,
                        Integer.parseInt(value.substring(0, x)), Integer.parseInt(value.substring(x + 1)));
            } catch (NumberFormatException ignored) {
            }
        }
        return value;
    }

    private static int indexOf(String[] values, String v) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(v)) {
                return i;
            }
        }
        return -1;
    }

    private String choiceText(RowView rv) {
        if (ClueSettingsSpec.KEY_LANGUAGE.equals(rv.row.key) && Build.VERSION.SDK_INT >= 33) {
            // Android 13+ keeps the app's language in its own settings
            android.app.LocaleManager lm = a.getSystemService(android.app.LocaleManager.class);
            android.os.LocaleList l = lm != null ? lm.getApplicationLocales() : null;
            if (l == null || l.isEmpty()) {
                return a.getString(R.string.clue_settings_language_system);
            }
            String name = l.get(0).getDisplayName(l.get(0));
            return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(l.get(0)) + name.substring(1);
        }
        String value = ((ListPreference) rv.pref).getValue();
        if (ClueSettingsSpec.KEY_RESOLUTION.equals(rv.row.key)) {
            return resolutionText(value); // the pill drops "(this screen)", as the mockup's shortRes
        }
        int i = indexOf(choiceValues(rv), value);
        return i >= 0 ? choiceLabels(rv)[i] : value != null ? value : "";
    }

    // "2560 x 1600 · 120 FPS · 80 Mbps · HEVC", from the real preferences
    private String summary() {
        ListPreference res = (ListPreference) host.find(ClueSettingsSpec.KEY_RESOLUTION);
        ListPreference fps = (ListPreference) host.find(ClueSettingsSpec.KEY_FPS);
        SeekBarPreference bitrate = (SeekBarPreference) host.find(ClueSettingsSpec.KEY_BITRATE);
        ListPreference codec = (ListPreference) host.find(ClueSettingsSpec.KEY_CODEC);
        String r = res != null ? resolutionText(res.getValue()) : "";
        String f = fps != null ? a.getString(R.string.clue_settings_fps_value, fps.getValue()) : "";
        String b = bitrate != null ? sliderText(bitrate, bitrate.getValue()) : "";
        String c = "";
        if (codec != null) {
            int i = indexOf(ClueSettingsSpec.CODEC_VALUES, codec.getValue());
            c = a.getString(ClueSettingsSpec.CODEC_LABELS[Math.max(0, i)]);
        }
        return a.getString(R.string.clue_settings_summary_line, r, f, b, c);
    }

    /** Writes through the preference, its change listener first, as a click in the old list did. */
    private boolean change(Preference p, Object value) {
        Preference.OnPreferenceChangeListener l = p.getOnPreferenceChangeListener();
        if (l != null && !l.onPreferenceChange(p, value)) {
            return false;
        }
        if (p instanceof TwoStatePreference) {
            ((TwoStatePreference) p).setChecked((Boolean) value);
        } else if (p instanceof ListPreference) {
            ((ListPreference) p).setValue((String) value);
        }
        return true;
    }

    // ---------- actions ----------

    private void activate(RowView rv) {
        if (leaving || !enabled(rv)) {
            return;
        }
        ClueSettingsSpec.Row r = rv.row;
        switch (r.type) {
            case ClueSettingsSpec.SWITCH: {
                boolean on = !checked(rv);
                if (change(rv.pref, r.inverted != on)) {
                    refreshAll(true);
                    updateLegend();
                }
                break;
            }
            case ClueSettingsSpec.CHOICE:
                if (ClueSettingsSpec.KEY_LANGUAGE.equals(r.key) && rv.pref instanceof LanguagePreference
                        && ((LanguagePreference) rv.pref).openAppLocaleSettings()) {
                    break;
                }
                openChoice(rv);
                break;
            case ClueSettingsSpec.HIDDEN:
                openHidden(rv);
                break;
            case ClueSettingsSpec.ACTION:
                runAction(rv);
                break;
            default:
                break; // sliders move with left/right, info rows only show
        }
    }

    private void runAction(RowView rv) {
        String key = rv.row.key;
        if (ClueSettingsSpec.KEY_OSC_RESET.equals(key)) {
            final ConfirmDeleteOscPreference p = oscReset();
            confirm(a.getString(R.string.clue_settings_osc_reset_title), a.getString(R.string.clue_settings_osc_reset_text),
                    a.getString(R.string.clue_settings_osc_reset_action), () -> {
                        if (p != null) {
                            p.onClick(null, DialogInterface.BUTTON_POSITIVE);
                        }
                    });
        } else if (ClueSettingsSpec.KEY_HELP.equals(key)) {
            HelpLauncher.launchSetupGuide(a);
        } else if (rv.pref instanceof WebLauncherPreference) {
            ((WebLauncherPreference) rv.pref).onClick();
        } else if (rv.pref != null && rv.pref.getOnPreferenceClickListener() != null) {
            // Import custom keys: the fragment opens the file picker and reads the file
            rv.pref.getOnPreferenceClickListener().onPreferenceClick(rv.pref);
        }
    }

    private void nudge(RowView rv, int d) {
        if (!enabled(rv)) {
            return;
        }
        SeekBarPreference sp = (SeekBarPreference) rv.pref;
        int v = sp.getValue(), step = Math.max(1, rv.row.step);
        // To the next multiple of the step in that direction (values are never negative)
        int n = d > 0 ? (v / step + 1) * step : ((v + step - 1) / step - 1) * step;
        n = Math.max(sp.getMin(), Math.min(sp.getMax(), n));
        if (n != v) {
            sp.setValueFromUi(n);
            refreshAll(true);
        }
    }

    private void drag(RowView rv, float fraction) {
        if (!enabled(rv)) {
            return;
        }
        SeekBarPreference sp = (SeekBarPreference) rv.pref;
        int step = Math.max(1, rv.row.step);
        float raw = sp.getMin() + Math.max(0f, Math.min(1f, fraction)) * (sp.getMax() - sp.getMin());
        int n = Math.max(sp.getMin(), Math.min(sp.getMax(), Math.round(raw / step) * step));
        if (n != sp.getValue()) {
            sp.setValueFromUi(n);
            refreshAll(true);
        }
    }

    private interface Chosen {
        void chosen(int index);
    }

    private void openChoice(final RowView rv) {
        final String[] labels = choiceLabels(rv), values = choiceValues(rv);
        int cur = indexOf(values, ((ListPreference) rv.pref).getValue());
        int longest = 0;
        List<View> items = new ArrayList<>();
        LayoutInflater inflater = LayoutInflater.from(a);
        for (int i = 0; i < labels.length; i++) {
            longest = Math.max(longest, labels[i].length());
            // A LinearLayout parent so the row keeps its own 52dp height and full width
            View row = inflater.inflate(R.layout.clue_menu_row, new LinearLayout(a), false);
            ((TextView) row.findViewById(R.id.clue_menu_row_label)).setText(labels[i]);
            row.findViewById(R.id.clue_menu_row_check).setVisibility(i == cur ? View.VISIBLE : View.GONE);
            items.add(row);
        }
        // As wide as the longest choice needs, so none wraps
        int width = Math.max(240, 110 + 8 * longest);
        stepOut(rv, items, width, Math.max(0, cur), index -> {
            if (change(rv.pref, values[index])) {
                refreshAll(true);
            }
        });
    }

    private void openHidden(final RowView rv) {
        final List<Integer> ids = new ArrayList<>(hiddenIds());
        if (ids.isEmpty()) {
            info(a.getString(R.string.clue_settings_hidden), a.getString(R.string.clue_settings_hidden_empty));
            return;
        }
        List<View> items = new ArrayList<>();
        for (int id : ids) {
            String name = appNames.get(id);
            items.add(hiddenRow(name != null ? name : a.getString(R.string.clue_settings_hidden_unknown, id)));
        }
        stepOut(rv, items, 300, 0, index -> {
            Set<String> set = new HashSet<>(hiddenPrefs().getStringSet(hostUuid, new HashSet<>()));
            set.remove(String.valueOf(ids.get(index)));
            hiddenPrefs().edit().putStringSet(hostUuid, set).apply();
            refreshAll(false);
        });
    }

    private View hiddenRow(String name) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(14), dp(6), dp(14), dp(6));
        row.setBackgroundResource(R.drawable.clue_host_row_bg);
        row.setFocusable(true);
        row.setClickable(true);
        row.addView(ClueUi.icon(a, R.drawable.clue_ic_lock, ClueUi.SET_ICON, 20));
        LinearLayout tx = new LinearLayout(a);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView t = ClueUi.text(a, 16, ClueUi.TEXT, 500);
        t.setText(name);
        tx.addView(t);
        TextView s = ClueUi.text(a, 13, ClueUi.TEXT_DIM, 400);
        s.setText(R.string.clue_settings_hidden_unhide);
        tx.addView(s, margins(0, 2, 0, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(14);
        row.addView(tx, lp);
        return row;
    }

    // A menu that steps out of the row's value pill; its rows fade up one after another (M9)
    private void stepOut(final RowView rv, List<View> items, int widthDp, int focusIndex, final Chosen onChosen) {
        if (StepOut.isOpen(root)) {
            return;
        }
        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(8);
        list.setPadding(pad, pad, pad, pad);
        final StepOut[] open = new StepOut[1];
        final int[] chosen = {-1};
        View[] views = items.toArray(new View[0]);
        for (int i = 0; i < views.length; i++) {
            final int index = i;
            views[i].setOnClickListener(v -> {
                chosen[0] = index;
                if (open[0] != null) {
                    open[0].close();
                }
            });
            ViewGroup.LayoutParams own = views[i].getLayoutParams();
            list.addView(views[i], own instanceof LinearLayout.LayoutParams ? own
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        View panel = list;
        final int cap = Math.round(root.getHeight() * 0.72f);
        if (views.length * dp(52) + 2 * pad > cap) {
            // A long list (languages on old Android, many hidden games) scrolls inside the panel
            ScrollView sv = new ScrollView(a) {
                @Override
                protected void onMeasure(int w, int h) {
                    super.onMeasure(w, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
                }
            };
            sv.setVerticalScrollBarEnabled(false);
            sv.addView(list);
            panel = sv;
        }
        rv.open = true;
        styleRow(rv);
        View focus = views[Math.max(0, Math.min(views.length - 1, focusIndex))];
        open[0] = StepOut.open(root, rv.pill, ClueUi.ACCENT, ClueUi.dpf(a, 10), panel, dp(widthDp), views, focus, () -> {
            rv.open = false;
            if (rv.view.isAttachedToWindow()) {
                rv.view.requestFocus();
            }
            styleRow(rv);
            updateLegend();
            if (chosen[0] >= 0) {
                onChosen.chosen(chosen[0]);
            }
        }, true);
        updateLegend();
    }

    private void confirm(String title, String text, String action, final Runnable onAction) {
        AlertDialog d = new AlertDialog.Builder(a, R.style.ClueDialog)
                .setTitle(title)
                .setMessage(text)
                .setNegativeButton(R.string.clue_settings_cancel, null)
                .setPositiveButton(action, (dialog, which) -> onAction.run())
                .create();
        showDialog(d);
        android.widget.Button b = d.getButton(AlertDialog.BUTTON_POSITIVE);
        if (b != null) {
            b.setTextColor(ClueUi.DANGER);
            b.requestFocus();
        }
    }

    private void info(String title, String text) {
        showDialog(new AlertDialog.Builder(a, R.style.ClueDialog)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton(R.string.clue_settings_ok, null)
                .create());
    }

    private void showDialog(AlertDialog d) {
        d.setOnDismissListener(x -> updateLegend());
        d.show();
        setLegend(hint("B", R.string.clue_settings_legend_back, null), hint("A", R.string.clue_settings_legend_select, null));
    }

    // ---------- moving: keys, back, leaving ----------

    /** From the activity's dispatchKeyEvent, first. True when the key was used here. */
    public boolean dispatchKey(KeyEvent e) {
        if (leaving) {
            return true;
        }
        if (StepOut.dispatchKey(root, e)) {
            return true;
        }
        if (StepOut.isOpen(root)) {
            return false; // the step-out's own keys
        }
        int code = e.getKeyCode();
        switch (code) {
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1:
                // LB/RB: the neighbouring tab (Settings is the last one)
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && code == KeyEvent.KEYCODE_BUTTON_L1) {
                    leaveTo(TopBar.LIBRARY);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_ESCAPE:
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    back();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT: {
                // Sliders take left and right while their row holds focus
                RowView rv = focusedRow();
                if (rv != null && rv.row.type == ClueSettingsSpec.SLIDER) {
                    if (e.getAction() == KeyEvent.ACTION_DOWN) {
                        nudge(rv, code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                    }
                    return true;
                }
                return false;
            }
            default:
                return false;
        }
    }

    /** B / Back: from the rows to the current section, from anywhere else to Home. */
    public void back() {
        if (leaving) {
            return;
        }
        View f = a.getCurrentFocus();
        if (f != null && isInside(f, scroll)) {
            navItems.get(current).requestFocus();
            return;
        }
        leaveTo(TopBar.HOME);
    }

    private void leaveTo(final int tab) {
        if (leaving) {
            return;
        }
        leaving = true;
        View[] pages = {page, legend.getView()};
        bar.leave(tab, pages, true, () -> host.leave(tab));
    }

    /**
     * From onResume. The page fades in rising (M8) when the screen was just opened from a tab; the
     * values are read again (the language page, the file picker or the launcher may have changed them).
     */
    public void onResume() {
        boolean fromTab = bar.onResume();
        if (fromTab || !entered) {
            TopBar.enter(page);
            View l = legend.getView();
            l.setAlpha(0f);
            l.animate().alpha(1f).setDuration(300).setInterpolator(ClueUi.EASE).start();
        }
        entered = true;
        if (!rows.isEmpty()) {
            refreshAll(false);
        }
        loadHiddenNames();
    }

    /** First focus: the current section, or the Settings tab when the launcher asked for it. */
    public void focusStart(final boolean onTab) {
        // Once the window is attached, so the focus (and the legend that follows it) take
        root.post(() -> {
            View target = onTab ? bar.tab(TopBar.SETTINGS) : navItems.isEmpty() ? null : navItems.get(current);
            if (target != null && !target.requestFocus()) {
                // Touch mode: nothing takes focus until a key is pressed
                target.requestFocusFromTouch();
            }
            updateLegend();
        });
    }

    private RowView focusedRow() {
        View f = a.getCurrentFocus();
        return f != null && f.getTag() instanceof RowView && isInside(f, scroll) ? (RowView) f.getTag() : null;
    }

    private static boolean isInside(View v, View ancestor) {
        while (v != null) {
            if (v == ancestor) {
                return true;
            }
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    private void onFocus(View f) {
        int i = navItems.indexOf(f);
        if (i >= 0) {
            selectSection(i); // the section follows focus, as on the rail
        }
        updatePillBehind(f);
        updateLegend();
    }

    // ---------- legend ----------

    private ClueLegend.Hint hint(String key, int label, Runnable action) {
        return new ClueLegend.Hint(key, label != 0 ? a.getString(label) : "", action);
    }

    private void setLegend(ClueLegend.Hint... hints) {
        legend.set(hints);
    }

    private void updateLegend() {
        View f = a.getCurrentFocus();
        Runnable clickFocused = () -> {
            View v = a.getCurrentFocus();
            if (v != null) {
                v.performClick();
            }
        };
        if (StepOut.isOpen(root) || (f != null && f.getParent() != null && insideStepOut(f))) {
            setLegend(hint("B", R.string.clue_settings_legend_back, () -> {
                for (int i = 0; i < root.getChildCount(); i++) {
                    if (root.getChildAt(i) instanceof StepOut) {
                        ((StepOut) root.getChildAt(i)).close();
                    }
                }
            }), hint("A", R.string.clue_settings_legend_select, clickFocused));
            return;
        }
        RowView rv = focusedRow();
        if (rv != null) {
            ClueLegend.Hint back = hint("B", R.string.clue_settings_legend_back, this::back);
            int type = rv.row.type;
            if (type == ClueSettingsSpec.SLIDER) {
                setLegend(hint("↔", R.string.clue_settings_legend_adjust, null), back);
            } else if (type == ClueSettingsSpec.INFO || !enabled(rv)) {
                setLegend(back);
            } else {
                int label = type == ClueSettingsSpec.SWITCH
                        ? (checked(rv) ? R.string.clue_settings_legend_turn_off : R.string.clue_settings_legend_turn_on)
                        : type == ClueSettingsSpec.CHOICE ? R.string.clue_settings_legend_change : R.string.clue_settings_legend_open;
                setLegend(back, hint("A", label, clickFocused));
            }
            return;
        }
        setLegend(hint("LB", 0, () -> leaveTo(TopBar.LIBRARY)), hint("RB", R.string.clue_settings_legend_tabs, null),
                hint("B", R.string.clue_settings_legend_home, () -> leaveTo(TopBar.HOME)),
                hint("A", R.string.clue_settings_legend_select, clickFocused));
    }

    private static boolean insideStepOut(View v) {
        while (v != null) {
            if (v instanceof StepOut) {
                return true;
            }
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    // ---------- the PC chip and hidden games ----------

    private void loadHost() {
        hostUuid = HostPicker.getLastHost(a);
        String name = a.getIntent().getStringExtra(EXTRA_HOST_NAME);
        int state = a.getIntent().getIntExtra(EXTRA_HOST_STATE, TopBar.HOST_ONLINE);
        if (name == null && hostUuid != null) {
            // One row of a small table, read before the first frame (as PcView does), so the chip
            // never shows a placeholder first
            try {
                ComputerDatabaseManager db = new ComputerDatabaseManager(a);
                ComputerDetails d = db.getComputerByUUID(hostUuid);
                db.close();
                name = d != null ? d.name : null;
            } catch (RuntimeException ignored) {
            }
        }
        if (name == null) {
            bar.setHost(a.getString(R.string.launcher_host_choose), TopBar.HOST_ASLEEP);
        } else {
            bar.setHost(name, state);
        }
    }

    /** The launcher may pass the PC chip's name and state (TopBar.HOST_*), so the bar matches it exactly. */
    public static final String EXTRA_HOST_NAME = "com.clue.EXTRA_HOST_NAME";
    public static final String EXTRA_HOST_STATE = "com.clue.EXTRA_HOST_STATE";

    private SharedPreferences hiddenPrefs() {
        return a.getSharedPreferences(AppView.HIDDEN_APPS_PREF_FILENAME, Context.MODE_PRIVATE);
    }

    private List<Integer> hiddenIds() {
        List<Integer> out = new ArrayList<>();
        if (hostUuid == null) {
            return out;
        }
        for (String s : hiddenPrefs().getStringSet(hostUuid, new HashSet<>())) {
            try {
                out.add(Integer.parseInt(s));
            } catch (NumberFormatException ignored) {
            }
        }
        java.util.Collections.sort(out, (x, y) -> {
            String nx = appNames.get(x), ny = appNames.get(y);
            return nx != null && ny != null ? nx.compareToIgnoreCase(ny) : Integer.compare(x, y);
        });
        return out;
    }

    // Names of the PC's apps, from the app list the launcher cached
    private void loadHiddenNames() {
        if (hostUuid == null) {
            return;
        }
        final String uuid = hostUuid;
        final java.io.File cache = a.getCacheDir();
        new Thread(() -> {
            final Map<Integer, String> names = new HashMap<>();
            try {
                String raw = CacheHelper.readInputStreamToString(CacheHelper.openCacheFileForInput(cache, "applist", uuid));
                for (NvApp app : NvHTTP.getAppListByReader(new StringReader(raw))) {
                    names.put(app.getAppId(), app.getAppName());
                }
            } catch (Exception ignored) {
                // No cached list yet: the menu shows the ids
            }
            main.post(() -> {
                appNames.clear();
                appNames.putAll(names);
            });
        }, "ClueSettingsApps").start();
    }

    // ---------- small builders ----------

    private int dp(float v) {
        return ClueUi.dp(a, v);
    }

    private TextView wrapText(float sp, int color, int weight) {
        TextView t = ClueUi.text(a, sp, color, weight);
        t.setSingleLine(false);
        t.setEllipsize(null);
        return t;
    }

    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(l), dp(t), dp(r), dp(b));
        return lp;
    }

    /**
     * The launcher's backdrop with no art behind it (mockups: {@code .device} with its faint light
     * top-left, under option 1 v2's darker scrim).
     */
    private static final class Backdrop extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix m = new Matrix();
        private int w = -1, h = -1;
        private Shader glow, side, down, bottom;

        private static int ink(float alpha) {
            return ClueUi.alpha(ClueUi.BG, alpha);
        }

        private void shaders() {
            // radial-gradient(circle at 15% 10%, #13263A 0, transparent 62%) of the farthest corner
            float gx = w * 0.15f, gy = h * 0.10f;
            float far = (float) Math.hypot(w - gx, h - gy);
            glow = new RadialGradient(gx, gy, Math.max(1f, far * 0.62f), 0xFF13263A, 0x0013263A, Shader.TileMode.CLAMP);
            // linear-gradient(90deg, 80% 0, 40% 45%, 20% 100%)
            side = new LinearGradient(0, 0, w, 0, new int[]{ink(0.80f), ink(0.40f), ink(0.20f)}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
            // linear-gradient(180deg, 30% 0, 55% 45%, 92% 100%)
            down = new LinearGradient(0, 0, 0, h, new int[]{ink(0.30f), ink(0.55f), ink(0.92f)}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
            // radial-gradient(120% 90% at 50% 120%, 92% 0, transparent 70%): a circle squashed to the ellipse
            RadialGradient e = new RadialGradient(0, 0, 1f, new int[]{ink(0.92f), ink(0f)}, new float[]{0f, 0.70f}, Shader.TileMode.CLAMP);
            m.reset();
            m.setScale(w * 1.2f, h * 0.9f);
            m.postTranslate(w * 0.5f, h * 1.2f);
            e.setLocalMatrix(m);
            bottom = e;
        }

        @Override
        public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            if (b.width() != w || b.height() != h) {
                w = b.width();
                h = b.height();
                shaders();
            }
            c.save();
            c.translate(b.left, b.top);
            c.drawColor(ClueUi.BG);
            for (Shader s : new Shader[]{glow, side, down, bottom}) {
                paint.setShader(s);
                c.drawRect(0, 0, w, h, paint);
            }
            c.restore();
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }
}
