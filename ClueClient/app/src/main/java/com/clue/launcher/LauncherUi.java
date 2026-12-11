package com.clue.launcher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.clue.ui.StepOut;
import com.limelight.R;
import com.limelight.preferences.StreamSettings;

// CLUE: shared chrome of the console-style launcher (activity_launcher.xml), laid out like
// DroidDeck's home: an icon rail with the tabs and a section label over a row of tiles. There is
// no hero for the selected tile any more: the tile shows its own name, and its actions (A, Y, X)
// are in the tappable controller legend, on the tile (tap, long press) and, for search, in the top
// bar. Also the blurred cover background and immersive mode. PcView is the Library with no host
// open yet and AppView the Library of one host; Settings opens StreamSettings.
public class LauncherUi {
    public static final int TAB_LIBRARY = 0;
    public static final int TAB_COMPUTERS = 1;
    public static final int TAB_SETTINGS = 2;

    public interface Host {
        // Called for TAB_LIBRARY (also when it is the active page); TAB_SETTINGS opens Settings here.
        // TAB_COMPUTERS is kept for intents only: there is no Computers page any more.
        void onTabRequested(int tab);
    }

    private static final int BACKGROUND_ART_WIDTH = 128;
    private static final long BACKGROUND_FADE_MS = 280;

    private final Activity activity;
    private final int activeTab;
    private final Host host;

    private final CoverCarousel carousel;
    private final TextView section;
    private final View hintY;
    private final View empty;
    private final View emptyProgress;
    private final TextView emptyText;
    private final TextView filter;
    private final ImageView[] backgrounds = new ImageView[2];
    private int frontBackground;
    private Bitmap backgroundSource;

    public LauncherUi(Activity activity, int activeTab, Host host) {
        this.activity = activity;
        this.activeTab = activeTab;
        this.host = host;

        carousel = activity.findViewById(R.id.launcher_carousel);
        section = activity.findViewById(R.id.clue_home_section);
        hintY = activity.findViewById(R.id.hint_y);
        empty = activity.findViewById(R.id.launcher_empty);
        emptyProgress = activity.findViewById(R.id.launcher_empty_progress);
        emptyText = activity.findViewById(R.id.launcher_empty_text);
        filter = activity.findViewById(R.id.launcher_filter);
        backgrounds[0] = activity.findViewById(R.id.launcher_bg_a);
        backgrounds[1] = activity.findViewById(R.id.launcher_bg_b);

        ClueRail.setup(activity, activeTab, this::requestTab);
        ClueRail.setNextFocusRight(activity, R.id.launcher_carousel);
        // D-pad left from the first tile enters the rail on the current page
        carousel.setNextFocusLeftId(ClueRail.tabId(activeTab));
        section.setText(activeTab == TAB_LIBRARY ? R.string.clue_home_section_library : R.string.clue_home_section_computers);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // The source is a tiny bitmap, so the GPU blur on top is cheap and only redone on change
            RenderEffect blur = RenderEffect.createBlurEffect(72, 72, Shader.TileMode.CLAMP);
            backgrounds[0].setRenderEffect(blur);
            backgrounds[1].setRenderEffect(blur);
        }
    }

    public CoverCarousel getCarousel() {
        return carousel;
    }

    // Fills a tile's name (null keeps what the adapter set), subtitle and status badge.
    // A muted badge is the grey one (offline, checking, hidden).
    public static void bindTile(View tile, CharSequence name, CharSequence subtitle, CharSequence badge, boolean badgeMuted) {
        if (name != null) {
            TextView nameView = tile.findViewById(R.id.clue_home_tile_name);
            if (nameView != null) {
                nameView.setText(name);
            }
        }
        TextView sub = tile.findViewById(R.id.clue_home_tile_sub);
        if (sub != null) {
            sub.setText(subtitle);
            sub.setVisibility(subtitle == null || subtitle.length() == 0 ? View.GONE : View.VISIBLE);
        }
        TextView badgeView = tile.findViewById(R.id.clue_home_tile_badge);
        if (badgeView != null) {
            if (badge == null) {
                badgeView.setVisibility(View.GONE);
            }
            else {
                badgeView.setText(badge);
                badgeView.setActivated(!badgeMuted);
                badgeView.setVisibility(View.VISIBLE);
            }
        }
    }

    public void setAction(int viewId, boolean visible, View.OnClickListener listener) {
        View v = activity.findViewById(viewId);
        v.setVisibility(visible ? View.VISIBLE : View.GONE);
        v.setOnClickListener(listener);
    }

    public void setHint(int hintId, int labelId, String label, View.OnClickListener listener) {
        View hint = activity.findViewById(hintId);
        if (label == null) {
            hint.setVisibility(View.GONE);
            return;
        }
        hint.setVisibility(View.VISIBLE);
        ((TextView) activity.findViewById(labelId)).setText(label);
        hint.setOnClickListener(listener);
    }

    // The footer text becomes the section label ("APPS ON <PC>"); the icon is no longer shown
    public void setFooter(CharSequence text, int iconRes) {
        if (text == null || text.length() == 0) {
            section.setText(activeTab == TAB_LIBRARY ? R.string.clue_home_section_library : R.string.clue_home_section_computers);
        }
        else {
            section.setText(activity.getString(R.string.clue_home_section_apps_on, text));
        }
    }

    public void setFilterLabel(String text) {
        if (text == null || text.isEmpty()) {
            filter.setVisibility(View.GONE);
        }
        else {
            filter.setText(activity.getString(R.string.launcher_filter, text));
            filter.setVisibility(View.VISIBLE);
        }
    }

    public void setEmpty(String text, boolean loading) {
        if (text == null) {
            empty.setVisibility(View.GONE);
            return;
        }
        empty.setVisibility(View.VISIBLE);
        emptyProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
        emptyText.setText(text);
    }

    // CLUE: set while the screen has not drawn its first frame: the background art then appears
    // as they will settle, so the first frame is complete rather than the start of a fade
    public boolean instant;

    // Shows the given cover, blurred and dimmed, behind the whole launcher (null keeps the current one)
    public void setBackgroundArt(Drawable cover) {
        if (!(cover instanceof BitmapDrawable)) {
            return;
        }
        Bitmap source = ((BitmapDrawable) cover).getBitmap();
        if (source == null || source == backgroundSource || source.getWidth() < 64 || source.getHeight() < 64) {
            return;
        }
        backgroundSource = source;

        int height = Math.max(1, Math.round(BACKGROUND_ART_WIDTH * (float) source.getHeight() / source.getWidth()));
        Bitmap small = Bitmap.createScaledBitmap(source, BACKGROUND_ART_WIDTH, height, true);

        ImageView front = backgrounds[frontBackground];
        ImageView back = backgrounds[1 - frontBackground];
        back.animate().cancel();
        front.animate().cancel();
        back.setImageBitmap(small);
        back.setAlpha(0f);
        raiseBackground(back);
        if (instant) {
            back.setAlpha(1f);
            front.setAlpha(0f);
        }
        else {
            back.animate().alpha(1f).setDuration(BACKGROUND_FADE_MS).start();
            front.animate().alpha(0f).setDuration(BACKGROUND_FADE_MS).start();
        }
        frontBackground = 1 - frontBackground;
    }

    private void raiseBackground(ImageView layer) {
        // Put the incoming layer right above the outgoing one, still under the scrim and content
        FrameLayout root = activity.findViewById(R.id.launcher_root);
        root.removeView(layer);
        root.addView(layer, 1);
    }

    public boolean handleKeyEvent(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN
                || com.clue.ui.StepOut.isOpen(activity.findViewById(R.id.launcher_root))) {
            return false; // an open step-out (host picker) keeps the keys
        }
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_BUTTON_L1:
                // Library and Settings are the only pages: L1 goes back to the Library
                if (event.getRepeatCount() == 0) {
                    requestTab(TAB_LIBRARY);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_R1:
                if (event.getRepeatCount() == 0) {
                    // Same move as the rail's Settings item: the pill glides, only the page changes
                    ClueRail.leave(activity, activeTab, TAB_SETTINGS, () -> requestTab(TAB_SETTINGS));
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                // The tile row handles Y itself; from the rail, the modes or the top bar, Y still opens Options
                if (!carousel.hasFocus()) {
                    if (event.getRepeatCount() == 0 && hintY.getVisibility() == View.VISIBLE) {
                        hintY.performClick();
                    }
                    return true;
                }
                return false;
        }
        return false;
    }

    private void requestTab(int tab) {
        if (tab == TAB_SETTINGS) {
            activity.startActivity(new Intent(activity, StreamSettings.class));
        }
        else {
            host.onTabRequested(tab);
        }
    }

    public void applyImmersive() {
        ClueScreen.applyImmersive(activity);
    }
}
