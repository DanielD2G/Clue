package com.clue.launcher;

import android.content.SharedPreferences;

import com.limelight.nvstream.http.NvApp;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Keeps what this device saved for a game (hidden, favourite, play history, the game page's
 * overrides) when the host gives the game a new app id. Rubylight derives the id of an app with a
 * UUID from that UUID and its cover (a CRC32, {@code catalog.rs}), so a new cover gives the game a
 * new id; its UUID stays. Apps without a UUID take theirs from the name, and nothing can follow them.
 *
 * <p>Every app list with UUIDs is remembered per PC as UUID to id. When a later list has a known
 * UUID with another id, the saved state moves from the old id to the new one. The stored formats
 * stay keyed by app id, so hosts without UUIDs (ClueHost's classic list, Sunshine) are untouched,
 * and nothing saved before this change is lost: the first list only records the ids.
 */
public final class AppIdMoves {
    private static final String KEY_PREFIX = "appids:";

    private AppIdMoves() {
    }

    /** The app's UUID as the host sent it, lower case, or null when it sent none. */
    static String uuidOf(NvApp app) {
        String uuid = app.getUuid();
        return uuid == null || uuid.trim().isEmpty() ? null : uuid.trim().toLowerCase(Locale.ROOT);
    }

    /** UUID to app id for the apps in the list that have a UUID. */
    public static Map<String, Integer> idsByUuid(List<NvApp> apps) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (NvApp app : apps) {
            String uuid = uuidOf(app);
            if (uuid != null) {
                out.put(uuid, app.getAppId());
            }
        }
        return out;
    }

    /**
     * The id changes between the remembered list and this one, old id to new id. An old id that an
     * app in this list still has is never moved: its state belongs to that app now.
     */
    public static Map<Integer, Integer> moves(Map<String, Integer> known, List<NvApp> apps) {
        Set<Integer> current = new HashSet<>();
        for (NvApp app : apps) {
            current.add(app.getAppId());
        }
        Map<Integer, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : idsByUuid(apps).entrySet()) {
            Integer old = known.get(e.getKey());
            if (old != null && old.intValue() != e.getValue() && !current.contains(old)) {
                out.put(old, e.getValue());
            }
        }
        return out;
    }

    /** The PC's remembered UUID to id map, from the launcher's preferences. */
    public static Map<String, Integer> known(SharedPreferences prefs, String pcUuid) {
        Map<String, Integer> out = new HashMap<>();
        for (String entry : prefs.getString(KEY_PREFIX + pcUuid, "").split(",")) {
            int eq = entry.lastIndexOf('=');
            if (eq > 0) {
                try {
                    out.put(entry.substring(0, eq), Integer.parseInt(entry.substring(eq + 1)));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    /**
     * Remembers this list's ids: the known ids updated with this list's. A UUID missing from this
     * list stays known, so a game that comes back after a while still finds its state.
     */
    public static void remember(SharedPreferences prefs, String pcUuid, Map<String, Integer> known,
                                List<NvApp> apps) {
        Map<String, Integer> all = new LinkedHashMap<>(known);
        all.putAll(idsByUuid(apps));
        if (all.equals(known)) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : all.entrySet()) {
            sb.append(sb.length() > 0 ? "," : "").append(e.getKey()).append('=').append(e.getValue());
        }
        prefs.edit().putString(KEY_PREFIX + pcUuid, sb.toString()).apply();
    }
}
