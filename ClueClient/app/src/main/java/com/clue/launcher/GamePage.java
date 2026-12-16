package com.clue.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.clue.ui.ClueLegend;
import com.clue.ui.ClueSwitchView;
import com.clue.ui.ClueUi;
import com.clue.defaults.ClueDefaults;
import com.clue.defaults.GameOverrides;
import com.clue.net.HostDisplayChoice;
import com.clue.net.HostSession;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * CLUE: the game page (design/mockups/shared/game-page.js): a full-screen page for one game, app
 * or launch mode, opened from its tile (Y on a cover, or the hero's "Game page" button). The cover
 * flies from the tile to the page's cover slot (360 ms) while the page fades in rising 12dp
 * (300 ms); B or Back fades it out dropping 12dp (200 ms) and gives focus back to the tile.
 *
 * It shows the item's chips, title, PC and its state, Play (or Wake while the PC sleeps),
 * Favourite and Options, then the per-game stream settings card: resolution / FPS and bitrate for
 * this game only (stored by {@link GameOverrides} and applied at stream start), "quit the game when
 * I leave the stream", and a shortcut to the controller settings. Fields that only a host library
 * API can give (store, installed, play time, hero art) may be null and are then not shown.
 *
 * Usage: {@code GamePage.open(activity, root, tile, item, callbacks)}; the activity's
 * dispatchKeyEvent calls {@link #dispatchKey} right after {@link StepOut#dispatchKey}. UI only.
 */
public final class GamePage extends PageKit.Overlay {
    public static final int KIND_GAME = 0, KIND_APP = 1, KIND_MODE = 2;
    /** A launch mode's colours: Desktop turquoise, Xbox green, or the dark secondary style. */
    public static final int STYLE_DESKTOP = 0, STYLE_XBOX = 1, STYLE_SECONDARY = 2;
    /** The PC's state. {@code PC_OFFLINE}: unreachable and can't be woken from here (no wake address). */
    // CLUE: PC_CHECKING: not known yet whether it is on (the app just opened); Play waits for it
    public static final int PC_ONLINE = 0, PC_ASLEEP = 1, PC_WAKING = 2, PC_OFFLINE = 3, PC_CHECKING = 4;
    // CLUE: whether Options offers "Store page"; off until the launcher opens one (onStorePage)
    private static final boolean STORE_PAGE_READY = false;

    /** What the page shows. Only {@code title} is required. */
    public static final class Item {
        public int kind = KIND_GAME;
        /** Where per-game settings are kept (PC uuid + app id). */
        public String pcUuid;
        public int appId;
        public String title;
        /** Box art; null draws today's no-art tile with the title on it. */
        public Drawable cover;
        public String pcName;
        public int pcState = PC_ONLINE;
        public boolean favourite;
        /** Launch modes: colours, icon (clue_ic_desktop...) and the mode's line. */
        public int modeStyle = STYLE_SECONDARY;
        public int modeIcon;
        public String modeLine;
        // Only with a host library API; null = not shown
        public String store;
        public Boolean installed;
        public String playTime;
        public String lastPlayed;
        public Drawable hero;
        /** The PC takes a display choice and scale for one launch (com.clue.net.HostDisplayChoice). Not for modes. */
        public boolean hostDisplay;
        /** CLUE: running on the PC now (Play says Resume, Options offers Quit) and hidden from the library (Options offers Unhide). */
        public boolean running, hidden;
    }

    public interface Callbacks {
        /** Play / Launch while the PC is online. */
        void onPlay(Item item);

        /** Wake while the PC sleeps; the page shows "Waking…" until {@link #setPcState}. */
        void onWake(Item item);

        void onFavourite(Item item, boolean favourite);

        /** The user confirmed Hide; the page closes itself right after. */
        void onHide(Item item);

        void onCreateShortcut(Item item);

        /** Only offered when {@link Item#store} is set. */
        void onStorePage(Item item);

        /** Opens the controller settings (the same for every game). */
        void onControllerSettings(Item item);

        /** The page has closed and focus is back on the tile. */
        void onClosed(Item item);

        /** Quit the running game from Options (asks first); when the host's own Close game isn't offered. */
        default void onQuit(Item item) {
        }

        /**
         * The user confirmed a host session action from Options ({@code com.clue.net.HostSession}
         * END, CLOSE_GAME or CONTINUE_HERE). Only offered after {@link #setSessionActions}.
         */
        default void onSessionAction(Item item, String action) {
        }

        /** Modes: {index, count} of the mode on Home's Modes row (index 0 is the main mode), or null. */
        default int[] modePlace(Item item) {
            return null;
        }

        /** Modes: moves the mode {@code delta} places along Home's Modes row (minus its index makes it the main mode). */
        default void onMoveMode(Item item, int delta) {
        }
    }

    // The customise section stays open per item while the app runs, as in the mockup
    private static final HashMap<String, Boolean> customiseOpen = new HashMap<>();
    private static final int[] BITRATES_KBPS = {60000, 80000, 120000, 150000};

    private final Item item;
    private final Callbacks cb;
    private final View from;
    private final String key;
    private final String pcName;
    private MainSettings main; // read again when the launcher comes back (refreshMain)
    private final List<int[]> resolutions; // {w, h, fps}
    private GameOverrides.Values ov;
    private int pcState;
    private boolean fav;

    private final FrameLayout viewport;
    private final FrameLayout track;
    private final PageKit.VTrack vtrack;
    private FrameLayout cover;
    private LinearLayout play, favBtn, more;
    private ImageView playIcon, favIcon;
    private TextView playText, favText, pcStateText, sum;
    private View pcDot;
    private Runnable pcDotPulse; // stops the dot's pulse (PC_CHECKING)
    private LinearLayout src;
    private Row customise, res, bit, disp, scale, reset, quit, ctrl;
    private LinearLayout sub;
    private ClueSwitchView quitSwitch;
    private View back;
    // What the host's session lets this device do with this item (com.clue.net.HostSession), in menu order
    private List<String> sessionActions = java.util.Collections.emptyList();

    /**
     * Opens the page over {@code root} (the activity's full-screen FrameLayout), grown from
     * {@code from} (the tile; null for no flight). Focus goes to Play.
     */
    public static GamePage open(Activity activity, FrameLayout root, View from, Item item, Callbacks callbacks) {
        GamePage p = new GamePage(activity, root, from, item, callbacks);
        float[] fromRect = from != null && from.isAttachedToWindow() ? PageKit.rectIn(root, from) : null;
        p.mount();
        if (fromRect != null) {
            p.fly(fromRect);
        }
        return p;
    }

    /** The game page open over {@code root}, or null. */
    public static GamePage find(ViewGroup root) {
        PageKit.Overlay o = PageKit.top(root);
        return o instanceof GamePage ? (GamePage) o : null;
    }

    /**
     * For the activity's dispatchKeyEvent, right after {@link StepOut#dispatchKey}: while a page
     * is open it takes B / Back (close), Y (options), X / LB / RB (nothing). True when used.
     */
    public static boolean dispatchKey(ViewGroup root, KeyEvent event) {
        return PageKit.dispatchKey(root, event);
    }

    private GamePage(Activity activity, FrameLayout root, View from, Item item, Callbacks callbacks) {
        super(activity, root, from);
        this.item = item;
        this.cb = callbacks;
        this.from = from;
        this.key = item.pcUuid + "/" + item.appId + "/" + item.kind;
        this.pcName = item.pcName != null ? item.pcName : "";
        this.pcState = item.pcState;
        this.fav = item.favourite;
        this.main = MainSettings.read(activity);
        this.resolutions = resolutionChoices(activity);
        this.ov = GameOverrides.get(activity, item.pcUuid, item.appId);
        if (ov.hasResolution() && indexOfResolution() < 0) {
            resolutions.add(new int[]{ov.width, ov.height, ov.fps});
        }
        Context c = activity;
        setBackgroundColor(ClueUi.BG);

        addView(backdrop(c), new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View scrim = new View(c);
        scrim.setBackground(PageKit.layers(
                PageKit.linear(90, new int[]{ClueUi.alpha(ClueUi.BG, 0.8f), ClueUi.alpha(ClueUi.BG, 0.45f), ClueUi.alpha(ClueUi.BG, 0.15f)},
                        new float[]{0f, 0.45f, 1f}, 0),
                PageKit.linear(180, new int[]{ClueUi.alpha(ClueUi.BG, 0f), ClueUi.alpha(ClueUi.BG, 0.5f), ClueUi.alpha(ClueUi.BG, 0.9f)},
                        new float[]{0f, 0.5f, 1f}, 0)));
        addView(scrim, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        viewport = new PageKit.Viewport(c);
        viewport.setClipChildren(false);
        viewport.setClipToPadding(false);
        addView(viewport, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        track = new FrameLayout(c);
        track.setClipChildren(false);
        track.setClipToPadding(false);
        viewport.addView(track, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        vtrack = new PageKit.VTrack(viewport, track, 0, ClueUi.dpf(c, 108)); // clear of the legend scrim
        PageKit.addLegendScrim(this);

        if (item.hero != null && item.kind == KIND_GAME) {
            track.addView(new HeroView(c, item.hero), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(c, 380)));
        }
        LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(0, 0, 0, ClueUi.dp(c, 112)); // the last row can scroll above the legend scrim
        track.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(head(c));
        content.addView(card(c));

        back = new FrameLayout(c);
        back.setId(R.id.clue_gp_back);
        back.setBackground(ClueUi.boxButton(c));
        back.setFocusable(true);
        back.setClickable(true);
        back.setContentDescription(c.getString(R.string.clue_gp_back));
        ClueUi.press(back);
        ImageView backIcon = ClueUi.icon(c, R.drawable.clue_ic_back, ClueUi.TEXT, 20);
        ((FrameLayout) back).addView(backIcon, new FrameLayout.LayoutParams(ClueUi.dp(c, 20), ClueUi.dp(c, 20), Gravity.CENTER));
        back.setOnClickListener(v -> onBack());
        LayoutParams blp = new LayoutParams(ClueUi.dp(c, 44), ClueUi.dp(c, 44));
        blp.leftMargin = ClueUi.dp(c, 24);
        blp.topMargin = ClueUi.dp(c, 20);
        addView(back, blp);

        paintPrimary();
        paintFav();
        paintSettings(false);
        setOnClosed(() -> cb.onClosed(item));
    }

    // ---------- public state ----------

    public Item item() {
        return item;
    }

    /**
     * The host session actions to offer under Options ({@code com.clue.net.HostSession.offersFor}),
     * once the PC has answered; empty (the default) offers none.
     */
    public void setSessionActions(List<String> actions) {
        sessionActions = actions != null ? actions : java.util.Collections.emptyList();
    }

    /**
     * The launcher is back in front (from Settings, opened here by "Controller settings", or from a
     * stream): the main settings may have changed, so the card's summary is read again.
     */
    public void refreshMain() {
        main = MainSettings.read(activity);
        paintSettings(false);
    }

    /** The PC's state now; setPcState does nothing for the same one. */
    public int pcState() {
        return pcState;
    }

    /** The PC's state changed (it woke, or went to sleep). */
    public void setPcState(int state) {
        if (state == pcState) {
            return;
        }
        pcState = state;
        item.pcState = state;
        paintPrimary();
        refreshLegend();
    }

    public void setFavourite(boolean favourite) {
        fav = favourite;
        item.favourite = favourite;
        paintFav();
        refreshLegend();
    }

    /** Closes the page with its motion; focus goes back to the tile. */
    public void close() {
        close(null);
    }

    // ---------- building ----------

    private View backdrop(Context c) {
        ImageView bd = new ImageView(c);
        bd.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bd.setImageDrawable(art(c));
        bd.setScaleX(1.24f); // inset: -12%
        bd.setScaleY(1.24f);
        if (Build.VERSION.SDK_INT >= 31) {
            // blur(56px) saturate(1.1): a CSS blur is a sigma, RenderEffect wants Skia's radius
            float sigma = ClueUi.dpf(c, 56) / 1.24f;
            float radius = Math.max(1f, (sigma - 0.5f) / 0.57735f);
            ColorMatrix sat = new ColorMatrix();
            sat.setSaturation(1.1f);
            bd.setRenderEffect(RenderEffect.createChainEffect(
                    RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(sat)),
                    RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)));
            bd.setAlpha(0.7f);
        } else {
            bd.setAlpha(0.3f);
        }
        return bd;
    }

    /** The item's art: box art, a mode's gradient, or today's grey no-art diagonal. */
    private Drawable art(Context c) {
        if (item.kind == KIND_MODE) {
            return modeArt(c, 0);
        }
        if (item.cover != null) {
            Drawable.ConstantState s = item.cover.getConstantState();
            return s != null ? s.newDrawable(c.getResources()).mutate() : item.cover;
        }
        return noArt(0);
    }

    private Drawable modeArt(Context c, float radius) {
        switch (item.modeStyle) {
            case STYLE_DESKTOP:
                return ClueUi.gradient(ClueUi.DESKTOP, ClueUi.DESKTOP_DARK, radius);
            case STYLE_XBOX:
                return ClueUi.gradient(ClueUi.XBOX_A, ClueUi.XBOX_B, radius);
            default:
                return ClueUi.gradient(ClueUi.SURFACE_RAISED, ClueUi.RAIL_BG, radius);
        }
    }

    // linear-gradient(118deg, white .6 0, .535 38%, .43 39%, .355 70%, .14 100%) over the page colour
    private static Drawable noArt(float radius) {
        return PageKit.layers(ClueUi.round(ClueUi.BG, radius, 0, 0),
                PageKit.linear(118, new int[]{0x99FFFFFF, 0x88FFFFFF, 0x6EFFFFFF, 0x5AFFFFFF, 0x24FFFFFF},
                        new float[]{0f, 0.38f, 0.39f, 0.70f, 1f}, radius));
    }

    /** gp-cover: 200 x 300, 14dp corners, the art, and a hairline; also used for the flight. */
    private FrameLayout buildCover(Context c) {
        FrameLayout f = new FrameLayout(c);
        final float r = ClueUi.dpf(c, 14);
        f.setClipToOutline(true);
        f.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                Object tag = view.getTag(R.id.clue_page_radius);
                float radius = tag instanceof Float ? (Float) tag : r;
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        f.setBackgroundColor(ClueUi.SURFACE_RAISED);
        if (item.kind == KIND_MODE) {
            f.setBackground(modeArt(c, 0));
            int tint = item.modeStyle == STYLE_DESKTOP ? ClueUi.DESKTOP_INK : item.modeStyle == STYLE_XBOX ? 0xFFFFFFFF : ClueUi.ACCENT;
            if (item.modeIcon != 0) {
                ImageView icon = ClueUi.icon(c, item.modeIcon, tint, 96);
                f.addView(icon, new FrameLayout.LayoutParams(ClueUi.dp(c, 96), ClueUi.dp(c, 96), Gravity.CENTER));
            }
        } else if (item.cover != null) {
            ImageView art = new ImageView(c);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.setImageDrawable(art(c));
            f.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            f.setBackground(noArt(0));
            View shade = new View(c);
            shade.setBackground(PageKit.linear(0, new int[]{0xCC000000, 0x00000000, 0x00000000}, new float[]{0f, 0.5f, 1f}, 0));
            f.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            TextView t = ClueUi.text(c, 17, ClueUi.TEXT, 500);
            t.setSingleLine(false);
            t.setMaxLines(4);
            t.setGravity(Gravity.CENTER);
            t.setText(item.title);
            int p = ClueUi.dp(c, 16);
            t.setPadding(p, p, p, p);
            f.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        f.setForeground(ClueUi.round(0, r, ClueUi.STROKE, ClueUi.dp(c, 1)));
        return f;
    }

    private View head(Context c) {
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        head.setPadding(ClueUi.dp(c, 88), ClueUi.dp(c, 84), ClueUi.dp(c, 56), 0);
        head.setTag(R.id.clue_page_section, PageKit.VTrack.SECTION);

        cover = buildCover(c);
        head.addView(cover, new LinearLayout.LayoutParams(ClueUi.dp(c, 200), ClueUi.dp(c, 300)));

        LinearLayout info = new LinearLayout(c);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setClipChildren(false);
        info.setClipToPadding(false);
        info.setPadding(0, ClueUi.dp(c, 12), 0, 0);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = ClueUi.dp(c, 32);
        head.addView(info, ilp);

        // Chips: store and installed, only when a host library API gave them
        if (item.kind == KIND_GAME && (item.store != null || item.installed != null)) {
            LinearLayout chips = new LinearLayout(c);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            if (item.store != null) {
                chips.addView(PageKit.chip(c, storeIcon(item.store), item.store, true), chipParams(c, 0));
            }
            if (item.installed != null) {
                chips.addView(PageKit.chip(c, item.installed ? R.drawable.clue_ic_check : 0,
                        c.getString(item.installed ? R.string.clue_gp_installed : R.string.clue_gp_not_installed), true),
                        chipParams(c, chips.getChildCount() > 0 ? 8 : 0));
            }
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = ClueUi.dp(c, 14);
            info.addView(chips, clp);
        }

        String name = item.title != null ? item.title : "";
        TextView title = ClueUi.text(c, name.length() > 28 ? 38 : 46, ClueUi.TEXT, 700);
        title.setSingleLine(false);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLetterSpacing(-0.02f);
        if (Build.VERSION.SDK_INT >= 28) {
            title.setLineHeight(Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, (name.length() > 28 ? 38 : 46) * 1.05f,
                    c.getResources().getDisplayMetrics())));
        }
        title.setShadowLayer(ClueUi.dpf(c, 12), 0, 0, 0x99000000);
        title.setText(name);
        title.setPadding(0, 0, 0, ClueUi.dp(c, 2));
        info.addView(title);

        if (item.kind == KIND_MODE && item.modeLine != null) {
            TextView line = ClueUi.text(c, 16, ClueUi.TEXT_DIM, 500);
            line.setText(item.modeLine);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = ClueUi.dp(c, 10);
            info.addView(line, llp);
        }

        // gp-pc: monitor icon, PC name, status dot and state
        LinearLayout pc = new LinearLayout(c);
        pc.setOrientation(LinearLayout.HORIZONTAL);
        pc.setGravity(Gravity.CENTER_VERTICAL);
        pc.addView(ClueUi.icon(c, R.drawable.clue_ic_monitor, ClueUi.TEXT_DIM, 18));
        TextView pcText = ClueUi.text(c, 16, ClueUi.TEXT_DIM, 500);
        pcText.setText(item.kind == KIND_APP ? c.getString(R.string.clue_gp_on_pc, pcName) : pcName);
        pc.addView(pcText, gapParams(c, 8));
        pcDot = new View(c);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ClueUi.dp(c, 8), ClueUi.dp(c, 8));
        dlp.leftMargin = ClueUi.dp(c, 14);
        pc.addView(pcDot, dlp);
        pcStateText = ClueUi.text(c, 16, ClueUi.TEXT_DIM, 500);
        pc.addView(pcStateText, gapParams(c, 8));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = ClueUi.dp(c, 12);
        info.addView(pc, plp);

        // gp-btns: Play, Favourite, Options
        LinearLayout btns = new LinearLayout(c);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setClipChildren(false);
        btns.setClipToPadding(false);
        play = button(c);
        play.setId(R.id.clue_gp_play);
        playIcon = (ImageView) play.getChildAt(0);
        playText = (TextView) play.getChildAt(1);
        play.setOnClickListener(v -> onPlayClicked());
        btns.addView(play, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 58)));
        if (item.kind != KIND_MODE) {
            favBtn = button(c);
            favBtn.setId(R.id.clue_gp_fav);
            favIcon = (ImageView) favBtn.getChildAt(0);
            favText = (TextView) favBtn.getChildAt(1);
            favBtn.setBackground(ClueUi.secondaryButton(c));
            ClueUi.press(favBtn);
            favText.setTextColor(ClueUi.TEXT);
            favBtn.setOnClickListener(v -> {
                fav = !fav;
                item.favourite = fav;
                paintFav();
                refreshLegend();
                cb.onFavourite(item, fav);
            });
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 58));
            flp.leftMargin = ClueUi.dp(c, 12);
            btns.addView(favBtn, flp);
        }
        more = new LinearLayout(c);
        more.setId(R.id.clue_gp_more);
        more.setGravity(Gravity.CENTER);
        more.setBackground(ClueUi.secondaryButton(c));
        more.setFocusable(true);
        more.setClickable(true);
        more.setContentDescription(c.getString(R.string.clue_gp_options));
        ClueUi.press(more);
        more.addView(ClueUi.icon(c, R.drawable.ic_clue_qm_more, ClueUi.TEXT, 24));
        more.setOnClickListener(v -> options());
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ClueUi.dp(c, 58), ClueUi.dp(c, 58));
        mlp.leftMargin = ClueUi.dp(c, 12);
        btns.addView(more, mlp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = ClueUi.dp(c, 24);
        info.addView(btns, blp);
        return head;
    }

    private static int storeIcon(String store) {
        String s = store.toLowerCase(Locale.ROOT);
        return s.contains("xbox") ? R.drawable.clue_ic_xbox : s.contains("steam") ? R.drawable.clue_ic_steam : 0;
    }

    private static LinearLayout.LayoutParams chipParams(Context c, int left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 26));
        lp.leftMargin = ClueUi.dp(c, left);
        return lp;
    }

    private static LinearLayout.LayoutParams gapParams(Context c, int left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = ClueUi.dp(c, left);
        return lp;
    }

    /** .btn: 58dp, 12dp corners, 18sp bold with 0.03em tracking, a 24dp icon 12dp before the label. */
    private static LinearLayout button(Context c) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(ClueUi.dp(c, 22), 0, ClueUi.dp(c, 28), 0);
        b.setFocusable(true);
        b.setClickable(true);
        b.addView(ClueUi.icon(c, R.drawable.clue_ic_play, ClueUi.INK, 24));
        TextView t = ClueUi.text(c, 18, ClueUi.INK, 700);
        t.setLetterSpacing(0.03f);
        b.addView(t, gapParams(c, 12));
        return b;
    }

    private View card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        int p6 = ClueUi.dp(c, 6);
        card.setPadding(p6, p6, p6, p6);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setBackground(ClueUi.round(0xEB121417, ClueUi.dpf(c, 14), ClueUi.STROKE, ClueUi.dp(c, 1)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = ClueUi.dp(c, 320);
        lp.rightMargin = ClueUi.dp(c, 56);
        lp.topMargin = ClueUi.dp(c, 28);
        card.setLayoutParams(lp);

        // gp-chead: what this game streams at, and where that comes from
        LinearLayout chead = new LinearLayout(c);
        chead.setOrientation(LinearLayout.HORIZONTAL);
        chead.setPadding(ClueUi.dp(c, 14), ClueUi.dp(c, 14), ClueUi.dp(c, 14), ClueUi.dp(c, 16));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(ClueUi.sectionLabel(c, c.getString(noun(R.string.clue_gp_settings_game, R.string.clue_gp_settings_app, R.string.clue_gp_settings_mode))));
        sum = ClueUi.text(c, 20, ClueUi.TEXT, 500);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ClueUi.dp(c, 8);
        texts.addView(sum, slp);
        chead.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        src = PageKit.chip(c, 0, "", true);
        LinearLayout.LayoutParams srcp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 26));
        srcp.leftMargin = ClueUi.dp(c, 16);
        srcp.topMargin = ClueUi.dp(c, 2);
        chead.addView(src, srcp);
        card.addView(chead);
        View line = new View(c);
        line.setBackgroundColor(ClueUi.STROKE);
        LinearLayout.LayoutParams linep = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ClueUi.dp(c, 1)));
        linep.bottomMargin = p6;
        card.addView(line, linep);

        customise = new Row(c, R.drawable.clue_ic_tune, c.getString(R.string.clue_gp_customise),
                c.getString(noun(R.string.clue_gp_customise_game, R.string.clue_gp_customise_app, R.string.clue_gp_customise_mode)), true, 0);
        card.addView(customise.root);
        sub = new LinearLayout(c);
        sub.setOrientation(LinearLayout.VERTICAL);
        sub.setClipChildren(false);
        sub.setClipToPadding(false);
        res = new Row(c, R.drawable.clue_ic_monitor, c.getString(R.string.clue_gp_resolution), "", true, 52);
        bit = new Row(c, R.drawable.clue_ic_wifi, c.getString(R.string.clue_gp_bitrate), "", true, 52);
        reset = new Row(c, R.drawable.clue_ic_history, c.getString(R.string.clue_gp_reset), c.getString(R.string.clue_gp_reset_sub), false, 52);
        sub.addView(res.root);
        sub.addView(bit.root);
        if (showDisplay()) {
            disp = new Row(c, R.drawable.clue_ic_desktop, c.getString(R.string.clue_gp_display), "", true, 52);
            scale = new Row(c, R.drawable.clue_ic_set_view, c.getString(R.string.clue_gp_display_scale), "", true, 52);
            sub.addView(disp.root);
            sub.addView(scale.root);
        }
        sub.addView(reset.root);
        card.addView(sub);
        quit = new Row(c, R.drawable.clue_ic_stop,
                c.getString(noun(R.string.clue_gp_quit_game, R.string.clue_gp_quit_app, R.string.clue_gp_quit_mode)), "", false, 0);
        quitSwitch = new ClueSwitchView(c);
        LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swp.leftMargin = ClueUi.dp(c, 16);
        quit.root.addView(quitSwitch, swp);
        card.addView(quit.root);
        ctrl = new Row(c, R.drawable.clue_ic_gamepad, c.getString(R.string.clue_gp_controller), c.getString(R.string.clue_gp_controller_sub), true, 0);
        card.addView(ctrl.root);
        String played = playedLine(c);
        if (item.kind == KIND_GAME && played != null) {
            LinearLayout info = new LinearLayout(c);
            info.setOrientation(LinearLayout.HORIZONTAL);
            info.setGravity(Gravity.CENTER_VERTICAL);
            info.setMinimumHeight(ClueUi.dp(c, 56));
            info.setPadding(ClueUi.dp(c, 14), 0, ClueUi.dp(c, 14), 0);
            info.addView(ClueUi.icon(c, R.drawable.clue_ic_play_circle, ClueUi.SET_ICON, 22));
            TextView t = ClueUi.text(c, 15, ClueUi.TEXT_DIM, 400);
            t.setText(played);
            info.addView(t, gapParams(c, 16));
            card.addView(info);
        }

        res.aLabel = bit.aLabel = c.getString(R.string.clue_gp_change);
        reset.aLabel = c.getString(R.string.clue_gp_reset_action);
        ctrl.aLabel = c.getString(R.string.clue_gp_open);
        customise.root.setOnClickListener(v -> {
            if (ov.isCustom()) {
                res.root.requestFocus();
                return;
            }
            boolean open = !isOpen();
            customiseOpen.put(key, open);
            paintSettings(true);
            refreshLegend();
            if (open) {
                res.root.requestFocus();
            }
        });
        res.root.setOnClickListener(v -> pickResolution());
        bit.root.setOnClickListener(v -> pickBitrate());
        if (disp != null) {
            disp.aLabel = scale.aLabel = c.getString(R.string.clue_gp_change);
            disp.root.setOnClickListener(v -> pickDisplay());
            scale.root.setOnClickListener(v -> pickScale());
        }
        reset.root.setOnClickListener(v -> {
            customise.root.requestFocus();
            GameOverrides.reset(activity, item.pcUuid, item.appId);
            ov = GameOverrides.get(activity, item.pcUuid, item.appId);
            paintSettings(true);
            refreshLegend();
        });
        quit.root.setOnClickListener(v -> {
            ov.quitOnLeave = !ov.quitOnLeave;
            GameOverrides.setQuitOnLeave(activity, item.pcUuid, item.appId, ov.quitOnLeave);
            paintSettings(true);
            refreshLegend();
        });
        ctrl.root.setOnClickListener(v -> PageKit.dialog(activity, c.getString(R.string.clue_gp_controller),
                c.getString(R.string.clue_gp_controller_text), null,
                new CharSequence[]{c.getString(R.string.clue_gp_cancel), c.getString(R.string.clue_gp_open_settings)},
                new Runnable[]{null, () -> cb.onControllerSettings(item)}));
        return card;
    }

    private String playedLine(Context c) {
        if (item.playTime != null && item.lastPlayed != null) {
            return c.getString(R.string.clue_gp_play_time_last, item.playTime, item.lastPlayed);
        }
        if (item.playTime != null) {
            return c.getString(R.string.clue_gp_play_time, item.playTime);
        }
        if (item.lastPlayed != null) {
            return c.getString(R.string.clue_gp_last_played, item.lastPlayed);
        }
        return null;
    }

    private int noun(int game, int app, int mode) {
        return item.kind == KIND_MODE ? mode : item.kind == KIND_APP ? app : game;
    }

    /** gp-row: 64dp, 12dp corners, icon, label and sub, a value, and a chevron or a switch. */
    private final class Row {
        final LinearLayout root;
        final TextView label, sub, value;
        final ImageView chevron;
        String aLabel;

        Row(Context c, int icon, String l, String s, boolean chev, int indentDp) {
            root = new LinearLayout(c);
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.setGravity(Gravity.CENTER_VERTICAL);
            root.setMinimumHeight(ClueUi.dp(c, 64));
            root.setPadding(ClueUi.dp(c, indentDp > 0 ? indentDp : 14), ClueUi.dp(c, 8), ClueUi.dp(c, 14), ClueUi.dp(c, 8));
            root.setBackground(PageKit.ringBackground(c, 12));
            root.setFocusable(true);
            root.setClickable(true);
            ClueUi.pressSubtle(root);
            root.addView(ClueUi.icon(c, icon, ClueUi.SET_ICON, 22));
            LinearLayout tx = new LinearLayout(c);
            tx.setOrientation(LinearLayout.VERTICAL);
            label = ClueUi.text(c, 17, ClueUi.TEXT, 500);
            label.setText(l);
            tx.addView(label);
            sub = ClueUi.text(c, 14, ClueUi.TEXT_DIM, 400);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = ClueUi.dp(c, 2);
            tx.addView(sub, slp);
            setSub(s);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = ClueUi.dp(c, 16);
            root.addView(tx, tlp);
            value = ClueUi.text(c, 15, ClueUi.TEXT_DIM, 500);
            root.addView(value, gapParams(c, 16));
            if (chev) {
                chevron = ClueUi.icon(c, R.drawable.clue_ic_chevron_right, ClueUi.TEXT_DIM, 20);
                ((LinearLayout.LayoutParams) chevron.getLayoutParams()).leftMargin = ClueUi.dp(c, 16);
                root.addView(chevron);
            } else {
                chevron = null;
            }
        }

        void setSub(String s) {
            sub.setText(s);
            sub.setVisibility(s == null || s.isEmpty() ? GONE : VISIBLE);
        }

        void setValue(String v) {
            value.setText(v);
            value.setVisibility(v == null || v.isEmpty() ? GONE : VISIBLE);
        }
    }

    // ---------- painting ----------

    private void paintPrimary() {
        Context c = activity;
        boolean online = pcState == PC_ONLINE;
        play.setAlpha(pcState == PC_WAKING ? 0.75f : 1f);
        int ink = ClueUi.INK;
        if (pcState == PC_CHECKING) {
            // CLUE: not known yet whether the PC is on: Play shows what it will be, dimmed, until it answers
            play.setBackground(ClueUi.secondaryButton(c));
            ClueUi.press(play);
            play.setAlpha(0.5f);
            ink = ClueUi.TEXT_DIM;
            playIcon.setImageResource(item.kind == KIND_MODE && item.modeIcon != 0 ? item.modeIcon : R.drawable.clue_ic_play);
            playText.setText(R.string.clue_pcs_checking);
            play.setTag(c.getString(R.string.clue_pcs_checking));
        } else if (pcState == PC_OFFLINE) {
            // The PC can't be woken from here (no wake address): say so, nothing to press
            play.setBackground(ClueUi.secondaryButton(c));
            ClueUi.press(play);
            play.setAlpha(0.5f);
            ink = ClueUi.TEXT_DIM;
            playIcon.setImageResource(R.drawable.clue_ic_power);
            playText.setText(R.string.clue_pc_offline_no_wake);
            play.setTag(c.getString(R.string.clue_legend_select));
        } else if (!online) {
            play.setBackground(ClueUi.gradientButton(c, ClueUi.ACCENT, ClueUi.ACCENT_DARK, ClueUi.ACCENT_FOCUS_A, ClueUi.ACCENT_FOCUS_B, 12));
            ClueUi.pressPrimary(play);
            playIcon.setImageResource(R.drawable.clue_ic_power);
            playText.setText(pcState == PC_WAKING ? c.getString(R.string.clue_gp_waking) : c.getString(R.string.clue_gp_wake_pc, pcName));
            play.setTag(c.getString(pcState == PC_WAKING ? R.string.clue_gp_waking : R.string.clue_gp_wake)); // CLUE: A waits while waking
        } else if (item.kind == KIND_MODE) {
            if (item.modeStyle == STYLE_DESKTOP) {
                play.setBackground(ClueUi.gradientButton(c, ClueUi.DESKTOP, ClueUi.DESKTOP_DARK, ClueUi.DESKTOP_FOCUS_A, ClueUi.DESKTOP_FOCUS_B, 12));
                ClueUi.pressPrimary(play);
                ink = ClueUi.DESKTOP_INK;
            } else if (item.modeStyle == STYLE_XBOX) {
                play.setBackground(ClueUi.gradientButton(c, ClueUi.XBOX_A, ClueUi.XBOX_B, ClueUi.XBOX_FOCUS_A, ClueUi.XBOX_FOCUS_B, 12));
                ClueUi.pressPrimary(play);
                ink = 0xFFFFFFFF;
            } else {
                play.setBackground(ClueUi.secondaryButton(c));
                ClueUi.press(play);
                ink = ClueUi.TEXT;
            }
            playIcon.setImageResource(item.modeIcon != 0 ? item.modeIcon : R.drawable.clue_ic_play);
            playText.setText(item.running ? R.string.clue_legend_resume : R.string.clue_gp_launch); // CLUE: running
            play.setTag(c.getString(item.running ? R.string.clue_legend_resume : R.string.clue_gp_launch));
        } else {
            play.setBackground(ClueUi.gradientButton(c, ClueUi.ACCENT, ClueUi.ACCENT_DARK, ClueUi.ACCENT_FOCUS_A, ClueUi.ACCENT_FOCUS_B, 12));
            ClueUi.pressPrimary(play);
            playIcon.setImageResource(R.drawable.clue_ic_play);
            playText.setText(item.running ? R.string.clue_legend_resume : R.string.clue_gp_play); // CLUE: running
            play.setTag(c.getString(item.running ? R.string.clue_legend_resume : R.string.clue_gp_play));
        }
        playText.setTextColor(ink);
        boolean secondaryMode = online && item.kind == KIND_MODE && item.modeStyle == STYLE_SECONDARY;
        playIcon.setImageTintList(android.content.res.ColorStateList.valueOf(secondaryMode ? ClueUi.ACCENT : ink));
        int dot = pcState == PC_ONLINE ? ClueUi.ONLINE : pcState == PC_OFFLINE ? ClueUi.DANGER : ClueUi.TEXT_DIM;
        pcDot.setBackground(ClueUi.round(dot, ClueUi.dpf(c, 4), 0, 0));
        if (pcState == PC_CHECKING && pcDotPulse == null) {
            pcDotPulse = ClueUi.breathe(pcDot); // CLUE
        } else if (pcState != PC_CHECKING && pcDotPulse != null) {
            pcDotPulse.run();
            pcDotPulse = null;
        }
        pcStateText.setText(pcState == PC_ONLINE ? R.string.clue_gp_online : pcState == PC_WAKING ? R.string.clue_gp_waking
                : pcState == PC_OFFLINE ? R.string.clue_gp_offline : pcState == PC_CHECKING ? R.string.clue_pcs_checking
                : R.string.clue_gp_asleep);
    }

    private void paintFav() {
        if (favBtn == null) {
            return;
        }
        favIcon.setImageResource(fav ? R.drawable.clue_ic_star : R.drawable.clue_ic_star_outline);
        favIcon.setImageTintList(android.content.res.ColorStateList.valueOf(ClueUi.ACCENT));
        favText.setText(fav ? R.string.clue_gp_in_favourites : R.string.clue_gp_favourite);
        favBtn.setTag(activity.getString(fav ? R.string.clue_gp_remove_favourite : R.string.clue_gp_add_favourite));
    }

    private boolean isOpen() {
        Boolean b = customiseOpen.get(key);
        return b != null && b;
    }

    private void paintSettings(boolean animate) {
        Context c = activity;
        boolean r = ov.hasResolution(), b = ov.hasBitrate(), d = disp != null && ov.hasDisplay(), custom = r || b || d;
        int w = r ? ov.width : main.width, h = r ? ov.height : main.height, fps = r ? ov.fps : main.fps;
        int kbps = b ? ov.bitrateKbps : main.bitrateKbps;
        String resText = c.getString(R.string.clue_gp_resolution_only, w, h);
        String fpsText = c.getString(R.string.clue_gp_fps_value, fps);
        String bitText = mbps(c, kbps);
        sum.setText(resText + " · " + fpsText + " · " + bitText + " · " + main.codec);
        String customText = c.getString(noun(R.string.clue_gp_custom_game, R.string.clue_gp_custom_app, R.string.clue_gp_custom_mode));
        ((TextView) src.getChildAt(0)).setText(custom ? customText : c.getString(R.string.clue_gp_main_settings));
        ((TextView) src.getChildAt(0)).setTextColor(custom ? ClueUi.TEXT : ClueUi.TEXT_DIM);
        PageKit.styleChip(c, src, !custom);
        String mainText = c.getString(R.string.clue_gp_main_settings);
        res.setSub(r ? customText : mainText);
        res.setValue(resText + " · " + fpsText);
        bit.setSub(b ? customText : mainText);
        bit.setValue(bitText);
        if (disp != null) {
            disp.setSub(ov.hostDisplay != null ? customText : mainText);
            disp.setValue(c.getString(displayLabel(ov.hostDisplay)));
            scale.setSub(ov.displayScale > 0 ? customText : mainText);
            scale.setValue(ov.displayScale > 0 ? c.getString(R.string.clue_gp_display_scale_value, ov.displayScale)
                    : c.getString(R.string.clue_gp_display_host));
        }

        boolean opened = isOpen() || custom;
        boolean wasOn = sub.getVisibility() == VISIBLE;
        sub.setVisibility(opened ? VISIBLE : GONE);
        boolean resetWasShown = reset.root.getVisibility() == VISIBLE;
        reset.root.setVisibility(custom ? VISIBLE : GONE);
        if (opened && !wasOn) {
            // The sub rows come in rising 6dp, 55ms apart (swap-in)
            swapIn(res.root, 0, animate);
            swapIn(bit.root, 55, animate);
            if (disp != null) {
                swapIn(disp.root, 80, animate);
                swapIn(scale.root, 95, animate);
            }
            if (custom) {
                swapIn(reset.root, 110, animate);
            }
        } else if (opened && custom && !resetWasShown) {
            swapIn(reset.root, 110, animate);
        }
        rotate(customise.chevron, opened ? 90 : 0, animate);
        customise.aLabel = c.getString(opened && !custom ? R.string.clue_gp_close : R.string.clue_gp_customise);

        quitSwitch.setOn(ov.quitOnLeave, animate);
        quit.setSub(ov.quitOnLeave ? c.getString(R.string.clue_gp_quit_on) : c.getString(R.string.clue_gp_quit_off, pcName));
        quit.aLabel = c.getString(ov.quitOnLeave ? R.string.clue_gp_turn_off : R.string.clue_gp_turn_on);
    }

    private static String mbps(Context c, int kbps) {
        return c.getString(R.string.clue_gp_mbps, Math.round(kbps / 1000f));
    }

    private void swapIn(View v, long delay, boolean animate) {
        if (!animate) {
            return;
        }
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(6 * dp);
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(220).setInterpolator(ClueUi.EASE).start();
    }

    private static void rotate(View v, float to, boolean animate) {
        if (v == null) {
            return;
        }
        v.animate().cancel();
        if (animate) {
            v.animate().rotation(to).setDuration(220).setInterpolator(ClueUi.EASE).start();
        } else {
            v.setRotation(to);
        }
    }

    // ---------- legend ----------

    @Override
    protected View defaultFocus() {
        return play;
    }

    @Override
    protected ClueLegend.Hint[] hintsFor(View f) {
        String a = null;
        if (f != null) {
            for (Row r : new Row[]{customise, res, bit, disp, scale, reset, quit, ctrl}) {
                if (r != null && f == r.root) {
                    a = r.aLabel;
                }
            }
            if (a == null && f.getTag() instanceof String) {
                a = (String) f.getTag();
            }
            if (f == back) {
                a = activity.getString(R.string.clue_gp_back);
            } else if (f == more) {
                a = activity.getString(R.string.clue_gp_options);
            }
        }
        if (a == null) {
            a = activity.getString(R.string.clue_gp_select);
        }
        return new ClueLegend.Hint[]{hintB(), hintY(), hintA(a)};
    }

    @Override
    protected void onFocusMoved(View focused) {
        vtrack.reveal(focused, true);
    }

    // ---------- actions ----------

    private void onPlayClicked() {
        if (pcState == PC_ASLEEP) {
            pcState = PC_WAKING;
            item.pcState = PC_WAKING;
            paintPrimary();
            refreshLegend();
            cb.onWake(item);
        } else if (pcState == PC_ONLINE) {
            cb.onPlay(item);
        }
    }

    @Override
    protected void onY(View focused) {
        options();
    }

    private void options() {
        Context c = activity;
        View f = findFocus();
        View back = f != null ? f : more;
        List<PageKit.Item> items = PageKit.list();
        // The host's session actions first (Rubylight's native API), each after a confirmation
        for (final String action : sessionActions) {
            final int label, sub, title, text, icon;
            if (HostSession.CONTINUE_HERE.equals(action)) {
                label = R.string.clue_gp_continue_here;
                sub = R.string.clue_gp_continue_here_sub;
                title = R.string.clue_gp_continue_here_title;
                text = R.string.clue_gp_continue_here_text;
                icon = R.drawable.clue_ic_play;
            } else if (HostSession.END.equals(action)) {
                label = R.string.clue_gp_end_session;
                sub = R.string.clue_gp_end_session_sub;
                title = R.string.clue_gp_end_session_title;
                text = R.string.clue_gp_end_session_text;
                icon = R.drawable.clue_ic_logout;
            } else if (HostSession.CLOSE_GAME.equals(action)) {
                label = R.string.clue_gp_close_game;
                sub = R.string.clue_gp_close_game_sub;
                title = R.string.clue_gp_close_game_title;
                text = R.string.clue_gp_close_game_text;
                icon = R.drawable.clue_ic_stop;
            } else {
                continue;
            }
            items.add(new PageKit.Item(icon, c.getString(label), c.getString(sub, pcName), false, () -> PageKit.dialog(activity,
                    c.getString(title, item.title), c.getString(text, pcName), null,
                    new CharSequence[]{c.getString(R.string.clue_gp_cancel), c.getString(label)},
                    new Runnable[]{null, () -> cb.onSessionAction(item, action)})));
        }
        // CLUE: a running game can be quit from here too, as from its long-press menu, unless the host's
        // own Close game is already offered above (it asks before quitting)
        if (item.running && item.kind != KIND_MODE && !sessionActions.contains(HostSession.CLOSE_GAME)) {
            items.add(new PageKit.Item(R.drawable.clue_ic_stop, c.getString(R.string.applist_menu_quit), null, false,
                    () -> cb.onQuit(item)));
        }
        String noun = c.getString(noun(R.string.clue_gp_hide_game, R.string.clue_gp_hide_app, R.string.clue_gp_hide_app));
        if (item.kind != KIND_MODE && item.hidden) {
            // CLUE: a hidden game's page (hidden games listed) brings it back instead of hiding it again
            items.add(new PageKit.Item(R.drawable.clue_ic_lock, c.getString(R.string.clue_menu_unhide),
                    c.getString(R.string.clue_menu_unhide_sub), false, () -> {
                        cb.onHide(item);
                        item.hidden = false;
                    }));
        } else if (item.kind != KIND_MODE) {
            items.add(new PageKit.Item(R.drawable.clue_ic_lock, noun, null, false, () -> PageKit.dialog(activity,
                    c.getString(R.string.clue_gp_hide_title, item.title),
                    c.getString(item.kind == KIND_APP ? R.string.clue_gp_hide_text_app : R.string.clue_gp_hide_text_game, pcName), null,
                    new CharSequence[]{c.getString(R.string.clue_gp_cancel), c.getString(R.string.clue_gp_hide)},
                    new Runnable[]{null, () -> {
                        cb.onHide(item);
                        close(null);
                    }})));
        }
        items.add(new PageKit.Item(R.drawable.clue_ic_desktop, c.getString(R.string.clue_gp_shortcut), c.getString(R.string.clue_gp_shortcut_sub),
                false, () -> cb.onCreateShortcut(item)));
        // CLUE: not offered until onStorePage opens something: AppView's does nothing yet, and a row
        // that does nothing was shown for every Rubylight game
        if (STORE_PAGE_READY && item.kind == KIND_GAME && item.store != null) {
            int icon = storeIcon(item.store);
            items.add(new PageKit.Item(icon != 0 ? icon : R.drawable.clue_ic_desktop, c.getString(R.string.clue_gp_store),
                    c.getString(R.string.clue_gp_store_sub, item.store, pcName), false, () -> cb.onStorePage(item)));
        }
        // CLUE: a mode's place on Home's Modes row (ModeOrder): the controller's way to reorder the modes
        int[] place = item.kind == KIND_MODE ? cb.modePlace(item) : null;
        if (place != null) {
            final int at = place[0];
            if (at > 0) {
                items.add(new PageKit.Item(R.drawable.clue_ic_home, c.getString(R.string.clue_mode_make_main),
                        c.getString(R.string.clue_mode_make_main_sub), false, () -> cb.onMoveMode(item, -at)));
                items.add(new PageKit.Item(R.drawable.clue_ic_back, c.getString(R.string.clue_mode_move_left),
                        c.getString(R.string.clue_mode_move_sub), false, () -> cb.onMoveMode(item, -1)));
            }
            if (at >= 0 && at < place[1] - 1) {
                items.add(new PageKit.Item(R.drawable.clue_ic_chevron_right, c.getString(R.string.clue_mode_move_right),
                        c.getString(R.string.clue_mode_move_sub), false, () -> cb.onMoveMode(item, 1)));
            }
        }
        PageKit.menu(activity, root, more, 12, items, 300, 0, back);
    }

    private void pickResolution() {
        Context c = activity;
        List<PageKit.Item> items = PageKit.list();
        int current = ov.hasResolution() ? indexOfResolution() + 1 : 0;
        items.add(new PageKit.Item(current == 0 ? R.drawable.clue_ic_check : -1, c.getString(R.string.clue_gp_main_settings),
                c.getString(R.string.clue_gp_resolution_value, main.width, main.height, main.fps), false, () -> setResolution(null)));
        for (int i = 0; i < resolutions.size(); i++) {
            final int[] r = resolutions.get(i);
            items.add(new PageKit.Item(current == i + 1 ? R.drawable.clue_ic_check : -1,
                    c.getString(R.string.clue_gp_resolution_value, r[0], r[1], r[2]), null, false, () -> setResolution(r)));
        }
        PageKit.menu(activity, root, res.root, 12, items, 300, current, res.root);
    }

    private void setResolution(int[] r) {
        if (r == null) {
            GameOverrides.setResolution(activity, item.pcUuid, item.appId, 0, 0, 0);
        } else {
            GameOverrides.setResolution(activity, item.pcUuid, item.appId, r[0], r[1], r[2]);
        }
        ov = GameOverrides.get(activity, item.pcUuid, item.appId);
        paintSettings(true);
        refreshLegend();
    }

    private void pickBitrate() {
        Context c = activity;
        List<PageKit.Item> items = PageKit.list();
        int current = 0;
        for (int i = 0; ov.hasBitrate() && i < BITRATES_KBPS.length; i++) {
            if (BITRATES_KBPS[i] == ov.bitrateKbps) {
                current = i + 1;
            }
        }
        items.add(new PageKit.Item(current == 0 ? R.drawable.clue_ic_check : -1, c.getString(R.string.clue_gp_main_settings),
                mbps(c, main.bitrateKbps), false, () -> setBitrate(0)));
        for (int i = 0; i < BITRATES_KBPS.length; i++) {
            final int kbps = BITRATES_KBPS[i];
            items.add(new PageKit.Item(current == i + 1 ? R.drawable.clue_ic_check : -1, mbps(c, kbps), null, false, () -> setBitrate(kbps)));
        }
        PageKit.menu(activity, root, bit.root, 12, items, 300, current, bit.root);
    }

    private void setBitrate(int kbps) {
        GameOverrides.setBitrate(activity, item.pcUuid, item.appId, kbps);
        ov = GameOverrides.get(activity, item.pcUuid, item.appId);
        paintSettings(true);
        refreshLegend();
    }

    // ---------- the PC's display (hosts that take a display choice) ----------

    /** The display rows show for a game or app on a PC that takes the choice; a launch mode keeps its own. */
    private boolean showDisplay() {
        return item.hostDisplay && item.kind != KIND_MODE;
    }

    private static int displayLabel(String arrangement) {
        if (HostDisplayChoice.EXCLUSIVE.equals(arrangement)) {
            return R.string.clue_gp_display_exclusive;
        } else if (HostDisplayChoice.EXTENDED_PRIMARY.equals(arrangement)) {
            return R.string.clue_gp_display_extended_primary;
        } else if (HostDisplayChoice.EXTENDED.equals(arrangement)) {
            return R.string.clue_gp_display_extended;
        } else if (HostDisplayChoice.PHYSICAL.equals(arrangement)) {
            return R.string.clue_gp_display_physical;
        }
        return R.string.clue_gp_display_host;
    }

    private static int displaySub(String arrangement) {
        if (HostDisplayChoice.EXCLUSIVE.equals(arrangement)) {
            return R.string.clue_gp_display_exclusive_sub;
        } else if (HostDisplayChoice.EXTENDED_PRIMARY.equals(arrangement)) {
            return R.string.clue_gp_display_extended_primary_sub;
        } else if (HostDisplayChoice.EXTENDED.equals(arrangement)) {
            return R.string.clue_gp_display_extended_sub;
        }
        return R.string.clue_gp_display_physical_sub;
    }

    private void pickDisplay() {
        Context c = activity;
        List<PageKit.Item> items = PageKit.list();
        int current = 0;
        items.add(new PageKit.Item(ov.hostDisplay == null ? R.drawable.clue_ic_check : -1, c.getString(R.string.clue_gp_display_host),
                c.getString(R.string.clue_gp_display_host_sub, pcName), false, () -> setDisplay(null, ov.displayScale)));
        for (int i = 0; i < HostDisplayChoice.ARRANGEMENTS.length; i++) {
            final String a = HostDisplayChoice.ARRANGEMENTS[i];
            if (a.equals(ov.hostDisplay)) {
                current = i + 1;
            }
            items.add(new PageKit.Item(a.equals(ov.hostDisplay) ? R.drawable.clue_ic_check : -1, c.getString(displayLabel(a)),
                    c.getString(displaySub(a)), false, () -> setDisplay(a, ov.displayScale)));
        }
        PageKit.menu(activity, root, disp.root, 12, items, 340, current, disp.root);
    }

    private void pickScale() {
        Context c = activity;
        List<PageKit.Item> items = PageKit.list();
        int current = 0;
        items.add(new PageKit.Item(ov.displayScale == 0 ? R.drawable.clue_ic_check : -1, c.getString(R.string.clue_gp_display_host),
                c.getString(R.string.clue_gp_display_host_sub, pcName), false, () -> setDisplay(ov.hostDisplay, 0)));
        for (int i = 0; i < HostDisplayChoice.SCALES.length; i++) {
            final int s = HostDisplayChoice.SCALES[i];
            if (s == ov.displayScale) {
                current = i + 1;
            }
            items.add(new PageKit.Item(s == ov.displayScale ? R.drawable.clue_ic_check : -1,
                    c.getString(R.string.clue_gp_display_scale_value, s), null, false, () -> setDisplay(ov.hostDisplay, s)));
        }
        PageKit.menu(activity, root, scale.root, 12, items, 300, current, scale.root);
    }

    private void setDisplay(String arrangement, int displayScale) {
        GameOverrides.setDisplay(activity, item.pcUuid, item.appId, arrangement, displayScale);
        ov = GameOverrides.get(activity, item.pcUuid, item.appId);
        paintSettings(true);
        refreshLegend();
    }

    private int indexOfResolution() {
        for (int i = 0; i < resolutions.size(); i++) {
            int[] r = resolutions.get(i);
            if (r[0] == ov.width && r[1] == ov.height && r[2] == ov.fps) {
                return i;
            }
        }
        return -1;
    }

    // ---------- the cover's flight from the tile ----------

    private void fly(final float[] fromRect) {
        final Context c = activity;
        final FrameLayout flyer = buildCover(c);
        flyer.setElevation(0);
        cover.setVisibility(INVISIBLE);
        final float r0 = ClueUi.dpf(c, 14), r1 = ClueUi.dpf(c, 14);
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(fromRect[2] - fromRect[0]), Math.round(fromRect[3] - fromRect[1]));
        lp.leftMargin = Math.round(fromRect[0]);
        lp.topMargin = Math.round(fromRect[1]);
        root.addView(flyer, lp);
        getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                getViewTreeObserver().removeOnPreDrawListener(this);
                float[] to = PageKit.rectIn(root, cover);
                float ty = getTranslationY(); // the page starts 12dp low; the slot is where it ends
                to[1] -= ty;
                to[3] -= ty;
                ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
                a.setDuration(360);
                a.setInterpolator(ClueUi.EASE);
                a.addUpdateListener(v -> {
                    float f = (float) v.getAnimatedValue();
                    lp.leftMargin = Math.round(lerp(fromRect[0], to[0], f));
                    lp.topMargin = Math.round(lerp(fromRect[1], to[1], f));
                    lp.width = Math.round(lerp(fromRect[2] - fromRect[0], to[2] - to[0], f));
                    lp.height = Math.round(lerp(fromRect[3] - fromRect[1], to[3] - to[1], f));
                    flyer.setLayoutParams(lp);
                    flyer.setTag(R.id.clue_page_radius, lerp(r0, r1, f));
                    flyer.invalidateOutline();
                });
                a.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(android.animation.Animator animation) {
                        root.removeView(flyer);
                        cover.setVisibility(VISIBLE);
                    }
                });
                a.start();
                return true;
            }
        });
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    // ---------- main settings and the choices offered ----------

    /** What the main settings stream at, for the card's summary and the "Main settings" rows. */
    private static final class MainSettings {
        int width, height, fps, bitrateKbps;
        String codec;

        static MainSettings read(Context c) {
            PreferenceConfiguration p = PreferenceConfiguration.readPreferences(c);
            MainSettings m = new MainSettings();
            m.width = p.width;
            m.height = p.height;
            m.fps = p.fps;
            m.bitrateKbps = p.bitrate;
            switch (p.videoFormat) {
                case FORCE_AV1:
                    m.codec = "AV1";
                    break;
                case FORCE_HEVC:
                    m.codec = "HEVC";
                    break;
                case FORCE_H264:
                    m.codec = "H.264";
                    break;
                default:
                    m.codec = autoCodec(c);
                    break;
            }
            return m;
        }
    }

    private static String autoLabel;

    // Auto streams the best format the decoder has: AV1 when there is a hardware AV1 decoder
    private static String autoCodec(Context c) {
        if (autoLabel != null) {
            return autoLabel;
        }
        String label = "HEVC";
        try {
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (info.isEncoder()) {
                    continue;
                }
                boolean hw = Build.VERSION.SDK_INT < 29 || info.isHardwareAccelerated();
                for (String type : info.getSupportedTypes()) {
                    if (hw && "video/av01".equalsIgnoreCase(type)) {
                        label = "AV1";
                    }
                }
            }
        } catch (RuntimeException e) {
            label = c.getString(R.string.clue_gp_codec_auto);
        }
        autoLabel = label;
        return label;
    }

    /**
     * The resolutions offered for one game: 1920 and 2560 wide at the panel's shape (120 FPS, or
     * the panel's top rate if lower), and the panel's own resolution at its top rate.
     */
    private static List<int[]> resolutionChoices(Activity a) {
        List<int[]> list = new ArrayList<>();
        Display d = a.getWindowManager().getDefaultDisplay();
        DisplayMetrics m = new DisplayMetrics();
        d.getRealMetrics(m);
        int w = Math.max(m.widthPixels, m.heightPixels), h = Math.min(m.widthPixels, m.heightPixels);
        float maxHz = d.getRefreshRate();
        for (Display.Mode mode : d.getSupportedModes()) {
            maxHz = Math.max(maxHz, mode.getRefreshRate());
        }
        int top = Integer.parseInt(ClueDefaults.nativeFps(maxHz));
        int lower = Math.min(120, top);
        for (int width : new int[]{1920, 2560}) {
            if (width < w) {
                int height = Math.round(width * (float) h / w / 8f) * 8;
                list.add(new int[]{width, height, lower});
            }
        }
        list.add(new int[]{w, h, top});
        return list;
    }

    // ---------- gp-hero: the landscape art at the top, fading out downwards ----------

    private static final class HeroView extends View {
        private final Drawable art, glow;
        private final Paint layer = new Paint();
        private final Paint screen = new Paint();
        private final Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint side = new Paint();

        HeroView(Context c, Drawable hero) {
            super(c);
            Drawable.ConstantState s = hero.getConstantState();
            art = s != null ? s.newDrawable(c.getResources()).mutate() : hero;
            glow = s != null ? s.newDrawable(c.getResources()).mutate() : null;
            screen.setAlpha(Math.round(255 * 0.35f));
            screen.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            crop(art, w, h);
            if (glow != null) {
                crop(glow, w, h);
            }
            // mask: #000 0, #000 42%, transparent 100%
            mask.setShader(new android.graphics.LinearGradient(0, 0, 0, h, new int[]{0xFF000000, 0xFF000000, 0x00000000},
                    new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
            // ::after: rgba(10,11,13,.9) 0, .55 32%, 0 72%
            side.setShader(new android.graphics.LinearGradient(0, 0, w, 0,
                    new int[]{ClueUi.alpha(ClueUi.BG, 0.9f), ClueUi.alpha(ClueUi.BG, 0.55f), ClueUi.alpha(ClueUi.BG, 0f), ClueUi.alpha(ClueUi.BG, 0f)},
                    new float[]{0f, 0.32f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        }

        private static void crop(Drawable d, int w, int h) {
            int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
            if (iw <= 0 || ih <= 0) {
                d.setBounds(0, 0, w, h);
                return;
            }
            float s = Math.max(w / (float) iw, h / (float) ih);
            int dw = Math.round(iw * s), dh = Math.round(ih * s);
            d.setBounds((w - dw) / 2, (h - dh) / 2, (w - dw) / 2 + dw, (h - dh) / 2 + dh);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            int save = canvas.saveLayer(0, 0, w, h, layer);
            art.draw(canvas);
            if (glow != null) {
                // the second layer: mirrored, 35%, screen blend
                int s2 = canvas.saveLayer(0, 0, w, h, screen);
                canvas.scale(-1f, 1f, w / 2f, 0);
                glow.draw(canvas);
                canvas.restoreToCount(s2);
            }
            canvas.drawRect(0, 0, w, h, side);
            canvas.drawRect(0, 0, w, h, mask);
            canvas.restoreToCount(save);
        }
    }
}
