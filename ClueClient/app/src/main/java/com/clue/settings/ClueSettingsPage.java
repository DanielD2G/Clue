package com.clue.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.TwoStatePreference;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.clue.input.Shortcuts;
import com.clue.input.gyro.GyroAim;
import com.clue.input.gyro.GyroSettings;
import com.clue.launcher.TopBar;
import com.clue.ui.ClueDialog;
import com.clue.ui.ClueLegend;
import com.clue.ui.ClueSwitchView;
import com.clue.ui.ClueUi;
import com.clue.ui.GlidePill;
import com.clue.ui.StepOut;
import com.limelight.R;
import com.limelight.computers.ComputerDatabaseManager;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.preferences.ConfirmDeleteOscPreference;
import com.limelight.preferences.LanguagePreference;
import com.limelight.preferences.SeekBarPreference;
import com.limelight.preferences.WebLauncherPreference;
import com.clue.launcher.HostPicker;
import com.limelight.utils.HelpLauncher;

import java.util.ArrayList;
import java.util.List;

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
 * {@link RowText} formats the values, {@link HiddenApps} holds the Hidden games row's data and
 * {@link Backdrop} paints the background. The shortcut editor opens over the page as a
 * {@link SettingsOverlay}, which gets the keys, the pad's motion, Back and the legend
 * first while it is up.
 *
 * UI only: nothing here runs while a stream is on.
 */
public final class ClueSettingsPage {
    /**
     * A preference extra: why a row this device cannot use is off. The row shows it in place of
     * its description.
     */
    public static final String EXTRA_UNAVAILABLE = "com.clue.EXTRA_UNAVAILABLE";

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
    private int swallowUp = KeyEvent.KEYCODE_UNKNOWN; // the key whose press only brought the focus back
    private RowView legendRow; // the row the legend describes
    // A row opened another screen (browser, file picker, language page) or a dialog: a second A
    // that arrives before it takes over does nothing
    private boolean launching;
    private boolean dialogUp;
    private final Runnable launchTimeout = this::launchTimedOut;
    // A shortcut editor, open over the page (null: none), and the row that opened it
    private SettingsOverlay overlay;
    // The Controller section's live controller on top (null on the other sections), and the pad it shows
    // Focused, the card holds the pad: every button and stick only shows there, until B is held
    // (LIVE_HOLD_MS) or Back comes from something else
    private ControllerView live;
    private View liveCard;
    private StickGauge leftGauge, rightGauge;
    private final PadInput livePad = new PadInput();
    // Its gyro strip, shown while gyro aiming is on: it runs here as in a stream
    private GyroGauge gyroGauge;
    private GyroAim gyroAim;
    private GyroSettings gyroShown;
    private SensorManager padGyro;   // the pad's gyroscope it found (null: none)
    private String padGyroName;
    private int padGyroVendor;
    private int gyroPadFor = -2;     // the pad it last looked for one with
    private long liveHoldStart; // when B went down in the card (0: it isn't held)
    private int liveHoldKey; // B, or a pad's Back key (its Select on most): the held key, ringed on its button
    private final Runnable liveHoldTick = this::liveHoldTick;
    private static final long LIVE_HOLD_MS = 1000;
    private RowView overlayRow;
    // The slider row A put in editing: Left and Right move it, nothing else leaves it; B or A ends it
    private RowView editing;
    private int editRepeatDir; // the hat held while editing (-1, 1; 0: none)
    private final Runnable editRepeat = this::editRepeatTick;

    // The current PC, and its hidden games (built once the PC is known)
    private String hostUuid;
    private HiddenApps hidden;
    private final RowText text;

    static final class RowView {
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
        boolean numSized; // num is as wide as its widest value
        boolean open; // a step-out grew from its pill
    }

    public ClueSettingsPage(Activity activity, FrameLayout root, Host host) {
        this.a = activity;
        this.root = root;
        this.host = host;
        this.text = new RowText(activity);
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
                if (!opening()) {
                    HelpLauncher.launchSetupGuide(a);
                    opened();
                }
            }

            @Override
            public void onSearch() {
                // Search finds games: there is nothing to search on this screen
            }

            @Override
            public void onHost(View chip) {
                // The PC menu lives on Home and the Library
            }

            @Override
            public void onPower(View button) {
                // The power menu needs the launcher (the PC's state, its confirms): Settings closes
                // onto it and it opens there. Before, the button showed here and did nothing.
                if (leaving) {
                    return;
                }
                TopBar.openPowerOnReturn();
                if (a.getIntent().getBooleanExtra(EXTRA_OVER_PAGE, false)) {
                    leaveBack();
                } else {
                    leaveTo(TopBar.launcherTab());
                }
            }
        });
        // Search and the PC chip do nothing here: they show, but the controller passes them by
        bar.search().setFocusable(false);
        bar.host().setFocusable(false);
        legend = new ClueLegend(root);

        root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus, newFocus) -> onFocus(newFocus));
        loadHost();
        hidden = new HiddenApps(a, main, hostUuid);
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
        if (r.type == ClueSettingsSpec.SHORTCUT) {
            return true;
        }
        switch (r.key) {
            case ClueSettingsSpec.KEY_HIDDEN:
            case ClueSettingsSpec.KEY_VERSION:
            case ClueSettingsSpec.KEY_HELP:
            case ClueSettingsSpec.KEY_SHORTCUTS_RESET:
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
            item.setFocusedByDefault(i == current); // where a D-pad press after a touch brings the focus
            item.setOnClickListener(v -> {
                boolean same = index == current;
                selectSection(index);
                // A on a section goes into its rows (a tap only selects it): the one last on when it
                // is the section showing, its first otherwise
                if (!v.isInTouchMode() && !rows.isEmpty()) {
                    View back = same ? content.findViewById(v.getNextFocusRightId()) : null;
                    (back != null ? back : rows.get(0).view).requestFocus();
                } else if (v.isInTouchMode()) {
                    // A tap leaves the focus (unseen) where the pad last had it, often another
                    // section: the next D-pad press would show that one. Nothing focused, that press
                    // brings the focus to this section instead (dispatchKey).
                    View f = a.getCurrentFocus();
                    if (f != null) {
                        f.clearFocus();
                    }
                    legendRow = null; // the hints go back to the section list's, not a row of the last section
                    updateLegend();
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
        from.setFocusedByDefault(false);
        to.setSelected(true);
        to.setFocusedByDefault(true);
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
        stopEditing();
        stopGyro();
        live = null;
        liveCard = null;
        leftGauge = rightGauge = null;
        liveHoldStart = 0;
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

        if ("controller".equals(s.id)) {
            addLiveController();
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

    // ---------- the Controller section's live controller ----------

    // On top of the section, above its rows: the pad as it moves now, a large gauge for each stick with
    // its dead zone (the sliders below resize them). Up from the first row focuses it, and the pad is
    // then only tested there; until then it only watches, and the pad still moves through the rows.
    private void addLiveController() {
        live = new ControllerView(a);
        livePad.clear();
        leftGauge = new StickGauge(a, a.getString(R.string.clue_live_stick_left), "LT");
        rightGauge = new StickGauge(a, a.getString(R.string.clue_live_stick_right), "RT");
        LinearLayout card = new LinearLayout(a);
        card.setId(View.generateViewId());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(ClueUi.states(ClueUi.round(ClueUi.SURFACE, ClueUi.dpf(a, 16), ClueUi.STROKE, Math.max(1, dp(1))),
                ClueUi.round(ClueUi.SURFACE, ClueUi.dpf(a, 16), ClueUi.ACCENT, dp(2)), null, 160, 160));
        card.setFocusable(true);
        LinearLayout pad = new LinearLayout(a);
        pad.setOrientation(LinearLayout.HORIZONTAL);
        pad.addView(leftGauge, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        pad.addView(live, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3f));
        pad.addView(rightGauge, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        card.addView(pad, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(252)));
        gyroGauge = new GyroGauge(a);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(112));
        gl.topMargin = dp(14);
        card.addView(gyroGauge, gl);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        content.addView(card, lp);
        liveCard = card;
        startGyro();
        updateLive();
    }

    // ---------- the live controller's gyro strip ----------

    private void startGyro() {
        SensorManager tablet = (SensorManager) a.getSystemService(Context.SENSOR_SERVICE);
        gyroPadFor = -2;
        findPadGyro();
        gyroAim = new GyroAim(a, main, tablet, new GyroAim.Output() {
            @Override
            public void gyroMouse(short dx, short dy) {
                if (gyroGauge != null) {
                    gyroGauge.addMouse(dx, dy);
                }
            }

            @Override
            public void gyroStick() {
                if (gyroGauge != null && gyroAim != null) {
                    gyroGauge.setStick(gyroAim.stick());
                }
            }

            @Override
            public SensorManager padSensors() {
                return padGyro;
            }

            @Override
            public int padVendor() {
                return padGyroVendor;
            }
        });
        gyroAim.setPreview((yaw, pitch, speed, aiming) -> {
            if (gyroGauge != null && gyroAim != null) {
                gyroGauge.setMotion(yaw, pitch, speed, aiming, gyroAim.calibrated());
            }
        });
        gyroShown = gyroAim.settings();
        gyroGauge.setMouse(gyroShown.mouse);
        gyroAim.setPaused(!a.hasWindowFocus());
        listenPads(true);
    }

    // A pad came or went: the strip may move to its gyroscope, or back to the tablet's
    private final InputManager.InputDeviceListener padsChanged = new InputManager.InputDeviceListener() {
        @Override
        public void onInputDeviceAdded(int id) {
            padsChanged();
        }

        @Override
        public void onInputDeviceRemoved(int id) {
            padsChanged();
        }

        @Override
        public void onInputDeviceChanged(int id) {
            padsChanged();
        }
    };

    private void padsChanged() {
        if (gyroAim == null) {
            return;
        }
        gyroPadFor = livePad.deviceId;
        findPadGyro();
        gyroAim.refreshSource();
        updateGyro();
    }

    private boolean listeningPads;

    // While the strip shows and the screen is resumed
    private void listenPads(boolean on) {
        if (on != listeningPads) {
            listeningPads = on;
            InputManager im = a.getSystemService(InputManager.class);
            if (on) {
                im.registerInputDeviceListener(padsChanged, main);
            } else {
                im.unregisterInputDeviceListener(padsChanged);
            }
        }
    }

    private void stopGyro() {
        if (gyroAim != null) {
            listenPads(false);
            gyroAim.setPreview(null);
            gyroAim.stop();
        }
        gyroAim = null;
        gyroGauge = null;
        padGyro = null;
        padGyroName = null;
    }

    /** The settings changed (any row): gyro aiming takes them only when they did. */
    private void applyGyro() {
        if (gyroAim == null) {
            return;
        }
        GyroSettings s = GyroSettings.load(a);
        if (!s.sameAs(gyroShown)) {
            gyroShown = s;
            gyroAim.apply(s);
            gyroGauge.setMouse(s.mouse);
        }
    }

    // A pad with a gyroscope, as a stream finds one (ControllerHandler): Android 12 only for Sony and
    // Nintendo pads (its InputDeviceSensorManager can crash otherwise), and only with the pad's motion
    // sensors allowed. The pad last used first.
    private void findPadGyro() {
        padGyro = null;
        padGyroName = null;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || !android.preference.PreferenceManager.getDefaultSharedPreferences(a)
                        .getBoolean("checkbox_gamepad_motion_sensors", true)) {
            return;
        }
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (!PadInput.isPad(d) || (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                    && d.getVendorId() != 0x054c && d.getVendorId() != 0x057e)) {
                continue;
            }
            SensorManager sm = d.getSensorManager();
            if (sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null && (padGyro == null || id == livePad.deviceId)) {
                padGyro = sm;
                padGyroName = d.getName();
                padGyroVendor = d.getVendorId();
            }
        }
    }

    /** The pad's buttons go to gyro aiming, and the strip says what it does. */
    private void updateGyro() {
        if (gyroAim == null) {
            return;
        }
        if (livePad.deviceId != gyroPadFor) {
            gyroPadFor = livePad.deviceId;
            findPadGyro();
            gyroAim.refreshSource();
        }
        gyroAim.onButtons(livePad.mask());
        GyroSettings s = gyroShown;
        boolean listening = gyroAim.from() != GyroAim.FROM_NONE;
        String source = gyroAim.from() == GyroAim.FROM_PAD ? a.getString(R.string.clue_live_gyro_pad, padGyroName)
                : a.getString(R.string.clue_live_gyro_tablet);
        boolean aiming = gyroAim.active();
        // While gyro aiming is on, held button or not (with no gyroscope yet, it says it waits for one)
        boolean show = s.on;
        if (show != (gyroGauge.getVisibility() == View.VISIBLE)) {
            gyroGauge.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) {
                gyroGauge.setAlpha(0f);
                gyroGauge.animate().alpha(1f).setDuration(160).setInterpolator(ClueUi.EASE).start();
            }
        }
        String button = gyroButtonName(s.button);
        String state;
        if (!listening) {
            state = a.getString(R.string.clue_live_gyro_waiting);
        } else if (GyroSettings.MODE_ALWAYS.equals(s.mode)) {
            state = a.getString(R.string.clue_live_gyro_aiming);
        } else if (GyroSettings.MODE_PAUSE.equals(s.mode)) {
            state = a.getString(aiming ? R.string.clue_live_gyro_pause : R.string.clue_live_gyro_paused, button);
        } else if (aiming) {
            state = a.getString(R.string.clue_live_gyro_aiming);
        } else {
            state = a.getString(GyroSettings.MODE_TOGGLE.equals(s.mode) ? R.string.clue_live_gyro_toggle
                    : R.string.clue_live_gyro_hold, button);
        }
        gyroGauge.setText(source, state, listening, aiming);
    }

    private String gyroButtonName(int button) {
        String[] names = a.getResources().getStringArray(R.array.clue_gyro_button_names);
        for (int i = 0; i < GyroSettings.BUTTONS.length && i < names.length; i++) {
            if (GyroSettings.BUTTONS[i] == button) {
                return names[i];
            }
        }
        return names[0];
    }

    // ---------- a held slider ----------

    private void startEditing(RowView rv) {
        if (editing != null) {
            stopEditing();
        }
        editing = rv;
        rv.slider.setEditing(true);
        updateLegend();
    }

    private void stopEditing() {
        if (editing == null) {
            return;
        }
        if (editing.slider != null) {
            editing.slider.setEditing(false);
        }
        editing = null;
        editRepeatDir = 0;
        scroll.removeCallbacks(editRepeat);
        updateLegend();
    }

    // The hat held while editing moves on, as a held key repeats
    private void editRepeatTick() {
        if (editing == null || editRepeatDir == 0) {
            return;
        }
        nudge(editing, editRepeatDir);
        scroll.postDelayed(editRepeat, 60);
    }

    /** Keys while a slider is held: Left and Right move it, B or A lets it go, nothing else moves. */
    private boolean editKey(KeyEvent e) {
        if (focusedRow() != editing) {
            stopEditing(); // the focus moved without us (a touch)
            return false;
        }
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) {
                    nudge(editing, e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_BACK:
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    stopEditing();
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (down && e.getRepeatCount() == 0) {
                    stopEditing();
                    swallowUp = e.getKeyCode(); // its release must not click the row again
                }
                return true;
            default:
                return true; // Up, Down, the bumpers: the slider keeps the focus
        }
    }

    /** Whether the live controller holds the pad (its card has focus). */
    private boolean liveLocked() {
        return liveCard != null && liveCard.isFocused();
    }

    /** In the held card: B (or a pad's Back) held LIVE_HOLD_MS leaves it, with a ring on it; Back from anything else at once. */
    private boolean liveKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean pad = PadInput.isPad(e.getDevice());
        if (!pad && (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE)) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                leaveLive();
            }
            return true;
        }
        if (pad && (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                liveHoldStart = android.os.SystemClock.uptimeMillis();
                liveHoldKey = code;
                live.removeCallbacks(liveHoldTick);
                live.postOnAnimation(liveHoldTick);
            } else if (e.getAction() == KeyEvent.ACTION_UP) {
                stopLiveHold();
            }
        }
        return true; // everything else is only shown
    }

    private void liveHoldTick() {
        if (liveHoldStart == 0 || live == null || !liveLocked()) {
            stopLiveHold();
            return;
        }
        float f = (android.os.SystemClock.uptimeMillis() - liveHoldStart) / (float) LIVE_HOLD_MS;
        if (f >= 1f) {
            swallowUp = liveHoldKey; // its release must not step back from the row
            leaveLive();
            return;
        }
        live.setHold(liveHoldKey == KeyEvent.KEYCODE_BUTTON_B ? com.limelight.nvstream.input.ControllerPacket.B_FLAG
                : com.limelight.nvstream.input.ControllerPacket.BACK_FLAG, f);
        live.postOnAnimation(liveHoldTick);
    }

    private void stopLiveHold() {
        liveHoldStart = 0;
        if (live != null) {
            live.removeCallbacks(liveHoldTick);
            live.setHold(0, 0);
        }
    }

    /** Out of the held card, to the first row. */
    private void leaveLive() {
        stopLiveHold();
        if (!rows.isEmpty()) {
            rows.get(0).view.requestFocus();
        }
    }

    private void updateLive() {
        if (live == null) {
            return;
        }
        Preference l = host.find(com.limelight.preferences.PreferenceConfiguration.LEFT_DEADZONE_PREF_STRING);
        Preference r = host.find(com.limelight.preferences.PreferenceConfiguration.RIGHT_DEADZONE_PREF_STRING);
        float ldz = l instanceof SeekBarPreference ? ((SeekBarPreference) l).getValue() / 100f : 0.07f;
        float rdz = r instanceof SeekBarPreference ? ((SeekBarPreference) r).getValue() / 100f : 0.07f;
        live.setDeadzones(ldz, rdz);
        leftGauge.setDeadzone(ldz);
        rightGauge.setDeadzone(rdz);
        leftGauge.setState(livePad.lx, livePad.ly, livePad.lt);
        rightGauge.setState(livePad.rx, livePad.ry, livePad.rt);
        Preference flip = host.find("checkbox_flip_face_buttons");
        live.setFlipped(flip instanceof TwoStatePreference && ((TwoStatePreference) flip).isChecked());
        live.setHint(liveLocked() ? a.getString(R.string.clue_live_hold) : null);
        live.setState(livePad.mask(), livePad.lx, livePad.ly, livePad.rx, livePad.ry, livePad.lt, livePad.rt);
        if (livePad.deviceName != null) {
            live.setMessage(null, null);
            live.setDevice(livePad.deviceName);
        } else if (PadInput.anyPad()) {
            live.setMessage(a.getString(R.string.clue_live_move), null);
        } else {
            live.setMessage(a.getString(R.string.clue_test_connect), a.getString(R.string.clue_test_connect_sub));
        }
        updateGyro();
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
            v.setNextFocusLeftId(nav.getId());
            v.setNextFocusRightId(v.getId());
            if (i == 0) {
                v.setNextFocusUpId(liveCard != null ? liveCard.getId() : R.id.clue_tab_settings);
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
        if (rv.pref != null && !rv.pref.isEnabled() && rv.pref.peekExtras() != null
                && rv.pref.peekExtras().getString(EXTRA_UNAVAILABLE) != null) {
            sub = rv.pref.peekExtras().getString(EXTRA_UNAVAILABLE);
        }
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
                // The knob at the minimum sits half past its left edge (the -9dp margin): neither clips it
                s.setClipChildren(false);
                row.setClipChildren(false);
                rv.slider = new SettingsSlider(a);
                rv.slider.setOnDrag(f -> drag(rv, f));
                // The view keeps the knob's half past each end of the 168dp track
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.leftMargin = -dp(9);
                s.addView(rv.slider, tlp);
                rv.num = ClueUi.text(a, 14, ClueUi.TEXT, 500);
                rv.num.setGravity(Gravity.END);
                rv.num.setEllipsize(null);
                rv.num.setMinWidth(dp(64)); // 64dp at least, right-aligned; refreshAll widens it to the widest value
                rv.num.setFontFeatureSettings("tnum"); // digits of one width: 295 and 300 line up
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
            if (has) {
                // Left goes to the section list; Right from it comes back here, not to the first row
                for (View item : navItems) {
                    item.setNextFocusRightId(v.getId());
                }
            }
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

    /** Redraws every row from its preference, as after a change made outside the page. */
    public void refresh() {
        refreshAll(false);
        updateLegend(); // a switch's hint follows its value (the microphone once its permission is granted)
    }

    private void refreshAll(boolean animate) {
        for (RowView rv : rows) {
            refresh(rv, animate);
        }
        applyGyro(); // the gyro rows change what its gyro strip does
        updateLive(); // the dead-zone sliders resize its circles
        if (summaryValue != null) {
            summaryValue.setText(text.summary(host));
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
                if ("checkbox_flip_face_buttons".equals(r.key)) {
                    updateLive(); // the face buttons' letters
                }
                break;
            case ClueSettingsSpec.SLIDER: {
                SeekBarPreference sp = (SeekBarPreference) rv.pref;
                int v = sp.getValue();
                rv.slider.setFraction((v - sp.getMin()) / (float) Math.max(1, sp.getMax() - sp.getMin()), animate);
                if (!rv.numSized) {
                    rv.numSized = true;
                    // As wide as its widest value, so the track doesn't shift as the value changes
                    float wide = Math.max(rv.num.getPaint().measureText(RowText.sliderText(sp, sp.getMax())),
                            rv.num.getPaint().measureText(RowText.sliderText(sp, sp.getMin())));
                    rv.num.setMinWidth(Math.max(dp(64), (int) Math.ceil(wide)));
                }
                rv.num.setText(RowText.sliderText(sp, v));
                break;
            }
            case ClueSettingsSpec.CHOICE:
                rv.pillText.setText(text.choiceText(rv));
                break;
            case ClueSettingsSpec.HIDDEN: {
                int n = hidden.hiddenIds().size();
                rv.pillText.setText(n > 0 ? a.getResources().getQuantityString(R.plurals.clue_settings_hidden_count, n, n)
                        : a.getString(R.string.clue_settings_hidden_none));
                break;
            }
            case ClueSettingsSpec.SHORTCUT:
                rv.pillText.setText(r.action == Shortcuts.MENU && !ShortcutEditor.menuOn(prefs())
                        ? a.getString(R.string.clue_shortcut_menu_off)
                        : ShortcutEditor.summary(a, Shortcuts.load(prefs(), r.action)));
                break;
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
        if (leaving || opening() || !enabled(rv)) {
            return;
        }
        if (rv.view.isInTouchMode()) {
            legendRow = rv; // a tapped row holds no focus: the legend describes it
        }
        ClueSettingsSpec.Row r = rv.row;
        switch (r.type) {
            case ClueSettingsSpec.SLIDER:
                // A holds the slider (a finger drags it instead); A again lets it go
                if (!rv.view.isInTouchMode()) {
                    if (editing == rv) {
                        stopEditing();
                    } else {
                        startEditing(rv);
                    }
                }
                break;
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
                    opened();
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
            case ClueSettingsSpec.SHORTCUT:
                openOverlay(rv, new ShortcutEditor(a, legend, r.action, () -> refreshAll(true)));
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
        } else if (ClueSettingsSpec.KEY_SHORTCUTS_RESET.equals(key)) {
            confirm(a.getString(R.string.clue_shortcuts_reset_title), a.getString(R.string.clue_shortcuts_reset_text),
                    a.getString(R.string.clue_shortcuts_reset_action), () -> {
                        Shortcuts.reset(prefs());
                        refreshAll(true);
                    });
        } else if (ClueSettingsSpec.KEY_HELP.equals(key)) {
            HelpLauncher.launchSetupGuide(a);
            opened();
        } else if (rv.pref instanceof WebLauncherPreference) {
            ((WebLauncherPreference) rv.pref).onClick();
            opened();
        } else if (rv.pref != null && rv.pref.getOnPreferenceClickListener() != null) {
            // Import custom keys: the fragment opens the file picker and reads the file
            rv.pref.getOnPreferenceClickListener().onPreferenceClick(rv.pref);
            opened();
        }
    }

    private boolean opening() {
        return launching || dialogUp;
    }

    // Another screen was asked for: until it is up and back (onResume, the window's focus), or
    // a second has passed with nothing over this one
    private void opened() {
        launching = true;
        main.removeCallbacks(launchTimeout);
        main.postDelayed(launchTimeout, 1000);
    }

    private void launchTimedOut() {
        // Nothing came over the page (no app took the intent): A works again
        if (a.hasWindowFocus()) {
            launching = false;
        }
    }

    /** From the activity's onWindowFocusChanged: back from the screen a row opened. */
    public void onWindowFocusChanged(boolean hasFocus) {
        if (hasFocus) {
            launching = false;
        }
        if (gyroAim != null) {
            gyroAim.setPaused(!hasFocus); // the gyro strip listens only while the screen is in front
            updateGyro();
        }
    }

    /** From onPause: the gyro strip lets its sensors (and the pads' comings and goings) go. */
    public void onPause() {
        if (gyroAim != null) {
            gyroAim.setPaused(true);
            listenPads(false);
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
        final String[] labels = text.choiceLabels(rv), values = text.choiceValues(rv);
        int cur = RowText.indexOf(values, ((ListPreference) rv.pref).getValue());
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
        final List<Integer> ids = new ArrayList<>(hidden.hiddenIds());
        if (ids.isEmpty()) {
            info(a.getString(R.string.clue_settings_hidden), a.getString(R.string.clue_settings_hidden_empty));
            return;
        }
        List<View> items = new ArrayList<>();
        for (int id : ids) {
            String name = hidden.name(id);
            items.add(hiddenRow(name != null ? name : a.getString(R.string.clue_settings_hidden_unknown, id)));
        }
        stepOut(rv, items, 300, 0, index -> {
            hidden.unhide(ids.get(index));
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

    // A shortcut editor over the page: it takes the keys, the motion, Back and the
    // legend until it closes, then the row that opened it has the focus again
    private void openOverlay(RowView rv, SettingsOverlay o) {
        if (overlay != null) {
            return;
        }
        overlay = o;
        overlayRow = rv;
        o.show(root, closed -> {
            if (overlay != closed) {
                return;
            }
            overlay = null;
            if (rows.contains(overlayRow)) {
                overlayRow.view.requestFocus();
            } else if (!navItems.isEmpty()) {
                navItems.get(current).requestFocus();
            }
            overlayRow = null;
            refreshAll(false);
            updateLegend();
        });
    }

    private android.content.SharedPreferences prefs() {
        return android.preference.PreferenceManager.getDefaultSharedPreferences(a);
    }

    private void confirm(String title, String text, String action, final Runnable onAction) {
        shown(ClueDialog.confirm(a, title, text, action, true, onAction, null));
    }

    /** A Clue dialog with an OK, the dialog's legend while it is up (also for StreamSettings' warnings). */
    public void info(String title, String text) {
        shown(ClueDialog.show(a, title, text, null, new CharSequence[]{a.getString(R.string.clue_settings_ok)}, null));
    }

    // A dialog is up: its legend until it closes
    private void shown(AlertDialog d) {
        dialogUp = true; // a second A before it takes the focus opens no second one
        d.setOnDismissListener(x -> {
            dialogUp = false;
            updateLegend();
        });
        setLegend(hint("B", R.string.clue_settings_legend_back, null), hint("A", R.string.clue_settings_legend_select, null));
    }

    // ---------- moving: keys, back, leaving ----------

    /** From the activity's dispatchKeyEvent, first. True when the key was used here. */
    public boolean dispatchKey(KeyEvent e) {
        if (leaving) {
            return true;
        }
        if (live != null && overlay == null && livePad.onKey(e)) {
            updateLive(); // only watched: the key goes on as below, unless the card holds the pad
        }
        int code = e.getKeyCode();
        // A key held when an overlay closed: the rest of its press does nothing here
        if (code == swallowUp && swallowUp != KeyEvent.KEYCODE_UNKNOWN) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                swallowUp = KeyEvent.KEYCODE_UNKNOWN;
                return true;
            }
            if (e.getRepeatCount() > 0) {
                return true;
            }
        }
        if (overlay != null) {
            if (overlay.dispatchKey(e)) {
                return true;
            }
            if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    overlay.back();
                }
                return true;
            }
            // The editor moves and clicks through its views; X, Y, LB, RB and Start mean nothing there
            return StepOut.isUnusedPadKey(code);
        }
        if (liveLocked()) {
            return liveKey(e);
        }
        if (editing != null) {
            return editKey(e);
        }
        if (StepOut.dispatchKey(root, e)) {
            return true;
        }
        if (SettingsKeys.unused(code)) {
            return true; // X, Y and Start: nothing the legend shows
        }
        if (StepOut.isOpen(root)) {
            return false; // the step-out's own keys
        }
        // After a touch nothing holds focus: the first D-pad or A press brings it back to the
        // current section (the window would pick the first section, and A did nothing), and its
        // key up goes with it (swallowUp, above)
        if (e.getAction() == KeyEvent.ACTION_DOWN && a.getCurrentFocus() == null
                && SettingsKeys.bringsFocusBack(code) && !navItems.isEmpty()) {
            navItems.get(current).requestFocusFromTouch();
            swallowUp = code;
            return true;
        }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT: {
                // A slider not held by A doesn't move, and Left doesn't leave it for the section list
                // either: there the next Up or Down would change the section (it follows focus)
                RowView f = focusedRow();
                return f != null && f.slider != null;
            }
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
            default:
                return false;
        }
    }

    /**
     * From the activity's dispatchGenericMotionEvent: a recording shortcut editor, or the live
     * controller, reads the pad's sticks, triggers and hat. True when it used the event (nothing navigates with it).
     */
    public boolean dispatchMotion(MotionEvent e) {
        if (overlay != null) {
            return overlay.dispatchMotion(e);
        }
        if (editing != null) {
            // A held slider keeps the sticks (the live controller still shows them) and moves on the hat
            if (livePad.onMotion(e)) {
                updateLive();
                int hat = livePad.buttons & (com.limelight.nvstream.input.ControllerPacket.LEFT_FLAG | com.limelight.nvstream.input.ControllerPacket.RIGHT_FLAG);
                int dir = hat == com.limelight.nvstream.input.ControllerPacket.LEFT_FLAG ? -1 : hat == com.limelight.nvstream.input.ControllerPacket.RIGHT_FLAG ? 1 : 0;
                if (dir != editRepeatDir) {
                    editRepeatDir = dir;
                    scroll.removeCallbacks(editRepeat);
                    if (dir != 0) {
                        nudge(editing, dir);
                        scroll.postDelayed(editRepeat, 350);
                    }
                }
                return true;
            }
            return false;
        }
        if (live != null && livePad.onMotion(e)) {
            updateLive();
            // The held card keeps the sticks and the hat; elsewhere they still move through the rows
            return liveLocked();
        }
        return false;
    }

    /**
     * B / Back (an open overlay's first): from the rows to the current section, from anywhere else to Home, or back to the
     * launcher page Settings was opened over ({@link #EXTRA_OVER_PAGE}).
     */
    public void back() {
        if (leaving) {
            return;
        }
        if (overlay != null) {
            overlay.back();
            return;
        }
        if (liveLocked()) {
            leaveLive(); // the system's Back: out of the held controller, not out of Settings
            return;
        }
        if (editing != null) {
            stopEditing(); // the system's Back lets the slider go
            return;
        }
        View f = a.getCurrentFocus();
        if (f != null && isInside(f, scroll)) {
            navItems.get(current).requestFocus();
            return;
        }
        leaveBack();
    }

    // B from the section list. Opened over a launcher page, Settings just closes onto it: going
    // Home switched the launcher's tab underneath and closed the game page it came from
    private void leaveBack() {
        if (!a.getIntent().getBooleanExtra(EXTRA_OVER_PAGE, false)) {
            leaveTo(TopBar.HOME);
            return;
        }
        if (leaving) {
            return;
        }
        leaving = true;
        a.finish();
    }

    // The rows' B hint: back to the current section, also when a touch left nothing focused
    private void backToSections() {
        if (leaving || navItems.isEmpty()) {
            return;
        }
        View nav = navItems.get(current);
        if (!nav.requestFocus()) {
            nav.requestFocusFromTouch();
        }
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
        launching = false;
        if (gyroAim != null) {
            gyroAim.setPaused(!a.hasWindowFocus()); // a resume that kept the focus brings no focus change
            listenPads(true);
            padsChanged(); // a pad may have come or gone meanwhile
        }
        if (!rows.isEmpty()) {
            refreshAll(false);
            updateLegend();
        }
        hidden.loadHiddenNames();
    }

    // Where the screen was when Android recreated it (a language change on Android 13+)
    private static final String STATE_SECTION = "com.clue.settings.SECTION", STATE_ROW = "com.clue.settings.ROW";
    private boolean restored;
    private String restoreRow;

    /** From onSaveInstanceState: the section and the row the user was on. */
    public void saveState(Bundle out) {
        if (current < sections.size()) {
            out.putString(STATE_SECTION, sections.get(current).id);
        }
        RowView rv = focusedRow();
        if (rv == null && a.getCurrentFocus() == null && rows.contains(legendRow)) {
            rv = legendRow; // the row a tap opened the language page from
        }
        if (rv != null) {
            out.putString(STATE_ROW, rv.row.key);
        }
    }

    /**
     * From onCreate, before the first {@link #build}: a recreated screen (a language change)
     * comes back to the same section and row instead of where the launcher opened it.
     */
    public void restoreState(Bundle in) {
        if (in == null || in.getString(STATE_SECTION) == null) {
            return;
        }
        restored = true;
        lastSection = in.getString(STATE_SECTION);
        restoreRow = in.getString(STATE_ROW);
    }

    /** First focus: the current section, or the Settings tab when the launcher asked for it. */
    public void focusStart(final boolean onTab) {
        // Once the window is attached, so the focus (and the legend that follows it) take
        root.post(() -> {
            View target = onTab && !restored ? bar.tab(TopBar.SETTINGS) : navItems.isEmpty() ? null : navItems.get(current);
            for (RowView rv : rows) {
                if (rv.row.key.equals(restoreRow)) {
                    target = rv.view;
                }
            }
            restored = false;
            restoreRow = null;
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
        if (editing != null && f != editing.view) {
            stopEditing(); // a touch moved the focus
        }
        if (liveCard != null) {
            if (f != liveCard) {
                stopLiveHold();
            }
            updateLive(); // its hint shows while it holds the pad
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
        if (overlay != null) {
            overlay.updateLegend();
            return;
        }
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
        if (liveLocked()) {
            setLegend(hint("B", R.string.clue_live_legend_leave, this::leaveLive));
            return;
        }
        RowView rv = focusedRow();
        if (rv == null && f == null && root.isInTouchMode() && rows.contains(legendRow)) {
            // A touch cleared the focus: the hints stay on the row they described. Rebuilding them
            // under the finger dropped the tap on a hint.
            rv = legendRow;
        }
        legendRow = rv;
        if (rv != null) {
            // Bound to the row, not the focus, which a tap on the legend clears
            final RowView row = rv;
            ClueLegend.Hint back = hint("B", R.string.clue_settings_legend_back, this::backToSections);
            int type = rv.row.type;
            if (type == ClueSettingsSpec.SLIDER && editing == rv) {
                setLegend(hint("↔", R.string.clue_settings_legend_adjust, null), hint("B", R.string.clue_settings_legend_done, this::stopEditing));
            } else if (type == ClueSettingsSpec.SLIDER && enabled(rv)) {
                setLegend(back, hint("A", R.string.clue_settings_legend_adjust, () -> {
                    if (rows.contains(row)) {
                        startEditing(row);
                    }
                }));
            } else if (type == ClueSettingsSpec.SLIDER) {
                setLegend(back);
            } else if (type == ClueSettingsSpec.INFO || !enabled(rv)) {
                setLegend(back);
            } else {
                int label = type == ClueSettingsSpec.SWITCH
                        ? (checked(rv) ? R.string.clue_settings_legend_turn_off : R.string.clue_settings_legend_turn_on)
                        : type == ClueSettingsSpec.CHOICE || type == ClueSettingsSpec.SHORTCUT ? R.string.clue_settings_legend_change : R.string.clue_settings_legend_open;
                setLegend(back, hint("A", label, () -> {
                    if (rows.contains(row)) {
                        row.view.performClick();
                    }
                }));
            }
            return;
        }
        setLegend(hint("LB", 0, () -> leaveTo(TopBar.LIBRARY)), hint("RB", R.string.clue_settings_legend_tabs, null),
                hint("B", a.getIntent().getBooleanExtra(EXTRA_OVER_PAGE, false) ? R.string.clue_settings_legend_back
                        : R.string.clue_settings_legend_home, this::leaveBack),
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
            // Nothing polls the PC here, so a "checking" dot would pulse for good: it shows dim and
            // still, as it does for a PC that is not known to be on
            bar.setHost(name, state == TopBar.HOST_CHECKING ? TopBar.HOST_ASLEEP : state);
        }
    }

    /** The launcher may pass the PC chip's name and state (TopBar.HOST_*), so the bar matches it exactly. */
    public static final String EXTRA_HOST_NAME = "com.clue.EXTRA_HOST_NAME";
    public static final String EXTRA_HOST_STATE = "com.clue.EXTRA_HOST_STATE";
    /** Opened over a launcher page (the game page's Controller settings): B goes back to it, not Home. */
    public static final String EXTRA_OVER_PAGE = "com.clue.EXTRA_OVER_PAGE";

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
}
