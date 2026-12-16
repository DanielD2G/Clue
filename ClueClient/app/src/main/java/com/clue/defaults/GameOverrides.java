package com.clue.defaults;

import android.content.Context;
import android.content.SharedPreferences;

import com.limelight.preferences.PreferenceConfiguration;

/**
 * CLUE: per-game stream settings and "quit the game when I leave the stream", set on the game page
 * ({@code com.clue.launcher.GamePage}) and kept on this device, one entry per PC and app. Each value is
 * an override: 0 (or absent) means "use the main settings". {@link #apply} layers them over the
 * main settings when a stream starts; nothing here runs during the stream.
 */
public final class GameOverrides {
    private static final String FILE = "ClueGameOverrides";

    /** One game's overrides. Width, height, fps and bitrate are 0 when the main settings apply. */
    public static final class Values {
        public int width, height, fps;
        public int bitrateKbps;
        public boolean quitOnLeave;
        /** The PC's display arrangement and Windows scale (com.clue.net.HostDisplayChoice); null and 0: the PC decides. */
        public String hostDisplay;
        public int displayScale;

        public boolean hasDisplay() {
            return hostDisplay != null || displayScale > 0;
        }

        public boolean hasResolution() {
            return width > 0 && height > 0 && fps > 0;
        }

        public boolean hasBitrate() {
            return bitrateKbps > 0;
        }

        public boolean isCustom() {
            return hasResolution() || hasBitrate() || hasDisplay();
        }
    }

    private GameOverrides() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static String key(String pcUuid, int appId) {
        return pcUuid + "/" + appId;
    }

    public static Values get(Context c, String pcUuid, int appId) {
        Values v = new Values();
        if (pcUuid == null) {
            return v;
        }
        SharedPreferences p = prefs(c);
        String k = key(pcUuid, appId);
        v.width = p.getInt(k + ".w", 0);
        v.height = p.getInt(k + ".h", 0);
        v.fps = p.getInt(k + ".fps", 0);
        v.bitrateKbps = p.getInt(k + ".kbps", 0);
        v.quitOnLeave = p.getBoolean(k + ".quit", false);
        v.hostDisplay = com.clue.net.HostDisplayChoice.arrangement(p.getString(k + ".display", null));
        v.displayScale = com.clue.net.HostDisplayChoice.scale(p.getInt(k + ".scale", 0));
        return v;
    }

    /** Sets this game's resolution and frame rate; zeros go back to the main settings. */
    public static void setResolution(Context c, String pcUuid, int appId, int width, int height, int fps) {
        if (pcUuid == null) {
            return;
        }
        String k = key(pcUuid, appId);
        SharedPreferences.Editor e = prefs(c).edit();
        if (width > 0 && height > 0 && fps > 0) {
            e.putInt(k + ".w", width).putInt(k + ".h", height).putInt(k + ".fps", fps);
        } else {
            e.remove(k + ".w").remove(k + ".h").remove(k + ".fps");
        }
        e.apply();
    }

    /** Sets this game's bitrate; 0 goes back to the main settings. */
    public static void setBitrate(Context c, String pcUuid, int appId, int kbps) {
        if (pcUuid == null) {
            return;
        }
        String k = key(pcUuid, appId);
        if (kbps > 0) {
            prefs(c).edit().putInt(k + ".kbps", kbps).apply();
        } else {
            prefs(c).edit().remove(k + ".kbps").apply();
        }
    }

    public static void setQuitOnLeave(Context c, String pcUuid, int appId, boolean quit) {
        if (pcUuid == null) {
            return;
        }
        String k = key(pcUuid, appId);
        if (quit) {
            prefs(c).edit().putBoolean(k + ".quit", true).apply();
        } else {
            prefs(c).edit().remove(k + ".quit").apply();
        }
    }

    /** Drops the stream overrides (resolution, fps, bitrate, display); quit-on-leave stays. */
    public static void reset(Context c, String pcUuid, int appId) {
        setResolution(c, pcUuid, appId, 0, 0, 0);
        setBitrate(c, pcUuid, appId, 0);
        setDisplay(c, pcUuid, appId, null, 0);
    }

    /** Sets this game's display arrangement and scale on the PC; null and 0 leave them to the PC. */
    public static void setDisplay(Context c, String pcUuid, int appId, String arrangement, int scale) {
        if (pcUuid == null) {
            return;
        }
        String k = key(pcUuid, appId);
        String a = com.clue.net.HostDisplayChoice.arrangement(arrangement);
        int s = com.clue.net.HostDisplayChoice.scale(scale);
        SharedPreferences.Editor e = prefs(c).edit();
        if (a != null) {
            e.putString(k + ".display", a);
        } else {
            e.remove(k + ".display");
        }
        if (s > 0) {
            e.putInt(k + ".scale", s);
        } else {
            e.remove(k + ".scale");
        }
        e.apply();
    }

    /**
     * Moves the overrides of each old app id to its new id, when the host renumbered a game
     * ({@code com.clue.launcher.AppIdMoves}). A new id that already has overrides keeps its own.
     */
    public static void moveApps(Context c, String pcUuid, java.util.Map<Integer, Integer> moves) {
        if (pcUuid != null && !moves.isEmpty()) {
            moveApps(prefs(c), pcUuid, moves);
        }
    }

    static void moveApps(SharedPreferences p, String pcUuid, java.util.Map<Integer, Integer> moves) {
        java.util.Map<String, ?> all = new java.util.HashMap<>(p.getAll());
        SharedPreferences.Editor e = p.edit();
        boolean changed = false;
        for (java.util.Map.Entry<Integer, Integer> m : moves.entrySet()) {
            String from = key(pcUuid, m.getKey()) + ".", to = key(pcUuid, m.getValue()) + ".";
            boolean targetHasAny = false;
            for (String k : all.keySet()) {
                if (k.startsWith(to)) {
                    targetHasAny = true;
                    break;
                }
            }
            for (java.util.Map.Entry<String, ?> v : all.entrySet()) {
                if (!v.getKey().startsWith(from)) {
                    continue;
                }
                String target = to + v.getKey().substring(from.length());
                if (!targetHasAny) {
                    if (v.getValue() instanceof Integer) {
                        e.putInt(target, (Integer) v.getValue());
                    } else if (v.getValue() instanceof Boolean) {
                        e.putBoolean(target, (Boolean) v.getValue());
                    } else if (v.getValue() instanceof String) {
                        // the PC display choice (".display") is stored as a string
                        e.putString(target, (String) v.getValue());
                    }
                }
                e.remove(v.getKey());
                changed = true;
            }
        }
        if (changed) {
            e.apply();
        }
    }

    /** Forgets everything stored for a PC (when the PC is removed). */
    public static void forgetPc(Context c, String pcUuid) {
        if (pcUuid == null) {
            return;
        }
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit();
        String prefix = pcUuid + "/";
        for (String k : p.getAll().keySet()) {
            if (k.startsWith(prefix)) {
                e.remove(k);
            }
        }
        e.apply();
    }

    /**
     * Layers this game's overrides over the main settings that a stream is about to use. Called
     * once at stream start, right after {@link PreferenceConfiguration#readPreferences}.
     */
    public static void apply(Context c, PreferenceConfiguration config, String pcUuid, int appId) {
        if (pcUuid == null || config == null) {
            return;
        }
        Values v = get(c, pcUuid, appId);
        if (v.hasResolution()) {
            config.width = v.width;
            config.height = v.height;
            config.fps = v.fps;
        }
        if (v.hasBitrate()) {
            config.bitrate = v.bitrateKbps;
        }
    }
}
