package com.clue.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.clue.ui.ClueLegend;
import com.clue.ui.ClueUi;
import com.clue.ui.StepOut;
import com.limelight.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CLUE: the redesigned launcher's Home and Library tabs (design/mockups/option-1-v2-topbar.html).
 *
 * Home is a fixed-height hero for the focused item over two shelves: Modes (the host's launch
 * modes) and Continue (what was played last, games and apps only). Library is filter pills (All,
 * Favourites, one per store when the host reports stores) over a 7-column grid of covers. The top
 * bar floats over both; Settings is its own screen. The activity owns the data and the actions
 * ({@link Host}); this class only lays out, animates and moves the focus, as the mockup does.
 *
 * UI only: none of this runs while a stream is producing frames.
 */
public final class LauncherHome {
    public static final int KIND_MODE = 0, KIND_APP = 1;
    public static final int STYLE_DESKTOP = 0, STYLE_XBOX = 1, STYLE_SECONDARY = 2;

    /** One thing that can be started: a launch mode or an app from the host's list. */
    public static final class Item {
        public final int kind;
        public final int id;
        public final Object payload;
        public String name;
        /** Modes: what the mode does (the card's second line). */
        public String line;
        /** Modes: which one, by its {@code com.clue.net.LaunchModes} id (the host's app id may differ). */
        public int mode;
        public int style = STYLE_SECONDARY;
        public int icon;
        /** From a host library API when there is one; null hides the badge / chip. */
        public String store;
        public Boolean installed;
        /** The version of the cover a host library API names (null for /appasset): a new one is bound again. */
        public String art;
        public boolean running;
        /** Hidden from the library; listed only while hidden games are shown. */
        public boolean hidden;
        /** Uptime-independent wall clock of the last launch from this client, 0 when never. */
        public long lastPlayed;

        public Item(int kind, int id, Object payload, String name) {
            this.kind = kind;
            this.id = id;
            this.payload = payload;
            this.name = name;
        }

        public String key() {
            return kind + ":" + id;
        }
    }

    /** One row of a step-out menu. */
    public static final class MenuRow {
        final int icon;
        final String label;
        final String sub;
        final boolean check;
        final Runnable action;

        public MenuRow(int icon, String label, String sub, Runnable action) {
            this(icon, label, sub, false, action);
        }

        public MenuRow(int icon, String label, String sub, boolean check, Runnable action) {
            this.icon = icon;
            this.label = label;
            this.sub = sub;
            this.check = check;
            this.action = action;
        }
    }

    public interface Host {
        /** Loads the item's box art into {@code art}; {@code fallback} shows the name when there is none. */
        void bindArt(Item it, ImageView art, TextView fallback);

        void play(Item it);

        void openPage(Item it, View from);

        void setFavourite(Item it, boolean favourite);

        void hide(Item it);

        /** Quits the running item on the PC (after asking). */
        void quit(Item it);

        void search(View anchor);

        void hostMenu(View chip);

        /** The power button: Sleep, Restart, Shut down and Hibernate, as the PC offers them. */
        default void powerMenu(View button) {
        }

        void settings();

        void help();

        void wake();

        /** The hero's update button: the PC's streaming app has an update this device may install. */
        default void updateHost() {
        }

        /**
         * Moves a mode card {@code delta} places along the Modes row (minus its index makes it the
         * first, Home's main mode); the host stores the order and hands Home the new list.
         */
        default void moveMode(Item it, int delta) {
        }
    }

    private static final int COLS = 7;

    private final Activity activity;
    private final Context c;
    private final FrameLayout root;
    private final Host host;
    private final TopBar bar;
    private final ClueLegend legend;
    private final ImageView[] backdrop = new ImageView[2];
    private int frontBackdrop;
    private Object backdropSource;

    // Home
    private final FrameLayout homePage;
    private final LinearLayout heroBody;
    private final HomeViews.FadeFrame shelvesView;
    private final LinearLayout shelvesTrack;
    private final List<Shelf> shelves = new ArrayList<>();
    private Item heroItem;
    private String heroSig = "";
    // CLUE: layoutHero is swapping the hero's content; a tile focused meanwhile is shown after it
    private boolean heroBuilding;
    private Item heroPending;
    private ImageView heroArt;
    private String activeShelf = "modes";
    /** The shelves track's translation, reached or still animating toward. */
    private float snapTarget;
    private final Map<String, String> memory = new LinkedHashMap<>();

    // Library
    private final FrameLayout libraryPage;
    private final LinearLayout libHead;
    private final HomeViews.FadeFrame libView;
    private final FrameLayout libGrid;
    private final List<HomeViews.RingFrame> libCovers = new ArrayList<>();
    private final List<Item> libItems = new ArrayList<>();
    private final List<View> libPills = new ArrayList<>();
    private String libFilter = "all";
    private String libLastKey;
    /** What the Library grid last showed (see libSignature()); it is rebuilt only when that changes. */
    private String libShown;
    /** The filter and search the grid's scroll belongs to. */
    private String libGridView;
    /** The Library head's pills and count last built; when only the filter changes they are kept. */
    private String libHeadShown;
    /** Set after the first onResume: from then on the launcher is drawn when a screen above it closes. */
    private boolean resumedOnce;
    /** Settings asked for a tab other than the one drawn underneath it (showTab). */
    private boolean tabSwapped;
    /**
     * Settings, about to close over this launcher, shows the tab it goes to: the page is then drawn
     * underneath as Settings fades out, so it does not rise again on resume.
     */
    private final TopBar.TabsBelow tabsBelow = t -> {
        showTab(t);
        tabSwapped = false;
    };
    private String query = "";

    // Data
    private List<Item> modes = new ArrayList<>();
    /** LauncherItems.homeSignature of what the shelves show now. */
    private String homeShown;
    private List<Item> recent = new ArrayList<>();
    private List<Item> library = new ArrayList<>();
    private Set<String> favourites = new HashSet<>();
    private String pcName = "";
    // CLUE: the PC's streaming-app update: the hero button's label when Install is offered, or a
    // chip's line while one is under way or failed; both null when there is nothing to show
    private String updateButton, updateLine;
    private boolean asleep, waking;
    // CLUE: not known yet whether the PC is on (the app just opened): neither online nor asleep
    private boolean checking;
    private boolean canWake = true; // asleep with no wake address: offline, and Home says why
    private int tab = TopBar.HOME;
    private boolean instant = true;

    public LauncherHome(Activity activity, FrameLayout root, Host host) {
        this.activity = activity;
        this.c = activity;
        this.root = root;
        this.host = host;
        root.setBackgroundResource(R.drawable.launcher_bg_default);
        root.setClipChildren(false);

        // M6 backdrop: the focused item's art, small, blurred, desaturated and darkened, two layers
        // crossfading in 280ms under the scrim (vivid enough to follow the game: saturate 1.1, brightness .62)
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(1.1f);
        ColorMatrix dark = new ColorMatrix();
        dark.setScale(0.62f, 0.62f, 0.62f, 1f);
        m.postConcat(dark);
        for (int i = 0; i < 2; i++) {
            ImageView v = new ImageView(c);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setAlpha(0f);
            v.setColorFilter(new ColorMatrixColorFilter(m));
            v.setScaleX(1.24f);
            v.setScaleY(1.24f);
            if (Build.VERSION.SDK_INT >= 31) {
                v.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(ClueUi.dpf(c, 60), ClueUi.dpf(c, 60),
                        Shader.TileMode.CLAMP));
            }
            v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            backdrop[i] = v;
        }
        View scrim = new View(c);
        scrim.setBackgroundResource(R.drawable.clue_home_scrim);
        root.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------- Home page ----------
        homePage = new FrameLayout(c);
        homePage.setClipChildren(false);
        root.addView(homePage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout hero = new FrameLayout(c);
        hero.setClipChildren(false);
        hero.setPadding(dp(44), dp(10), dp(32), 0);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(204));
        hlp.topMargin = dp(74);
        homePage.addView(hero, hlp);
        heroBody = new LinearLayout(c);
        heroBody.setOrientation(LinearLayout.HORIZONTAL);
        heroBody.setClipChildren(false);
        hero.addView(heroBody, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        shelvesView = new HomeViews.FadeFrame(c, dp(8), dp(56));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        slp.topMargin = dp(278);
        slp.bottomMargin = dp(60); // the shelves fade out above the button legend (16 + 40 dp)
        homePage.addView(shelvesView, slp);
        shelvesTrack = new LinearLayout(c) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                // Its full height, not what fits on screen: the shelves slide up as focus moves down
                // and the frame around clips and fades the bottom edge
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }
        };
        shelvesTrack.setOrientation(LinearLayout.VERTICAL);
        shelvesTrack.setClipChildren(false);
        shelvesTrack.setPadding(0, 0, 0, dp(150)); // room for the last shelf to snap under the hero
        shelvesView.addView(shelvesTrack, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------- Library page ----------
        libraryPage = new FrameLayout(c);
        libraryPage.setClipChildren(false);
        libraryPage.setVisibility(View.GONE);
        root.addView(libraryPage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        libHead = new LinearLayout(c);
        libHead.setOrientation(LinearLayout.HORIZONTAL);
        libHead.setGravity(Gravity.CENTER_VERTICAL);
        libHead.setClipChildren(false);
        FrameLayout.LayoutParams lhp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        lhp.topMargin = dp(84);
        lhp.leftMargin = dp(44);
        lhp.rightMargin = dp(32);
        libraryPage.addView(libHead, lhp);
        libView = new HomeViews.FadeFrame(c, dp(10), dp(56));
        FrameLayout.LayoutParams lvp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lvp.topMargin = dp(140);
        lvp.bottomMargin = dp(60); // the grid fades out above the button legend, like Home's shelves
        libraryPage.addView(libView, lvp);
        libGrid = new FrameLayout(c) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                // Its full height, not the screen's: the grid slides up as focus moves down, and rows past
                // the screen's height were cut off
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }
        };
        libGrid.setClipChildren(false);
        libView.addView(libGrid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------- top bar and legend ----------
        bar = new TopBar(activity, root, TopBar.HOME, new TopBar.Listener() {
            @Override
            public void onTab(int t) {
                goTab(t, false);
            }

            @Override
            public void onHelp() {
                host.help();
            }

            @Override
            public void onSearch() {
                host.search(bar.search());
            }

            @Override
            public void onHost(View chip) {
                host.hostMenu(chip);
            }

            @Override
            public void onPower(View button) {
                host.powerMenu(button);
            }
        });
        legend = new ClueLegend(root);
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((o, n) -> onFocus(n));
        TopBar.setPageBelow(homePage);
        TopBar.setTabsBelow(tabsBelow);
    }

    private int dp(float v) {
        return ClueUi.dp(c, v);
    }

    public TopBar topBar() {
        return bar;
    }

    public int tab() {
        return tab;
    }

    /** Set once the first frame is drawn: until then the backdrop appears without a fade. */
    public void setInstant(boolean on) {
        instant = on;
    }

    // ---------- data ----------

    public void setPc(String name, boolean isAsleep, boolean isWaking) {
        setPc(name, isAsleep, isWaking, true);
    }

    /**
     * {@code wakeable}: the PC can be woken from here (it has a wake address). Asleep without one,
     * Home shows it offline and says why, with no Wake button.
     */
    public void setPc(String name, boolean isAsleep, boolean isWaking, boolean wakeable) {
        setPc(name, isAsleep, isWaking, wakeable, false);
    }

    /**
     * {@code isChecking}: not known yet whether the PC is on (the app just opened and its first poll
     * hasn't answered). The PC chip pulses and says "Checking…", and Play waits; the tiles don't
     * fade, so an online PC answering a moment later changes nothing else.
     */
    public void setPc(String name, boolean isAsleep, boolean isWaking, boolean wakeable, boolean isChecking) {
        boolean nowChecking = isChecking && !isAsleep;
        boolean changed = !name.equals(pcName) || isAsleep != asleep || isWaking != waking || wakeable != canWake
                || nowChecking != checking;
        pcName = name;
        asleep = isAsleep;
        waking = isWaking;
        canWake = wakeable;
        checking = nowChecking;
        bar.setHost(name, checking ? TopBar.HOST_CHECKING : !isAsleep ? TopBar.HOST_ONLINE
                : wakeable ? TopBar.HOST_ASLEEP : TopBar.HOST_OFFLINE);
        if (changed) {
            rerender();
            // CLUE: the Library's covers fade too (no rebuild: their art stays loaded)
            for (View cover : libCovers) {
                applyOff(cover, asleep);
            }
        }
    }

    /**
     * The PC's streaming-app update (HostUpdateDialogs): {@code button} labels a hero button when
     * Install is offered, else {@code line} shows as a chip; both null show nothing.
     */
    public void setHostUpdate(String button, String line) {
        // CLUE: compare what is stored (no line beside a button), or every poll rebuilds Home and the
        // focused tile loses focus for a moment
        String shownLine = button != null ? null : line;
        if (java.util.Objects.equals(button, updateButton) && java.util.Objects.equals(shownLine, updateLine)) {
            return;
        }
        updateButton = button;
        updateLine = shownLine;
        rerender();
    }

    private boolean cantWake() {
        return asleep && !canWake;
    }

    // The chip for an unreachable PC: asleep, or offline with no wake address
    private View asleepChip() {
        return chip(c.getString(cantWake() ? R.string.clue_pc_offline_no_wake : R.string.clue_pc_asleep), true, true, 0);
    }

    // CLUE: the chip while it isn't known yet whether the PC is on: its dot pulses
    private View checkingChip() {
        return chip(c.getString(R.string.clue_chip_checking, pcName), true, true, 0);
    }

    // CLUE: Play while checking: shown, never focused or pressed, until the PC answers
    private void waitForPc(Button b) {
        b.setEnabled(false);
        b.setFocusable(false);
        b.setAlpha(0.4f);
        b.setElevation(0);
    }

    // The legend's A on an item while the PC is unreachable
    private int asleepLegend() {
        return cantWake() ? R.string.clue_legend_select : R.string.clue_legend_wake;
    }

    /** Replaces the content; focus stays on the same item when it is still there. */
    public void setItems(List<Item> modes, List<Item> recent, List<Item> library, Set<String> favourites) {
        // CLUE: polls hand in the same content as new items; rebuilding Home for them dropped the
        // focus for a moment and redrew the screen for no visible reason
        String shown = LauncherItems.homeSignature(modes, recent, favourites);
        boolean changed = !shown.equals(homeShown);
        homeShown = shown;
        this.library = library;
        this.favourites = favourites;
        if (changed) {
            this.modes = modes;
            this.recent = recent;
            rerender();
        }
        if (tab == TopBar.LIBRARY) {
            refreshLibrary();
        }
    }

    public boolean isFavourite(Item it) {
        return favourites.contains(it.key());
    }

    public void setQuery(String q) {
        query = q == null ? "" : q.trim();
        if (tab != TopBar.LIBRARY) {
            goTab(TopBar.LIBRARY, false);
        }
        libFilter = "all";
        libLastKey = null;
        renderLibrary();
        animateGridIn();
    }

    public String query() {
        return query;
    }

    // ---------- shelves ----------

    private static final class Shelf {
        String id;
        LinearLayout view;
        FrameLayout row;
        LinearLayout track;
        final List<HomeViews.RingFrame> tiles = new ArrayList<>();
        final List<Item> items = new ArrayList<>();
    }

    // Home holds only the modes and Continue; the games themselves live in the Library tab
    // Appends the new shelves; rerender() removes the old views once the focus has moved to the new ones
    private void renderShelves() {
        shelves.clear();
        if (!modes.isEmpty()) {
            addShelf("modes", c.getString(R.string.clue_shelf_modes), false, modes);
        }
        if (!recent.isEmpty()) {
            addShelf("continue", c.getString(R.string.clue_shelf_continue), true, recent);
        }
    }

    private void addShelf(String id, String label, boolean count, List<Item> list) {
        Shelf s = new Shelf();
        s.id = id;
        s.view = new LinearLayout(c);
        s.view.setOrientation(LinearLayout.VERTICAL);
        s.view.setClipChildren(false);
        s.view.setPadding(0, dp(8), 0, 0);
        LinearLayout labelRow = new LinearLayout(c);
        labelRow.setOrientation(LinearLayout.HORIZONTAL);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        labelRow.addView(ClueUi.sectionLabel(c, label));
        if (count) {
            TextView n = ClueUi.sectionLabel(c, String.valueOf(list.size()));
            n.setTypeface(ClueUi.font(500));
            n.setLetterSpacing(0.06f);
            n.setAlpha(0.6f);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.leftMargin = dp(10);
            labelRow.addView(n, nlp);
        }
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18));
        llp.leftMargin = dp(44);
        s.view.addView(labelRow, llp);

        s.row = new FrameLayout(c);
        s.row.setClipChildren(false);
        s.row.setClipToPadding(false);
        s.track = new LinearLayout(c) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                // Its full width, not the screen's: revealInRow() slides it to bring the focused tile in
                super.onMeasure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), heightSpec);
            }
        };
        s.track.setOrientation(LinearLayout.HORIZONTAL);
        s.track.setClipChildren(false);
        s.track.setClipToPadding(false); // the first tile grows 4% on focus, past the 44dp padding
        s.track.setPadding(dp(44), dp(10), dp(44), dp("modes".equals(id) ? 22 : 14));
        s.row.addView(s.track, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        s.view.addView(s.row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < list.size(); i++) {
            Item it = list.get(i);
            HomeViews.RingFrame tile = "modes".equals(id) ? modeCard(it) : continueTile(it);
            final Shelf shelf = s;
            tile.setOnFocus(() -> onShelfItemFocused(shelf, tile));
            tile.setOnClickListener(v -> host.play(it));
            tile.setOnLongClickListener(v -> {
                itemMenu(it, tile);
                return true;
            });
            LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) tile.getLayoutParams();
            if (i > 0) {
                tlp.leftMargin = dp(14);
            }
            s.track.addView(tile, tlp);
            s.tiles.add(tile);
            s.items.add(it);
        }
        shelvesTrack.addView(s.view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shelves.add(s);
    }

    /** Mode cards: the launch buttons' look at card size (Desktop turquoise, Xbox green, the rest secondary). */
    private HomeViews.RingFrame modeCard(Item it) {
        boolean bright = it.style != STYLE_SECONDARY;
        HomeViews.RingFrame card = new HomeViews.RingFrame(c, ClueUi.dpf(c, 12),
                bright ? ClueUi.TEXT : ClueUi.ACCENT, 0, 1.04f);
        card.setLayoutParams(new LinearLayout.LayoutParams(dp(200), dp(92)));
        card.setBackground(modeBackground(it.style, 12));
        if (bright) {
            card.setElevation(ClueUi.dpf(c, 6));
            if (Build.VERSION.SDK_INT >= 28) {
                int glow = it.style == STYLE_DESKTOP ? ClueUi.DESKTOP : ClueUi.XBOX_B;
                card.setOutlineAmbientShadowColor(glow);
                card.setOutlineSpotShadowColor(glow);
            }
        }
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.setPadding(dp(16), 0, dp(16), 0);
        int ink = it.style == STYLE_DESKTOP ? ClueUi.DESKTOP_INK : it.style == STYLE_XBOX ? 0xFFFFFFFF : ClueUi.TEXT;
        int iconTint = it.style == STYLE_SECONDARY ? ClueUi.ACCENT : ink;
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(ClueUi.icon(c, it.icon, iconTint, 22));
        TextView name = ClueUi.text(c, 17, ink, 700);
        name.setLetterSpacing(0.03f);
        name.setText(it.name);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = dp(10);
        top.addView(name, nlp);
        col.addView(top);
        TextView line = ClueUi.text(c, 12, it.style == STYLE_DESKTOP ? 0xB802191C : it.style == STYLE_XBOX ? 0xCCFFFFFF : ClueUi.TEXT_DIM, 400);
        line.setSingleLine(false);
        line.setMaxLines(2);
        line.setLineSpacing(0, 1f);
        line.setText(it.line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        col.addView(line, lp);
        card.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        applyOff(card, asleep);
        return card;
    }

    private Drawable modeBackground(int style, float radiusDp) {
        if (style == STYLE_DESKTOP) {
            return ClueUi.gradientButton(c, ClueUi.DESKTOP, ClueUi.DESKTOP_DARK, ClueUi.DESKTOP_FOCUS_A, ClueUi.DESKTOP_FOCUS_B, radiusDp);
        }
        if (style == STYLE_XBOX) {
            return ClueUi.gradientButton(c, ClueUi.XBOX_A, ClueUi.XBOX_B, ClueUi.XBOX_FOCUS_A, ClueUi.XBOX_FOCUS_B, radiusDp);
        }
        float r = ClueUi.dpf(c, radiusDp);
        return ClueUi.states(ClueUi.round(0xE60E1013, r, ClueUi.LINE2, dp(1)), ClueUi.round(ClueUi.SURFACE_RAISED, r, 0, 0),
                ClueUi.round(ClueUi.SURFACE_PRESSED, r, 0, 0), 120, 120);
    }

    /** A sleeping PC's mode cards and Continue tiles stay visible, faded (focused: 70%). */
    private static void applyOff(View card, boolean off) {
        card.setAlpha(off ? (card.isFocused() ? 0.7f : 0.42f) : 1f);
    }

    /** Continue: compact tiles a bit taller than wide, name and when over the art. */
    private HomeViews.RingFrame continueTile(Item it) {
        HomeViews.RingFrame tile = new HomeViews.RingFrame(c, ClueUi.dpf(c, 14), ClueUi.ACCENT,
                ClueUi.alpha(ClueUi.ACCENT, 0.14f), 1.04f);
        tile.setLayoutParams(new LinearLayout.LayoutParams(dp(150), dp(190)));
        tile.setBackground(ClueUi.round(ClueUi.SURFACE, ClueUi.dpf(c, 14), 0, 0));
        addArt(tile, it, false);
        View shade = new View(c);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xD90A0B0D, 0x000A0B0D, 0x000A0B0D});
        g.setGradientCenter(0.5f, 0.42f);
        shade.setBackground(g);
        tile.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout meta = new LinearLayout(c);
        meta.setOrientation(LinearLayout.VERTICAL);
        TextView name = ClueUi.text(c, 15, ClueUi.TEXT, 700);
        name.setLetterSpacing(0.02f);
        name.setText(it.name);
        meta.addView(name);
        TextView sub = ClueUi.text(c, 12, ClueUi.TEXT_DIM, 400);
        sub.setText(it.lastPlayed > 0 ? relative(it.lastPlayed) : c.getString(R.string.clue_on_pc, pcName));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(1);
        meta.addView(sub, sp);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        mlp.leftMargin = dp(12);
        mlp.rightMargin = dp(12);
        mlp.bottomMargin = dp(10);
        tile.addView(meta, mlp);
        applyOff(tile, asleep); // CLUE: a sleeping PC's games fade like its modes
        return tile;
    }

    private String relative(long when) {
        return DateUtils.getRelativeTimeSpanString(when, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString();
    }

    /** The art of an item: the host's box art (or the grey no-art tile with its name), or a mode's gradient and icon. */
    private ImageView addArt(FrameLayout into, Item it, boolean small) {
        if (it.kind == KIND_MODE) {
            View g = new View(c);
            g.setBackground(modeArt(it.style));
            into.addView(g, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (it.style == STYLE_XBOX) {
                // Xbox mode gets a cover of its own (the Xbox logo), not just its glyph
                ImageView cover = new ImageView(c);
                cover.setImageResource(R.drawable.clue_art_xbox_mode);
                cover.setScaleType(ImageView.ScaleType.FIT_CENTER);
                into.addView(cover, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                return null;
            }
            ImageView icon = ClueUi.icon(c, it.icon, it.style == STYLE_DESKTOP ? ClueUi.DESKTOP_INK
                    : it.style == STYLE_XBOX ? 0xFFFFFFFF : ClueUi.ACCENT, small ? 36 : 44);
            into.addView(icon, new FrameLayout.LayoutParams(dp(small ? 36 : 44), dp(small ? 36 : 44), Gravity.CENTER));
            return null;
        }
        ImageView art = new ImageView(c);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackgroundColor(ClueUi.SURFACE_RAISED);
        into.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView fallback = ClueUi.text(c, small ? 12 : 15, ClueUi.TEXT, 500);
        fallback.setSingleLine(false);
        fallback.setMaxLines(3);
        fallback.setGravity(Gravity.CENTER);
        int p = dp(small ? 8 : 12);
        fallback.setPadding(p, p, p, p);
        fallback.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xCC000000, 0x00000000, 0x00000000}));
        into.addView(fallback, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        art.setTag(fallback);
        host.bindArt(it, art, fallback);
        View edge = new View(c);
        edge.setBackground(ClueUi.round(0, ClueUi.dpf(c, 14), ClueUi.STROKE, dp(1)));
        into.addView(edge, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return art;
    }

    private Drawable modeArt(int style) {
        if (style == STYLE_DESKTOP) {
            return ClueUi.gradient(ClueUi.DESKTOP, ClueUi.DESKTOP_DARK, 0);
        }
        if (style == STYLE_XBOX) {
            return ClueUi.gradient(ClueUi.XBOX_A, ClueUi.XBOX_B, 0);
        }
        return ClueUi.gradient(ClueUi.PC_ART_A, ClueUi.PC_ART_B, 0);
    }

    // ---------- focus memory between shelves ----------

    private Shelf shelfOf(View v) {
        for (Shelf s : shelves) {
            if (s.tiles.contains(v)) {
                return s;
            }
        }
        return null;
    }

    private HomeViews.RingFrame remembered(Shelf s) {
        String k = memory.get(s.id);
        if (k != null) {
            for (int i = 0; i < s.items.size(); i++) {
                if (s.items.get(i).key().equals(k)) {
                    return s.tiles.get(i);
                }
            }
        }
        return s.tiles.isEmpty() ? null : s.tiles.get(0);
    }

    /** The item the hero describes: the last focused shelf item. */
    private HomeViews.RingFrame lastShelfItem() {
        for (Shelf s : shelves) {
            if (s.id.equals(activeShelf)) {
                return remembered(s);
            }
        }
        return shelves.isEmpty() ? null : remembered(shelves.get(0));
    }

    private void onShelfItemFocused(Shelf s, HomeViews.RingFrame tile) {
        Item it = s.items.get(s.tiles.indexOf(tile));
        activeShelf = s.id;
        memory.put(s.id, it.key());
        markRemembered();
        revealInRow(s, tile, true);
        snapShelf(s, true);
        showHero(it, false);
        setBackdropFor(it, tile);
        if (asleep) {
            for (Shelf sh : shelves) {
                for (View m : sh.tiles) {
                    applyOff(m, true);
                }
            }
        }
    }

    private void markRemembered() {
        for (Shelf s : shelves) {
            HomeViews.RingFrame r = remembered(s);
            for (HomeViews.RingFrame t : s.tiles) {
                t.setRemembered(t == r && s.id.equals(activeShelf));
            }
        }
    }

    /** M5: the row scrolls just enough to show the tile, 300ms ease. */
    private void revealInRow(Shelf s, View tile, boolean animate) {
        int w = s.row.getWidth();
        if (w == 0) {
            return;
        }
        float tx = s.track.getTranslationX();
        float left = tile.getLeft() + tx, right = tile.getRight() + tx;
        float min = dp(44), max = w - dp(44);
        float target = tx;
        if (left < min) {
            target = tx + (min - left);
        } else if (right > max) {
            target = tx - (right - max);
        }
        target = Math.min(0, Math.max(Math.min(0, w - s.track.getWidth()), target));
        if (target != tx) {
            s.track.animate().cancel();
            if (animate) {
                s.track.animate().translationX(target).setDuration(300).setInterpolator(ClueUi.EASE).start();
            } else {
                s.track.setTranslationX(target);
            }
        }
    }

    /** The focused shelf snaps to the top of the shelves area (the one above slides under the hero). */
    private void snapShelf(Shelf s, boolean animate) {
        // A shelf just rebuilt by rerender() reads top 0 until it is laid out, which would slide the
        // track back to the first shelf; rerender() snaps it again once it is laid out
        if (!s.view.isLaidOut()) {
            return;
        }
        float target = -s.view.getTop();
        // Compared with where the track is headed, not where it is: an animation still running
        // toward another shelf has to be replaced even if its first frame sits on the target
        if (target == snapTarget) {
            return;
        }
        snapTarget = target;
        shelvesTrack.animate().cancel();
        if (animate && !instant) {
            shelvesTrack.animate().translationY(target).setDuration(300).setInterpolator(ClueUi.EASE).start();
        } else {
            shelvesTrack.setTranslationY(target);
        }
    }

    // ---------- hero ----------

    private void showHero(Item it, boolean force) {
        if (it == null) {
            return;
        }
        // CLUE: with the host library's fields (store, installed, cover, last played), which the hero
        // shows too; and heroItem follows the newest item even when nothing visible changed, so Y
        // and the game page never get a stale copy
        if (heroBuilding) {
            // Focus fell on a tile while the hero was being rebuilt: shown once that is done
            heroPending = it;
            return;
        }
        String sig = it.key() + "|" + it.name + "|" + asleep + "|" + waking + "|" + canWake + "|" + checking + "|" + isFavourite(it) + "|" + it.running + "|" + pcName
                + "|" + updateButton + "|" + updateLine + "|" + it.store + "|" + it.installed + "|" + it.art + "|" + it.lastPlayed;
        heroItem = it;
        if (sig.equals(heroSig) && !force) {
            return;
        }
        heroSig = sig;
        FrameLayout thumb = heroThumb();
        heroArt = addArt(thumb, it, true);
        LinearLayout chips = heroChips();
        String line;
        List<Button> buttons = new ArrayList<>();
        if (it.kind == KIND_MODE) {
            if (asleep) {
                chips.addView(asleepChip());
            } else if (checking) {
                chips.addView(checkingChip());
            } else {
                chips.addView(chip(it.running ? c.getString(R.string.clue_chip_running, pcName)
                        : c.getString(R.string.clue_chip_online, pcName), false, true, 0));
            }
            line = it.line;
            if (asleep) {
                buttons.add(cantWake() ? offlineButton() : wakeButton());
                Button launch = heroButton(it.style == STYLE_DESKTOP ? 1 : it.style == STYLE_XBOX ? 2 : 3, it.icon,
                        c.getString(R.string.clue_legend_launch), "launch");
                launch.setEnabled(false);
                launch.setFocusable(false);
                launch.setAlpha(0.4f);
                launch.setElevation(0);
                buttons.add(launch);
            } else {
                Button launch = heroButton(it.style == STYLE_DESKTOP ? 1 : it.style == STYLE_XBOX ? 2 : 3, it.icon,
                        c.getString(it.running ? R.string.clue_legend_resume : R.string.clue_legend_launch), "play");
                if (checking) {
                    waitForPc(launch);
                }
                buttons.add(launch);
            }
        } else {
            if (it.store != null) {
                chips.addView(badge(it.store));
            }
            if (it.installed != null) {
                chips.addView(it.installed ? chip(c.getString(R.string.clue_chip_installed), false, false, R.drawable.clue_ic_check)
                        : chip(c.getString(R.string.clue_chip_not_installed), true, false, 0));
            }
            if (asleep) {
                chips.addView(asleepChip());
            } else if (checking) {
                chips.addView(checkingChip());
            } else if (it.running) {
                chips.addView(chip(c.getString(R.string.clue_chip_running, pcName), false, true, 0));
            } else {
                chips.addView(chip(c.getString(R.string.clue_chip_idle, pcName), true, true, 0));
            }
            line = it.lastPlayed > 0 ? c.getString(R.string.clue_last_played, relative(it.lastPlayed))
                    : c.getString(R.string.clue_not_played);
            Button play = asleep ? (cantWake() ? offlineButton() : wakeButton()) : heroButton(0, R.drawable.clue_ic_play,
                    c.getString(it.running ? R.string.clue_legend_resume : R.string.clue_legend_play), "play");
            if (checking) {
                waitForPc(play);
            }
            buttons.add(play);
            buttons.add(heroButton(3, isFavourite(it) ? R.drawable.clue_ic_star : R.drawable.clue_ic_star_outline,
                    c.getString(R.string.clue_legend_favourite), "fav"));
        }
        // CLUE: the PC's streaming-app update, beside the item's own buttons (once the PC answered)
        if (!asleep && !checking && updateButton != null) {
            buttons.add(heroButton(3, R.drawable.clue_ic_download, updateButton, "update"));
        } else if (!asleep && !checking && updateLine != null) {
            chips.addView(chip(updateLine, true, false, R.drawable.clue_ic_download));
        }
        layoutHero(thumb, chips, it.name, line, buttons);
    }

    // Nothing is known about this unreachable PC yet (no library saved): the hero describes the PC
    // itself, with Wake, or why it can't be woken
    private void showPcHero() {
        String sig = "pc|" + pcName + "|" + waking + "|" + canWake;
        if (sig.equals(heroSig)) {
            return;
        }
        heroSig = sig;
        heroItem = null;
        heroArt = null;
        FrameLayout thumb = heroThumb();
        thumb.setBackground(ClueUi.round(ClueUi.SURFACE_RAISED, ClueUi.dpf(c, 14), ClueUi.LINE2, dp(1)));
        thumb.addView(ClueUi.icon(c, R.drawable.clue_ic_computer, ClueUi.TEXT_DIM, 56),
                new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER));
        LinearLayout chips = heroChips();
        chips.addView(asleepChip());
        List<Button> buttons = new ArrayList<>();
        buttons.add(cantWake() ? offlineButton() : wakeButton());
        layoutHero(thumb, chips, pcName, cantWake() ? c.getString(R.string.clue_pc_cant_wake, pcName)
                : c.getString(R.string.clue_pc_wake_for_games), buttons);
    }

    private FrameLayout heroThumb() {
        FrameLayout thumb = new FrameLayout(c);
        thumb.setClipToOutline(true);
        thumb.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), ClueUi.dpf(c, 14));
            }
        });
        return thumb;
    }

    private LinearLayout heroChips() {
        LinearLayout chips = new LinearLayout(c);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        return chips;
    }

    // Lays the hero out: the thumb, then the chips, title, line and buttons; focus stays on the
    // button it was on when that button is still there
    //
    // CLUE: the new content goes in beside the old, takes the focus, and only then is the old removed.
    // Removing a focused hero button first sent the focus to the first mode card, whose focus handler
    // built that card's hero into this one: two heroes side by side (Desktop beside Xbox), and the
    // buttons acting on the card's item instead of the one shown.
    private void layoutHero(View thumb, LinearLayout chips, String name, String line, List<Button> buttons) {
        View focus = activity.getCurrentFocus();
        boolean focusInHero = focus != null && isInside(focus, heroBody);
        Object focusedAct = focusInHero ? focus.getTag() : null;
        int oldViews = heroBody.getChildCount();
        heroBuilding = true;
        try {
            buildHero(thumb, chips, name, line, buttons);
            if (focusInHero) {
                focusHeroButton(buttons, focusedAct);
            }
            heroBody.removeViews(0, oldViews);
        } finally {
            heroBuilding = false;
        }
        // Only the content crossfades (rise 6dp, 220ms): the hero's height never changes
        if (!instant) {
            ClueUi.riseIn(heroBody, 6, 220);
        }
        Item pending = heroPending;
        heroPending = null;
        View now = activity.getCurrentFocus();
        if (pending != null && pending != heroItem && (now == null || !isInside(now, heroBody))) {
            showHero(pending, false);
        }
    }

    // The same button as before when it is still there, else the first one that takes focus
    private static void focusHeroButton(List<Button> buttons, Object focusedAct) {
        if (focusedAct != null) {
            for (Button b : buttons) {
                if (focusedAct.equals(b.getTag()) && b.isFocusable()) {
                    b.requestFocus();
                    return;
                }
            }
        }
        for (Button b : buttons) {
            if (b.isFocusable()) {
                b.requestFocus();
                return;
            }
        }
    }

    private void buildHero(View thumb, LinearLayout chips, String name, String line, List<Button> buttons) {
        // 2:3, from the top of the chips to the bottom of the buttons (26 + 8 + 52 + 22 + 14 + 58)
        heroBody.addView(thumb, new LinearLayout.LayoutParams(dp(120), dp(180)));

        LinearLayout text = new LinearLayout(c);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setClipChildren(false);
        LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        xlp.leftMargin = dp(22);
        heroBody.addView(text, xlp);
        text.addView(chips, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26)));
        for (int i = 1; i < chips.getChildCount(); i++) {
            ((LinearLayout.LayoutParams) chips.getChildAt(i).getLayoutParams()).leftMargin = dp(8);
        }

        TextView title = ClueUi.text(c, name.length() > 22 ? 34 : 46, ClueUi.TEXT, 700);
        title.setLetterSpacing(-0.02f);
        title.setShadowLayer(ClueUi.dpf(c, 12), 0, 0, 0x99000000);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setMaxWidth(dp(860));
        title.setText(name);
        LinearLayout.LayoutParams ttl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52));
        ttl.topMargin = dp(8);
        text.addView(title, ttl);
        TextView ln = ClueUi.text(c, 16, ClueUi.TEXT_DIM, 500);
        ln.setGravity(Gravity.CENTER_VERTICAL);
        ln.setText(line);
        text.addView(ln, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)));
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(14);
        text.addView(row, rlp);
        for (int i = 0; i < buttons.size(); i++) {
            Button b = buttons.get(i);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(58));
            if (i > 0) {
                blp.leftMargin = dp(12);
            }
            row.addView(b, blp);
        }
    }

    private List<Button> heroButtons() {
        List<Button> out = new ArrayList<>();
        collectButtons(heroBody, out);
        return out;
    }

    private static void collectButtons(ViewGroup g, List<Button> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof Button && v.isFocusable()) {
                out.add((Button) v);
            } else if (v instanceof ViewGroup) {
                collectButtons((ViewGroup) v, out);
            }
        }
    }

    /** 0 primary (accent), 1 Desktop turquoise, 2 Xbox green, 3 secondary. */
    private Button heroButton(int kind, int icon, String label, String act) {
        int style = kind == 0 ? R.style.CluePrimaryButton : kind == 1 ? R.style.ClueDesktopButton
                : kind == 2 ? R.style.ClueXboxButton : R.style.CluePrimaryButton;
        Button b = new Button(c, null, 0, style);
        if (kind == 3) {
            b.setBackground(ClueUi.secondaryButton(c));
            b.setTextColor(ClueUi.TEXT);
            b.setElevation(0);
        }
        b.setText(label);
        b.setTag(act);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setTypeface(ClueUi.font(700));
        b.setLetterSpacing(0.03f);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(22), 0, dp(28), 0);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        Drawable d = c.getDrawable(icon).mutate();
        d.setBounds(0, 0, dp(24), dp(24));
        int ink = kind == 0 ? ClueUi.INK : kind == 1 ? ClueUi.DESKTOP_INK : kind == 2 ? 0xFFFFFFFF : ClueUi.ACCENT;
        d.setTint(ink);
        b.setCompoundDrawablesRelative(d, null, null, null);
        b.setCompoundDrawablePadding(dp(12));
        if (kind == 3) {
            ClueUi.press(b);
        } else {
            ClueUi.pressPrimary(b);
        }
        b.setOnClickListener(v -> heroAction(act));
        return b;
    }

    private Button wakeButton() {
        return heroButton(0, R.drawable.clue_ic_power, c.getString(waking ? R.string.clue_waking_pc : R.string.clue_wake_pc, pcName), "play");
    }

    // In place of Wake when the PC can't be woken from here: shown, never focused or pressed
    private Button offlineButton() {
        Button b = heroButton(0, R.drawable.clue_ic_power, c.getString(R.string.clue_gp_offline), "offline");
        b.setEnabled(false);
        b.setFocusable(false);
        b.setAlpha(0.4f);
        b.setElevation(0);
        return b;
    }

    private void heroAction(String act) {
        Item it = heroItem;
        if ("update".equals(act)) {
            host.updateHost();
            return;
        }
        if ("play".equals(act) && asleep) {
            // Wake needs no item: the PC hero has none
            if (!waking) {
                host.wake();
            }
        } else if (it == null) {
            return;
        } else if ("play".equals(act)) {
            host.play(it);
        } else if ("fav".equals(act)) {
            host.setFavourite(it, !isFavourite(it));
        }
    }

    /** chip: 26dp, radius 7, accent 16% (live) or muted surface with a hairline; an optional dot or icon. */
    private View chip(String label, boolean muted, boolean dot, int icon) {
        LinearLayout ch = new LinearLayout(c);
        ch.setOrientation(LinearLayout.HORIZONTAL);
        ch.setGravity(Gravity.CENTER_VERTICAL);
        ch.setPadding(dp(10), 0, dp(10), 0);
        float r = ClueUi.dpf(c, 7);
        ch.setBackground(muted ? ClueUi.round(ClueUi.SURFACE_RAISED, r, ClueUi.LINE2, dp(1))
                : ClueUi.round(ClueUi.alpha(ClueUi.ACCENT, 0.16f), r, 0, 0));
        if (dot) {
            View d = new View(c);
            d.setBackground(ClueUi.round(cantWake() ? ClueUi.DANGER : asleep || checking ? ClueUi.TEXT_DIM : ClueUi.ONLINE, ClueUi.dpf(c, 4), 0, 0));
            if (checking) {
                ClueUi.breathe(d); // CLUE: ends with the chip, when the hero is rebuilt for the answer
            }
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(8), dp(8));
            dl.rightMargin = dp(6);
            ch.addView(d, dl);
        } else if (icon != 0) {
            ImageView iv = ClueUi.icon(c, icon, muted ? ClueUi.TEXT_DIM : ClueUi.TEXT, 14);
            ((LinearLayout.LayoutParams) iv.getLayoutParams()).rightMargin = dp(6);
            ch.addView(iv);
        }
        TextView t = ClueUi.text(c, 13, muted ? ClueUi.TEXT_DIM : ClueUi.TEXT, 500);
        t.setText(label);
        ch.addView(t);
        ch.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26)));
        return ch;
    }

    /** badge: 24dp pill, 11sp bold caps (store names, Favourite star, Running). */
    private View badge(String label) {
        TextView b = ClueUi.text(c, 11, ClueUi.TEXT_DIM, 700);
        b.setAllCaps(true);
        b.setLetterSpacing(0.06f);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setBackground(ClueUi.round(0xE61A1D22, ClueUi.dpf(c, 12), ClueUi.LINE2, dp(1)));
        b.setText(label);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(24)));
        return b;
    }

    // ---------- backdrop ----------

    private void setBackdropFor(Item it, View tile) {
        if (it == null) {
            return;
        }
        if (it.kind == KIND_MODE) {
            setBackdrop("mode:" + it.style, null, modeArt(it.style));
            return;
        }
        ImageView art = findArt(tile);
        Drawable d = art != null ? art.getDrawable() : null;
        View fallback = art != null && art.getTag() instanceof View ? (View) art.getTag() : null;
        if (art != null && art.getVisibility() == View.VISIBLE && fallback != null && fallback.getVisibility() == View.VISIBLE) {
            // No box art: the neutral art gradient
            setBackdrop("none", null, modeArt(STYLE_SECONDARY));
        } else if (d != null && d.getClass() == BitmapDrawable.class && ((BitmapDrawable) d).getBitmap() != null
                && art.getVisibility() == View.VISIBLE) {
            setBackdrop(((BitmapDrawable) d).getBitmap(), ((BitmapDrawable) d).getBitmap(), null);
        } else if (art != null) {
            // The art is still loading: try again once it is in
            art.postDelayed(() -> {
                if (tile.isAttachedToWindow() && (tile.isFocused() || heroItem != null && heroItem.key().equals(it.key()) || libLastKey != null && libLastKey.equals(it.key()))) {
                    setBackdropFor(it, tile);
                }
            }, 300);
        }
    }

    private static ImageView findArt(View v) {
        if (v instanceof ImageView) {
            return (ImageView) v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch instanceof ImageView && ((ImageView) ch).getScaleType() == ImageView.ScaleType.CENTER_CROP) {
                    return (ImageView) ch;
                }
            }
        }
        return null;
    }

    private void setBackdrop(Object source, Bitmap bitmap, Drawable drawable) {
        if (source.equals(backdropSource)) {
            return;
        }
        if (bitmap != null && (bitmap.getWidth() < 64 || bitmap.getHeight() < 64)) {
            return;
        }
        backdropSource = source;
        ImageView front = backdrop[frontBackdrop], back = backdrop[1 - frontBackdrop];
        back.animate().cancel();
        front.animate().cancel();
        if (bitmap != null) {
            int h = Math.max(1, Math.round(128 * (float) bitmap.getHeight() / bitmap.getWidth()));
            back.setImageBitmap(Bitmap.createScaledBitmap(bitmap, 128, h, true));
        } else {
            back.setImageDrawable(drawable);
        }
        // The incoming layer goes right above the outgoing one, still under the scrim
        root.removeView(back);
        root.addView(back, 1);
        if (instant) {
            back.setAlpha(1f);
            front.setAlpha(0f);
        } else {
            back.setAlpha(0f);
            back.animate().alpha(1f).setDuration(280).setInterpolator(null).start();
            front.animate().alpha(0f).setDuration(280).setInterpolator(null).start();
        }
        frontBackdrop = 1 - frontBackdrop;
    }

    private void clearBackdrop() {
        backdropSource = null;
        for (ImageView v : backdrop) {
            v.animate().cancel();
            v.animate().alpha(0f).setDuration(instant ? 0 : 280).start();
        }
    }

    // ---------- re-render keeping focus sensible ----------

    // CLUE: the new shelves go in under the old ones and take the focus before the old ones are
    // removed. Removing the focused tile first sent the focus through the hero's first button and
    // back, and every rebuild blinked.
    private void rerender() {
        int oldViews = shelvesTrack.getChildCount();
        try {
            rerenderShelves();
        } finally {
            shelvesTrack.removeViews(0, oldViews);
        }
    }

    private void rerenderShelves() {
        View cur = activity.getCurrentFocus();
        Shelf curShelf = cur != null ? shelfOf(cur) : null;
        String refShelf = curShelf != null ? curShelf.id : activeShelf;
        String refKey = curShelf != null ? curShelf.items.get(curShelf.tiles.indexOf(cur)).key() : memory.get(activeShelf);
        int refIdx = curShelf != null ? curShelf.tiles.indexOf(cur) : 0;
        renderShelves();
        // Forget remembered items that are gone
        for (String sid : new ArrayList<>(memory.keySet())) {
            if (find(sid, memory.get(sid)) == null) {
                memory.remove(sid);
            }
        }
        HomeViews.RingFrame target = find(refShelf, refKey);
        if (target == null && refKey != null) {
            for (Shelf s : shelves) {
                target = find(s.id, refKey);
                if (target != null) {
                    break;
                }
            }
        }
        if (target == null) {
            for (Shelf s : shelves) {
                if (s.id.equals(refShelf) && !s.tiles.isEmpty()) {
                    target = s.tiles.get(Math.min(refIdx, s.tiles.size() - 1));
                }
            }
        }
        if (target == null && !shelves.isEmpty() && !shelves.get(0).tiles.isEmpty()) {
            target = shelves.get(0).tiles.get(0);
        }
        if (target == null) {
            if (asleep) {
                showPcHero();
            } else {
                heroBody.removeAllViews();
                heroItem = null;
                heroSig = "";
            }
            return;
        }
        updateLegend(activity.getCurrentFocus());
        final HomeViews.RingFrame t = target;
        final boolean refocus = curShelf != null && tab == TopBar.HOME;
        Shelf s = shelfOf(t);
        Item it = s.items.get(s.tiles.indexOf(t));
        activeShelf = s.id;
        memory.put(s.id, it.key());
        TopBar.whenLaidOut(t, () -> {
            markRemembered();
            revealInRow(s, t, false);
            snapShelf(s, false);
        });
        if (refocus) {
            t.requestFocus();
        } else {
            showHero(it, false);
            if (tab == TopBar.HOME) {
                setBackdropFor(it, t);
            }
        }
    }

    private HomeViews.RingFrame find(String sid, String key) {
        if (key == null) {
            return null;
        }
        for (Shelf s : shelves) {
            if (s.id.equals(sid)) {
                for (int i = 0; i < s.items.size(); i++) {
                    if (s.items.get(i).key().equals(key)) {
                        return s.tiles.get(i);
                    }
                }
            }
        }
        return null;
    }

    // ---------- library ----------

    private List<String> stores() {
        Map<String, Integer> n = new LinkedHashMap<>();
        for (Item it : library) {
            if (it.store != null) {
                n.put(it.store, n.containsKey(it.store) ? n.get(it.store) + 1 : 1);
            }
        }
        List<String> out = new ArrayList<>(n.keySet());
        Collections.sort(out, (a, b) -> n.get(b) - n.get(a));
        return out;
    }

    private List<Item> libraryData() {
        List<Item> out = new ArrayList<>();
        String q = query.toLowerCase();
        for (Item it : library) {
            if (!q.isEmpty() && !it.name.toLowerCase().contains(q)) {
                continue;
            }
            if ("favourites".equals(libFilter) && !isFavourite(it)) {
                continue;
            }
            if (!"all".equals(libFilter) && !"favourites".equals(libFilter) && !libFilter.equals(it.store)) {
                continue;
            }
            out.add(it);
        }
        if ("all".equals(libFilter)) {
            // All: favourites first, then the rest in the library's order
            List<Item> favs = new ArrayList<>(), rest = new ArrayList<>();
            for (Item it : out) {
                (isFavourite(it) ? favs : rest).add(it);
            }
            favs.addAll(rest);
            return favs;
        }
        return out;
    }

    /**
     * Everything the Library grid shows. The host's list comes in again on every poll, and
     * rebuilding the grid for nothing reloaded the covers that had fallen out of the memory cache:
     * they faded in one by one, on every switch to the tab and every few seconds on it.
     */
    private String libSignature() {
        StringBuilder b = new StringBuilder(64 + library.size() * 40);
        b.append(root.getWidth()).append('|').append(pcName).append('|').append(query).append('|').append(libFilter);
        for (Item it : library) {
            b.append('|').append(it.key()).append(':').append(it.name).append(':').append(it.store)
                    .append(':').append(it.running).append(it.hidden).append(isFavourite(it))
                    .append(':').append(it.installed).append(':').append(it.art);
        }
        return b.toString();
    }

    private void renderLibrary() {
        String shown = libSignature();
        if (shown.equals(libShown)) {
            return;
        }
        libShown = shown;
        boolean anyFav = false;
        for (Item it : library) {
            anyFav |= isFavourite(it);
        }
        List<String[]> filters = new ArrayList<>();
        if (!query.isEmpty()) {
            filters.add(new String[]{"query", c.getString(R.string.clue_filter_query, query)}); // CLUE: a string resource
        }
        filters.add(new String[]{"all", c.getString(R.string.clue_filter_all)});
        if (anyFav) {
            filters.add(new String[]{"favourites", c.getString(R.string.clue_filter_favourites)});
        }
        for (String s : stores()) {
            filters.add(new String[]{s, s});
        }
        boolean valid = false;
        for (String[] f : filters) {
            valid |= f[0].equals(libFilter);
        }
        if (!valid) {
            libFilter = "all";
        }

        // Same pills as now: only the selected one changes. Rebuilding them dropped the focused
        // pill, and the focus jumped to All for a frame before it came back.
        StringBuilder hk = new StringBuilder().append(library.size());
        for (String[] f : filters) {
            hk.append('|').append(f[0]).append('=').append(f[1]);
        }
        String head = hk.toString();
        if (head.equals(libHeadShown)) {
            for (View v : libPills) {
                TextView p = (TextView) v;
                boolean sel = libFilter.equals(p.getTag());
                p.setSelected(sel);
                ClueUi.tint(p, null, sel ? ClueUi.ACCENT : p.hasFocus() ? ClueUi.TEXT : ClueUi.TEXT_DIM, 160);
            }
        } else {
            libHeadShown = head;
            renderLibraryHead(filters);
        }
        renderLibraryGrid();
    }

    private void renderLibraryHead(List<String[]> filters) {
        libHead.removeAllViews();
        libPills.clear();
        LinearLayout label = new LinearLayout(c);
        label.setOrientation(LinearLayout.HORIZONTAL);
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.addView(ClueUi.sectionLabel(c, c.getString(R.string.clue_tab_library)));
        TextView count = ClueUi.sectionLabel(c, String.valueOf(library.size()));
        count.setTypeface(ClueUi.font(500));
        count.setLetterSpacing(0.06f);
        count.setAlpha(0.6f);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = dp(10);
        label.addView(count, cl);
        LinearLayout.LayoutParams lab = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lab.rightMargin = dp(14);
        libHead.addView(label, lab);
        for (String[] f : filters) {
            final String id = f[0];
            TextView p = ClueUi.text(c, 14, ClueUi.TEXT_DIM, 500);
            p.setText(f[1]);
            p.setGravity(Gravity.CENTER);
            p.setPadding(dp(16), 0, dp(16), 0);
            float r = ClueUi.dpf(c, 14);
            int wash = ClueUi.alpha(ClueUi.ACCENT, 0.14f);
            // The selected pill's wash is a state, so a filter change only flips setSelected()
            // (the first state that matches wins, so the bare one goes last)
            android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_focused, android.R.attr.state_selected},
                    ClueUi.round(wash, r, ClueUi.ACCENT, dp(2)));
            bg.addState(new int[]{android.R.attr.state_focused}, ClueUi.round(ClueUi.WHITE_5, r, ClueUi.ACCENT, dp(2)));
            bg.addState(new int[]{android.R.attr.state_selected}, ClueUi.round(wash, r, 0, 0));
            bg.addState(new int[]{}, ClueUi.round(0, r, 0, 0));
            bg.setEnterFadeDuration(160);
            bg.setExitFadeDuration(160);
            p.setBackground(bg);
            p.setSelected(id.equals(libFilter));
            p.setFocusable(true);
            p.setClickable(true);
            ClueUi.press(p);
            p.setTag(id);
            p.setTextColor(id.equals(libFilter) ? ClueUi.ACCENT : ClueUi.TEXT_DIM);
            p.setOnFocusChangeListener((v, has) -> ClueUi.tint(p, null,
                    id.equals(libFilter) ? ClueUi.ACCENT : has ? ClueUi.TEXT : ClueUi.TEXT_DIM, 160));
            p.setOnClickListener(v -> onFilter(id));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            pl.leftMargin = libPills.isEmpty() ? 0 : dp(10);
            libHead.addView(p, pl);
            libPills.add(p);
        }
    }

    // CLUE: a rebuild of the same view (a game's state changed) keeps the scroll, and the new covers
    // take the focus before the old ones go, so the grid neither jumps to the top and back nor
    // passes the focus through the first cover. A new filter or search starts at the top.
    private void renderLibraryGrid() {
        View cur = activity.getCurrentFocus();
        int curIdx = cur != null ? libCovers.indexOf(cur) : -1;
        String curKey = curIdx >= 0 ? libItems.get(curIdx).key() : null;
        int oldViews = libGrid.getChildCount();
        String view = libFilter + "\n" + query;
        if (!view.equals(libGridView)) {
            libGridView = view;
            libGrid.animate().cancel();
            libGrid.setTranslationY(0);
        }
        libCovers.clear();
        libItems.clear();
        try {
            buildLibraryGrid();
            if (curIdx >= 0 && !libCovers.isEmpty()) {
                int same = indexOfKey(curKey);
                libCovers.get(same >= 0 ? same : Math.min(curIdx, libCovers.size() - 1)).requestFocus();
            }
        } finally {
            libGrid.removeViews(0, oldViews);
        }
    }

    private void buildLibraryGrid() {
        List<Item> list = libraryData();
        int width = root.getWidth() > 0 ? root.getWidth() : c.getResources().getDisplayMetrics().widthPixels;
        int side = dp(44), gapX = dp(16), gapY = dp(40);
        int colW = (width - 2 * side - (COLS - 1) * gapX) / COLS;
        int colH = Math.round(colW * 1.5f);
        if (list.isEmpty()) {
            TextView empty = ClueUi.text(c, 16, ClueUi.TEXT_DIM, 500);
            empty.setText(query.isEmpty() ? c.getString(R.string.clue_library_empty, pcName)
                    : c.getString(R.string.launcher_no_results, query));
            FrameLayout.LayoutParams el = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            el.leftMargin = side;
            el.topMargin = dp(30);
            libGrid.addView(empty, el);
        }
        for (int i = 0; i < list.size(); i++) {
            Item it = list.get(i);
            HomeViews.RingFrame cover = new HomeViews.RingFrame(c, ClueUi.dpf(c, 14), ClueUi.ACCENT,
                    ClueUi.alpha(ClueUi.ACCENT, 0.14f), 1.04f);
            cover.setBackground(ClueUi.round(ClueUi.SURFACE, ClueUi.dpf(c, 14), 0, 0));
            addArt(cover, it, false);
            LinearLayout badges = new LinearLayout(c);
            badges.setOrientation(LinearLayout.VERTICAL);
            badges.setGravity(Gravity.END);
            if (it.store != null) {
                badges.addView(badge(it.store));
            }
            if (Boolean.FALSE.equals(it.installed)) {
                badges.addView(badge(c.getString(R.string.clue_chip_not_installed)));
            }
            if (isFavourite(it)) {
                TextView star = (TextView) badge("");
                star.setPadding(dp(6), 0, dp(6), 0);
                Drawable s = c.getDrawable(R.drawable.clue_ic_star).mutate();
                s.setTint(ClueUi.ACCENT);
                s.setBounds(0, 0, dp(12), dp(12));
                star.setCompoundDrawablesRelative(s, null, null, null);
                badges.addView(star);
            }
            if (it.hidden) {
                badges.addView(badge(c.getString(R.string.clue_badge_hidden)));
            }
            if (it.running) {
                TextView live = (TextView) badge(c.getString(R.string.launcher_chip_running));
                live.setTextColor(ClueUi.INK);
                live.setBackground(ClueUi.round(ClueUi.ACCENT, ClueUi.dpf(c, 12), 0, 0));
                badges.addView(live);
            }
            for (int b = 1; b < badges.getChildCount(); b++) {
                ((LinearLayout.LayoutParams) badges.getChildAt(b).getLayoutParams()).topMargin = dp(5);
            }
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            bl.topMargin = dp(8);
            bl.rightMargin = dp(8);
            cover.addView(badges, bl);

            int col = i % COLS, row = i / COLS;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(colW, colH);
            lp.leftMargin = side + col * (colW + gapX);
            lp.topMargin = dp(14) + row * (colH + gapY);
            libGrid.addView(cover, lp);
            TextView name = ClueUi.text(c, 14, ClueUi.TEXT_DIM, 500);
            name.setText(it.name);
            FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(colW - dp(4), ViewGroup.LayoutParams.WRAP_CONTENT);
            nl.leftMargin = lp.leftMargin + dp(2);
            nl.topMargin = lp.topMargin + colH + dp(9);
            libGrid.addView(name, nl);
            final int index = i;
            cover.setOnFocus(() -> onCoverFocused(index));
            cover.setOnFocusChangeListener((v, has) -> {
                ClueUi.tint(name, null, has ? ClueUi.TEXT : ClueUi.TEXT_DIM, 160);
                applyOff(cover, asleep); // CLUE: a sleeping PC's covers fade like its Home cards
            });
            applyOff(cover, asleep);
            cover.setOnClickListener(v -> host.play(it));
            cover.setOnLongClickListener(v -> {
                itemMenu(it, cover);
                return true;
            });
            libCovers.add(cover);
            libItems.add(it);
        }
        int rows = (list.size() + COLS - 1) / COLS;
        libGrid.setMinimumHeight(dp(14) + rows * (colH + gapY) + dp(120));
    }

    private void animateGridIn() {
        if (!instant) {
            ClueUi.riseIn(libGrid, 6, 220);
        }
    }

    private void onFilter(String id) {
        if ("query".equals(id)) {
            query = "";
            libFilter = "all";
        } else if (id.equals(libFilter)) {
            return;
        } else {
            libFilter = id;
        }
        libLastKey = null;
        renderLibrary();
        View p = pillFor(libFilter);
        if (p != null) {
            p.requestFocus();
        }
        animateGridIn();
    }

    private View pillFor(String id) {
        for (View p : libPills) {
            if (id.equals(p.getTag())) {
                return p;
            }
        }
        return libPills.isEmpty() ? null : libPills.get(0);
    }

    private void onCoverFocused(int index) {
        Item it = libItems.get(index);
        libLastKey = it.key();
        setBackdropFor(it, libCovers.get(index));
        revealInGrid(libCovers.get(index));
    }

    /** The grid scrolls so the focused cover sits between 14dp from the top and 60dp from the bottom. */
    private void revealInGrid(View cover) {
        int vh = libView.getHeight();
        if (vh == 0) {
            return;
        }
        float ty = libGrid.getTranslationY();
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) cover.getLayoutParams();
        float top = lp.topMargin + ty, bottom = lp.topMargin + cover.getHeight() + dp(32) + ty;
        float target = ty;
        if (top < dp(14)) {
            target = ty + (dp(14) - top);
        } else if (bottom > vh - dp(60)) {
            target = ty - (bottom - (vh - dp(60)));
        }
        target = Math.min(0, target);
        if (target != ty) {
            libGrid.animate().cancel();
            libGrid.animate().translationY(target).setDuration(300).setInterpolator(ClueUi.EASE).start();
        }
    }

    private void refreshLibrary() {
        View cur = activity.getCurrentFocus();
        int idx = cur != null ? libCovers.indexOf(cur) : -1;
        String key = idx >= 0 ? libItems.get(idx).key() : null;
        Object pill = cur != null && libPills.contains(cur) ? cur.getTag() : null;
        renderLibrary();
        if (idx >= 0) {
            int same = -1;
            for (int i = 0; i < libItems.size(); i++) {
                if (libItems.get(i).key().equals(key)) {
                    same = i;
                }
            }
            View t = same >= 0 ? libCovers.get(same) : !libCovers.isEmpty() ? libCovers.get(Math.min(idx, libCovers.size() - 1)) : pillFor(libFilter);
            if (t != null) {
                t.requestFocus();
            }
        } else if (pill != null) {
            View p = pillFor((String) pill);
            if (p != null) {
                p.requestFocus();
            }
        }
    }

    // ---------- tabs and pages (M7 glide sideways, M8 rise) ----------

    /** Shows a tab at once, with no animation (the return from Settings animates it in onResume). */
    public void showTab(int next) {
        if (next == TopBar.SETTINGS) {
            return;
        }
        tabSwapped |= next != tab;
        boolean was = instant;
        instant = true;
        goTab(next, false);
        instant = was;
        focusContent();
    }

    /** Shows a tab; {@code focusContent} moves the focus into its content. */
    public void goTab(int next, boolean focusContent) {
        if (next == TopBar.SETTINGS) {
            host.settings();
            return;
        }
        if (next != tab) {
            bar.setCurrent(next, !instant);
            tab = next;
            View in = next == TopBar.HOME ? homePage : libraryPage;
            View out = next == TopBar.HOME ? libraryPage : homePage;
            out.animate().cancel();
            out.setVisibility(View.GONE);
            in.setVisibility(View.VISIBLE);
            if (!instant) {
                TopBar.enter(in);
            }
            TopBar.setPageBelow(in);
            if (next == TopBar.HOME) {
                bar.setNextFocusDown(View.NO_ID);
                HomeViews.RingFrame last = lastShelfItem();
                if (heroItem != null) {
                    setBackdropFor(heroItem, last);
                }
            } else {
                renderLibrary();
                int i = indexOfKey(libLastKey);
                if (i < 0 && !libCovers.isEmpty()) {
                    i = 0;
                }
                if (i >= 0) {
                    final int fi = i;
                    TopBar.whenLaidOut(libCovers.get(fi), () -> setBackdropFor(libItems.get(fi), libCovers.get(fi)));
                } else {
                    clearBackdrop();
                }
            }
            updateLegend(activity.getCurrentFocus());
        }
        if (focusContent) {
            focusContent();
        }
    }

    private int indexOfKey(String key) {
        if (key == null) {
            return -1;
        }
        for (int i = 0; i < libItems.size(); i++) {
            if (libItems.get(i).key().equals(key)) {
                return i;
            }
        }
        return -1;
    }

    /** Focus where the current page starts: the hero's item on Home, the last cover in the Library. */
    public void focusContent() {
        if (tab == TopBar.HOME) {
            View t = lastShelfItem();
            if (t == null) {
                List<Button> b = heroButtons();
                t = b.isEmpty() ? bar.tab(TopBar.HOME) : b.get(0);
            }
            t.requestFocus();
        } else {
            int i = indexOfKey(libLastKey);
            View t = i >= 0 ? libCovers.get(i) : !libCovers.isEmpty() ? libCovers.get(0) : pillFor(libFilter);
            if (t != null) {
                t.requestFocus();
            }
        }
    }

    /** Like {@link #focusContent} from touch mode (the first D-pad press after touching). */
    private void focusContentFromKeys() {
        View t;
        if (tab == TopBar.HOME) {
            t = lastShelfItem();
        } else {
            int i = indexOfKey(libLastKey);
            t = i >= 0 ? libCovers.get(i) : !libCovers.isEmpty() ? libCovers.get(0) : pillFor(libFilter);
        }
        if (t == null) {
            t = bar.tab(tab);
        }
        t.requestFocusFromTouch();
    }

    // ---------- keys ----------

    /** Handles the launcher's keys; true when consumed. */
    public boolean handleKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        View f = activity.getCurrentFocus();
        // Nothing focused (after touch, or a page swap): the first D-pad press lands on the page's start
        if (down && isNav(code) && (f == null || !isInside(f, root))) {
            focusContentFromKeys();
            return true;
        }
        switch (code) {
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1:
                if (down && e.getRepeatCount() == 0) {
                    stepTab(code == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_X:
                if (down && e.getRepeatCount() == 0) {
                    host.search(bar.search());
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (down && e.getRepeatCount() == 0) {
                    Item it = itemFor(f);
                    if (it != null) {
                        host.openPage(it, f instanceof HomeViews.RingFrame ? f
                                : heroArt != null ? (View) heroArt.getParent() : f);
                    }
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_BUTTON_B:
                if (tab != TopBar.HOME) {
                    if (down && e.getRepeatCount() == 0) {
                        goTab(TopBar.HOME, false);
                        bar.tab(TopBar.HOME).requestFocus();
                    }
                    return true;
                }
                if (f != bar.tab(TopBar.HOME)) {
                    return true; // B does nothing on Home (except from its own tab, where Back leaves)
                }
                return false;
        }
        if (!isNav(code) || code == KeyEvent.KEYCODE_DPAD_CENTER || f == null) {
            return false;
        }
        if (!down) {
            return false;
        }
        View target = navTarget(f, code);
        if (target != null) {
            if (target != f) {
                target.requestFocus();
            }
            return true;
        }
        return navConsumed;
    }

    private boolean navConsumed;

    /** The explicit D-pad moves of the mockup (data-nav-*): null lets Android search; {@link #block} stays put. */
    private View navTarget(View f, int code) {
        navConsumed = false;
        boolean up = code == KeyEvent.KEYCODE_DPAD_UP, dn = code == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean left = code == KeyEvent.KEYCODE_DPAD_LEFT, right = code == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (bar.contains(f)) {
            if (up) {
                return block();
            }
            if (dn) {
                if (tab == TopBar.HOME) {
                    List<Button> b = heroButtons();
                    return !b.isEmpty() ? b.get(0) : lastShelfItem();
                }
                View p = pillFor(libFilter);
                return p != null ? p : block();
            }
            if (left && f == bar.tab(TopBar.HOME)) {
                return block();
            }
            if (right && f == bar.host()) {
                return block();
            }
            return null;
        }
        Shelf s = shelfOf(f);
        if (s != null) {
            int i = s.tiles.indexOf(f), si = shelves.indexOf(s);
            if (left) {
                return i > 0 ? s.tiles.get(i - 1) : block();
            }
            if (right) {
                return i < s.tiles.size() - 1 ? s.tiles.get(i + 1) : block();
            }
            if (up) {
                if (si > 0) {
                    return remembered(shelves.get(si - 1));
                }
                List<Button> b = heroButtons();
                return !b.isEmpty() ? b.get(0) : bar.tab(tab);
            }
            if (dn) {
                return si < shelves.size() - 1 ? remembered(shelves.get(si + 1)) : block();
            }
        }
        List<Button> hb = heroButtons();
        int hi = hb.indexOf(f);
        if (hi >= 0) {
            if (left) {
                return hi > 0 ? hb.get(hi - 1) : block();
            }
            if (right) {
                return hi < hb.size() - 1 ? hb.get(hi + 1) : block();
            }
            if (up) {
                return bar.tab(tab);
            }
            if (dn) {
                View l = lastShelfItem();
                return l != null ? l : block();
            }
        }
        int pi = libPills.indexOf(f);
        if (pi >= 0) {
            if (left) {
                return pi > 0 ? libPills.get(pi - 1) : block();
            }
            if (right) {
                return pi < libPills.size() - 1 ? libPills.get(pi + 1) : block();
            }
            if (up) {
                return bar.tab(tab);
            }
            if (dn) {
                int i = indexOfKey(libLastKey);
                return i >= 0 && i < COLS ? libCovers.get(i) : !libCovers.isEmpty() ? libCovers.get(0) : block();
            }
        }
        int ci = libCovers.indexOf(f);
        if (ci >= 0) {
            int n = libCovers.size();
            if (left) {
                return ci % COLS > 0 ? libCovers.get(ci - 1) : block();
            }
            if (right) {
                return ci % COLS < COLS - 1 && ci + 1 < n ? libCovers.get(ci + 1) : block();
            }
            if (up) {
                return ci >= COLS ? libCovers.get(ci - COLS) : pillFor(libFilter);
            }
            if (dn) {
                if (ci + COLS < n) {
                    return libCovers.get(ci + COLS);
                }
                return ci - ci % COLS + COLS < n ? libCovers.get(n - 1) : block();
            }
        }
        return null;
    }

    private View block() {
        navConsumed = true;
        return activity.getCurrentFocus();
    }

    private static boolean isNav(int code) {
        return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_BUTTON_A
                || code == KeyEvent.KEYCODE_ENTER;
    }

    private void stepTab(int d) {
        int next = tab + d;
        if (next < TopBar.HOME || next > TopBar.SETTINGS) {
            return;
        }
        boolean onBar = bar.tabFocused();
        goTab(next, !onBar && next != TopBar.SETTINGS);
        if (onBar && next != TopBar.SETTINGS) {
            bar.tab(next).requestFocus();
        }
    }

    private Item itemFor(View f) {
        if (f == null) {
            return null;
        }
        Shelf s = shelfOf(f);
        if (s != null) {
            return s.items.get(s.tiles.indexOf(f));
        }
        int ci = libCovers.indexOf(f);
        if (ci >= 0) {
            return libItems.get(ci);
        }
        if (isInside(f, heroBody)) {
            return heroItem;
        }
        return null;
    }

    private static boolean isInside(View v, View parent) {
        while (v != null) {
            if (v == parent) {
                return true;
            }
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    // ---------- legend ----------

    private void onFocus(View f) {
        updateLegend(f);
    }

    private void updateLegend(View f) {
        String tabs = c.getString(R.string.clue_legend_tabs);
        ClueLegend.Hint lb = new ClueLegend.Hint("LB", "", () -> stepTab(-1));
        ClueLegend.Hint rb = new ClueLegend.Hint("RB", tabs, () -> stepTab(1));
        ClueLegend.Hint x = new ClueLegend.Hint("X", c.getString(R.string.clue_legend_search), () -> host.search(bar.search()));
        Item it = itemFor(f);
        ClueLegend.Hint y = new ClueLegend.Hint("Y", c.getString(R.string.clue_legend_game_page), () -> {
            Item i = itemFor(activity.getCurrentFocus());
            if (i != null) {
                host.openPage(i, activity.getCurrentFocus());
            }
        });
        Runnable click = () -> {
            View cur = activity.getCurrentFocus();
            if (cur != null) {
                cur.performClick();
            }
        };
        if (StepOut.isOpen(root)) {
            // An open step-out menu: B closes it, A picks the focused row
            legend.set(new ClueLegend.Hint("B", c.getString(R.string.clue_legend_back), () -> {
                for (int i = root.getChildCount() - 1; i >= 0; i--) {
                    if (root.getChildAt(i) instanceof StepOut) {
                        ((StepOut) root.getChildAt(i)).close();
                        return;
                    }
                }
            }), new ClueLegend.Hint("A", c.getString(R.string.clue_legend_select), click));
        } else if (f != null && libCovers.contains(f)) {
            legend.set(lb, rb, x, y, libraryB(), new ClueLegend.Hint("A", c.getString(asleep ? asleepLegend() : checking ? R.string.clue_pcs_checking
                    : it != null && it.running ? R.string.clue_legend_resume : R.string.clue_legend_play), click));
        } else if (f != null && libPills.contains(f)) {
            legend.set(lb, rb, x, libraryB(), new ClueLegend.Hint("A", c.getString(R.string.clue_legend_filter), click));
        } else if (f != null && shelfOf(f) != null && it != null) {
            int a = asleep ? asleepLegend() : checking ? R.string.clue_pcs_checking : it.running ? R.string.clue_legend_resume
                    : it.kind == KIND_MODE ? R.string.clue_legend_launch : R.string.clue_legend_play;
            legend.set(lb, rb, x, y, new ClueLegend.Hint("A", c.getString(a), click));
        } else if (f != null && isInside(f, heroBody) && heroItem != null) {
            Object act = f.getTag();
            int a = "fav".equals(act) ? R.string.clue_legend_favourite : "update".equals(act) ? R.string.clue_update_action
                    : asleep ? asleepLegend() : checking ? R.string.clue_pcs_checking : heroItem.running ? R.string.clue_legend_resume
                    : heroItem.kind == KIND_MODE ? R.string.clue_legend_launch : R.string.clue_legend_play;
            legend.set(lb, rb, x, y, new ClueLegend.Hint("A", c.getString(a), click));
        } else if (tab != TopBar.HOME) {
            legend.set(lb, rb, libraryB(), new ClueLegend.Hint("A", c.getString(R.string.clue_legend_select), click));
        } else {
            legend.set(lb, rb, x, new ClueLegend.Hint("A", c.getString(R.string.clue_legend_select), click));
        }
    }

    // B in the Library: back to Home (CLUE: shown on the covers and filters too, where it works the same)
    private ClueLegend.Hint libraryB() {
        return new ClueLegend.Hint("B", c.getString(R.string.clue_legend_home), () -> {
            goTab(TopBar.HOME, false);
            bar.tab(TopBar.HOME).requestFocus();
        });
    }

    // ---------- step-out menus ----------

    /** A step-out menu grown from {@code anchor} (mockups' Clue.stepOut). */
    public void menu(View anchor, List<MenuRow> rows, int widthDp) {
        if (StepOut.isOpen(root)) {
            com.limelight.LimeLog.info("Launcher menu not opened: a step-out is still open"); // for a stuck press
            return;
        }
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(8);
        panel.setPadding(pad, pad, pad, pad);
        View[] items = new View[rows.size()];
        final StepOut[] open = new StepOut[1];
        final Runnable[] chosen = new Runnable[1];
        for (int i = 0; i < rows.size(); i++) {
            MenuRow r = rows.get(i);
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(52));
            row.setPadding(dp(16), dp(6), dp(16), dp(6));
            float rad = ClueUi.dpf(c, 12);
            row.setBackground(ClueUi.states(null, ClueUi.round(ClueUi.alpha(ClueUi.ACCENT, 0.14f), rad, ClueUi.ACCENT, dp(2)),
                    ClueUi.round(ClueUi.alpha(ClueUi.ACCENT, 0.22f), rad, ClueUi.ACCENT, dp(2)), 160, 160));
            row.setFocusable(true);
            row.setClickable(true);
            if (r.icon != 0) {
                ImageView iv = ClueUi.icon(c, r.icon, ClueUi.SET_ICON, 20);
                ((LinearLayout.LayoutParams) iv.getLayoutParams()).rightMargin = dp(14);
                row.addView(iv);
            }
            LinearLayout tx = new LinearLayout(c);
            tx.setOrientation(LinearLayout.VERTICAL);
            TextView l = ClueUi.text(c, 17, ClueUi.TEXT, 500);
            l.setText(r.label);
            tx.addView(l);
            if (r.sub != null) {
                TextView s = ClueUi.text(c, 13, ClueUi.TEXT_DIM, 400);
                s.setText(r.sub);
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sl.topMargin = dp(2);
                tx.addView(s, sl);
            }
            row.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (r.check) {
                ImageView ck = ClueUi.icon(c, R.drawable.clue_ic_check, ClueUi.ACCENT, 20);
                ((LinearLayout.LayoutParams) ck.getLayoutParams()).leftMargin = dp(12);
                row.addView(ck);
            }
            row.setOnClickListener(v -> {
                chosen[0] = r.action;
                open[0].close();
            });
            panel.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            items[i] = row;
        }
        open[0] = StepOut.open(root, anchor, ClueUi.ACCENT, ClueUi.dpf(c, 10), panel, dp(widthDp), items,
                items.length > 0 ? items[0] : null, () -> {
                    if (anchor.isAttachedToWindow()) {
                        anchor.requestFocus();
                    } else {
                        // CLUE: Home was rebuilt under the menu: back to the same item's new tile
                        focusContent();
                    }
                    updateLegend(activity.getCurrentFocus());
                    if (chosen[0] != null) {
                        chosen[0].run();
                    }
                }, true);
        updateLegend(activity.getCurrentFocus());
    }

    /** Where a mode is on the Modes row (0 is the main mode), or -1. */
    public int modeIndex(Item it) {
        for (int i = 0; i < modes.size(); i++) {
            if (modes.get(i).key().equals(it.key())) {
                return i;
            }
        }
        return -1;
    }

    /** How many mode cards the Modes row has. */
    public int modeCount() {
        return modes.size();
    }

    /** Long-press menu of a tile: Play, its page, Favourite, Hide (modes: Launch, Stream settings, the moves). */
    private void itemMenu(Item it, View anchor) {
        List<MenuRow> rows = new ArrayList<>();
        // nothing to start or wake while the PC can't be woken from here, or before it answers (CLUE)
        if (!cantWake() && !checking) {
            rows.add(new MenuRow(asleep ? R.drawable.clue_ic_power : R.drawable.clue_ic_play_circle,
                    asleep ? c.getString(R.string.clue_wake_pc, pcName) : c.getString(it.kind == KIND_MODE
                            ? R.string.clue_legend_launch : it.running ? R.string.clue_legend_resume : R.string.clue_legend_play), null,
                    () -> {
                        if (asleep) {
                            host.wake();
                        } else {
                            host.play(it);
                        }
                    }));
        }
        if (it.kind == KIND_MODE) {
            rows.add(new MenuRow(R.drawable.clue_ic_tune, c.getString(R.string.clue_menu_stream_settings),
                    c.getString(R.string.clue_menu_for_this_mode), () -> host.openPage(it, anchor)));
            // CLUE: the user's order of the modes (ModeOrder); posted, so Home rebuilds after the menu is gone
            int at = modeIndex(it);
            if (at > 0) {
                rows.add(new MenuRow(R.drawable.clue_ic_home, c.getString(R.string.clue_mode_make_main),
                        c.getString(R.string.clue_mode_make_main_sub), () -> root.post(() -> host.moveMode(it, -at))));
                rows.add(new MenuRow(R.drawable.clue_ic_back, c.getString(R.string.clue_mode_move_left),
                        c.getString(R.string.clue_mode_move_sub), () -> root.post(() -> host.moveMode(it, -1))));
            }
            if (at >= 0 && at < modes.size() - 1) {
                rows.add(new MenuRow(R.drawable.clue_ic_chevron_right, c.getString(R.string.clue_mode_move_right),
                        c.getString(R.string.clue_mode_move_sub), () -> root.post(() -> host.moveMode(it, 1))));
            }
            menu(anchor, rows, 270);
            return;
        }
        boolean fav = isFavourite(it);
        rows.add(new MenuRow(R.drawable.clue_ic_info, c.getString(R.string.clue_legend_game_page), null, () -> host.openPage(it, anchor)));
        rows.add(new MenuRow(fav ? R.drawable.clue_ic_star : R.drawable.clue_ic_star_outline,
                c.getString(fav ? R.string.clue_menu_unfavourite : R.string.clue_menu_favourite), null,
                () -> host.setFavourite(it, !fav)));
        if (it.running) {
            rows.add(new MenuRow(R.drawable.clue_ic_stop, c.getString(R.string.applist_menu_quit), null, () -> host.quit(it)));
        }
        // host.hide toggles: a hidden game (shown while hidden games are listed) comes back
        rows.add(new MenuRow(R.drawable.clue_ic_lock, c.getString(it.hidden ? R.string.clue_menu_unhide : R.string.clue_menu_hide),
                c.getString(it.hidden ? R.string.clue_menu_unhide_sub : R.string.clue_menu_hide_sub), () -> host.hide(it)));
        menu(anchor, rows, 290);
    }

    /**
     * From the activity's onResume: after a tab tap in Settings the pill finishes its glide. The page
     * rises only if it was not on screen yet: a launcher just created, or a tab Settings switched to.
     * Settings is a translucent window over the live launcher, so the page it was opened from is
     * already drawn underneath, and fading that one in again made it blink.
     */
    public void onResume() {
        if (bar.onResume() && (!resumedOnce || tabSwapped)) {
            TopBar.enter(tab == TopBar.HOME ? homePage : libraryPage);
        }
        resumedOnce = true;
        tabSwapped = false;
    }

    public FrameLayout root() {
        return root;
    }

    /** The view to grow a page from for {@code it}: its tile if shown, else the hero thumb. */
    public View viewFor(Item it) {
        View f = activity.getCurrentFocus();
        if (f != null && itemFor(f) == it) {
            return f;
        }
        return heroArt != null ? (View) heroArt.getParent() : root;
    }
}
