package com.clue.launcher;

import com.clue.net.LaunchModes;
import com.clue.net.NativeLibrary;
import com.clue.net.RemoteSessionTiles;
import com.limelight.R;
import com.limelight.nvstream.http.NvApp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Builds the lists the launcher's Home and Library show from the host's app list: which entries are
 * launch modes and which are remote-session entries (dropped), the mode cards in the user's order, one library item per app with what the host's
 * native library adds, and the Continue shelf. AppView calls these and hands the lists to LauncherHome.
 */
public final class LauncherItems {
    private LauncherItems() {
    }

    /** The host's app list split into the launch modes (null when the host has none) and the apps. */
    public static final class Modes {
        public NvApp desktop, secondScreen, mirror, xbox, bigPicture;
        public final List<NvApp> apps = new ArrayList<>();
    }

    /** Resolves a string resource; AppView passes its getString. */
    public interface Strings {
        String get(int res);
    }

    // The launch modes go to the buttons at the top; only apps go to the tiles. The host's
    // remote-session entries (Remote Monitor, another device's game, Resume, Terminate) are
    // commands, not apps, and go nowhere.
    public static Modes split(List<NvApp> fullAppList) {
        Modes out = new Modes();
        for (NvApp app : fullAppList) {
            if (RemoteSessionTiles.isTile(app)) {
                continue;
            }
            int mode = LaunchModes.modeOf(app);
            if (mode == LaunchModes.DESKTOP_ID) {
                out.desktop = app;
            }
            else if (mode == LaunchModes.SECOND_SCREEN_ID) {
                out.secondScreen = app;
            }
            else if (mode == LaunchModes.MIRROR_ID) {
                out.mirror = app;
            }
            else if (mode == LaunchModes.BIG_PICTURE_ID) {
                out.bigPicture = app;
            }
            else if (mode == LaunchModes.XBOX_ID) {
                out.xbox = app;
            }
            else {
                out.apps.add(app);
            }
        }
        return out;
    }

    /**
     * The mode cards: Desktop, Xbox mode, Steam Big Picture, Second screen, Mirror, each only when the
     * host has it, in Clue's own order.
     */
    public static List<LauncherHome.Item> modes(NvApp desktopMode, NvApp xboxMode, NvApp bigPictureMode, NvApp secondScreenMode,
                                                NvApp mirrorMode, int lastRunningAppId, Strings strings) {
        return modes(desktopMode, xboxMode, bigPictureMode, secondScreenMode, mirrorMode, lastRunningAppId,
                ModeOrder.parse(null), strings);
    }

    /** {@link #modes}, in the user's {@code order} ({@link ModeOrder}): the first is Home's main mode. */
    public static List<LauncherHome.Item> modes(NvApp desktopMode, NvApp xboxMode, NvApp bigPictureMode, NvApp secondScreenMode,
                                                NvApp mirrorMode, int lastRunningAppId, List<Integer> order, Strings strings) {
        List<LauncherHome.Item> modes = new ArrayList<>();
        if (desktopMode != null) {
            modes.add(modeItem(desktopMode, LaunchModes.DESKTOP_ID, R.string.clue_mode_desktop, R.string.clue_mode_desktop_line,
                    LauncherHome.STYLE_DESKTOP, R.drawable.clue_ic_monitor, lastRunningAppId, strings));
        }
        if (xboxMode != null) {
            modes.add(modeItem(xboxMode, LaunchModes.XBOX_ID, R.string.clue_mode_xbox, R.string.clue_mode_xbox_line,
                    LauncherHome.STYLE_XBOX, R.drawable.clue_ic_xbox, lastRunningAppId, strings));
        }
        if (bigPictureMode != null) {
            modes.add(modeItem(bigPictureMode, LaunchModes.BIG_PICTURE_ID, R.string.clue_mode_big_picture, R.string.clue_mode_big_picture_line,
                    LauncherHome.STYLE_SECONDARY, R.drawable.clue_ic_steam, lastRunningAppId, strings));
        }
        if (secondScreenMode != null) {
            modes.add(modeItem(secondScreenMode, LaunchModes.SECOND_SCREEN_ID, R.string.clue_mode_second_screen, R.string.clue_mode_second_screen_line,
                    LauncherHome.STYLE_SECONDARY, R.drawable.clue_ic_second, lastRunningAppId, strings));
        }
        if (mirrorMode != null) {
            modes.add(modeItem(mirrorMode, LaunchModes.MIRROR_ID, R.string.clue_mode_mirror, R.string.clue_mode_mirror_line,
                    LauncherHome.STYLE_SECONDARY, R.drawable.clue_ic_mirror, lastRunningAppId, strings));
        }
        List<Integer> ids = new ArrayList<>();
        for (LauncherHome.Item it : modes) {
            ids.add(it.mode);
        }
        List<LauncherHome.Item> sorted = new ArrayList<>();
        for (int id : ModeOrder.sort(ids, order)) {
            sorted.add(modes.get(ids.indexOf(id)));
        }
        return sorted;
    }

    private static LauncherHome.Item modeItem(NvApp mode, int modeId, int name, int line, int style, int icon,
                                              int lastRunningAppId, Strings strings) {
        LauncherHome.Item it = new LauncherHome.Item(LauncherHome.KIND_MODE,
                mode.getAppId(), mode, strings.get(name));
        it.mode = modeId;
        it.line = strings.get(line);
        it.style = style;
        it.icon = icon;
        it.running = lastRunningAppId == mode.getAppId();
        return it;
    }

    /**
     * One library item for a host app. {@code onHost} is the app in the host's native library, or
     * null; {@code played} is this client's play history from LauncherStore.
     */
    public static LauncherHome.Item libraryItem(NvApp app, Object payload, boolean running, boolean hidden,
                                                NativeLibrary.Game onHost, Map<String, Long> played) {
        LauncherHome.Item it = new LauncherHome.Item(LauncherHome.KIND_APP,
                app.getAppId(), payload, com.clue.ui.AppNames.display(app.getAppName()));
        it.running = running;
        it.hidden = hidden;
        if (onHost != null) {
            // The host names it "Microsoft Store and Xbox", too long for a cover's badge
            it.store = "microsoft".equals(onHost.storeSource) ? "Xbox" : onHost.storeName;
            it.installed = onHost.installed;
            it.art = onHost.coverVersion;
        }
        // The later of this client's history and the host's stores
        Long when = played.get(it.key());
        it.lastPlayed = Math.max(when != null ? when : 0, onHost != null ? onHost.lastPlayedMs : 0);
        return it;
    }

    /**
     * Everything Home's shelves and hero show from these lists. The host's list comes in again on
     * polls with nothing new, as fresh items; LauncherHome rebuilds Home only when this changes.
     */
    public static String homeSignature(List<LauncherHome.Item> modes, List<LauncherHome.Item> recent,
                                       java.util.Set<String> favourites) {
        StringBuilder b = new StringBuilder(64 + (modes.size() + recent.size()) * 48);
        b.append("modes");
        for (LauncherHome.Item it : modes) {
            append(b, it);
        }
        b.append("|continue");
        for (LauncherHome.Item it : recent) {
            append(b, it);
        }
        // Sorted, so the set's own order never counts as a change
        b.append("|favourites").append(new java.util.TreeSet<>(favourites));
        return b.toString();
    }

    private static void append(StringBuilder b, LauncherHome.Item it) {
        b.append('|').append(it.key()).append(':').append(it.name).append(':').append(it.line)
                .append(':').append(it.style).append(':').append(it.icon).append(':').append(it.store)
                .append(':').append(it.installed).append(':').append(it.art).append(':').append(it.running)
                .append(it.hidden).append(':').append(it.lastPlayed);
    }

    // Continue: the games played last, here or on the host, newest first (no modes, no hidden games)
    public static List<LauncherHome.Item> continueShelf(List<LauncherHome.Item> library) {
        List<LauncherHome.Item> recent = new ArrayList<>();
        for (LauncherHome.Item it : library) {
            if (it.lastPlayed > 0 && !it.hidden) {
                recent.add(it);
            }
        }
        java.util.Collections.sort(recent, (a, b) -> Long.compare(b.lastPlayed, a.lastPlayed));
        if (recent.size() > LauncherStore.RECENT_MAX) {
            recent = new ArrayList<>(recent.subList(0, LauncherStore.RECENT_MAX));
        }
        return recent;
    }
}
