package com.clue.launcher;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the launcher keeps on this device for one PC: the favourites, the local play history, the
 * last searches and the hidden apps. AppView passes in the two preference files it always used
 * ({@code ClueLauncher} and upstream's {@code HiddenApps}); the keys and the value formats are the
 * ones AppView wrote, so stored state carries over unchanged.
 */
public final class LauncherStore {
    /** How many games the Continue shelf shows. The history keeps twice as many. */
    public static final int RECENT_MAX = 10;

    private final SharedPreferences launcherPrefs;
    private final SharedPreferences hiddenAppsPrefs;
    private final String uuidString;

    public LauncherStore(SharedPreferences launcherPrefs, SharedPreferences hiddenAppsPrefs, String uuidString) {
        this.launcherPrefs = launcherPrefs;
        this.hiddenAppsPrefs = hiddenAppsPrefs;
        this.uuidString = uuidString;
    }

    /** The keys of the PC's favourite items. */
    public Set<String> favourites() {
        return launcherPrefs.getStringSet("fav:" + uuidString, new HashSet<String>());
    }

    public void setFavourite(String key, boolean favourite) {
        Set<String> favs = new HashSet<>(favourites());
        if (favourite) {
            favs.add(key);
        }
        else {
            favs.remove(key);
        }
        launcherPrefs.edit().putStringSet("fav:" + uuidString, favs).apply();
    }

    // Local play history: "key=when" entries, newest first
    public java.util.Map<String, Long> history() {
        java.util.Map<String, Long> out = new java.util.LinkedHashMap<>();
        String raw = launcherPrefs.getString("recent:" + uuidString, "");
        for (String entry : raw.split(",")) {
            int eq = entry.indexOf('=');
            if (eq > 0) {
                try {
                    out.put(entry.substring(0, eq), Long.parseLong(entry.substring(eq + 1)));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    public void recordPlayed(String key) {
        java.util.Map<String, Long> h = history();
        h.remove(key);
        StringBuilder sb = new StringBuilder(key).append('=').append(System.currentTimeMillis());
        int n = 1;
        for (java.util.Map.Entry<String, Long> e : h.entrySet()) {
            if (n++ >= RECENT_MAX * 2) {
                break;
            }
            sb.append(',').append(e.getKey()).append('=').append(e.getValue());
        }
        launcherPrefs.edit().putString("recent:" + uuidString, sb.toString()).apply();
    }

    public List<String> recentSearches() {
        List<String> out = new ArrayList<>();
        for (String q : launcherPrefs.getString("searches", "").split("\n")) {
            if (!q.isEmpty()) {
                out.add(q);
            }
        }
        return out;
    }

    public void rememberSearch(String q) {
        q = q.trim();
        if (q.isEmpty()) {
            return;
        }
        List<String> list = recentSearches();
        list.remove(q);
        list.add(0, q);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size() && i < 3; i++) {
            sb.append(i > 0 ? "\n" : "").append(list.get(i));
        }
        launcherPrefs.edit().putString("searches", sb.toString()).apply();
    }

    /** The PC's hidden app ids, from upstream's HiddenApps file (one string set per PC uuid). */
    public Set<Integer> hiddenAppIds() {
        Set<Integer> hiddenAppIds = new HashSet<>();
        for (String hiddenAppIdStr : hiddenAppsPrefs.getStringSet(uuidString, new HashSet<String>())) {
            hiddenAppIds.add(Integer.parseInt(hiddenAppIdStr));
        }
        return hiddenAppIds;
    }

    public void saveHiddenAppIds(Set<Integer> hiddenAppIds) {
        HashSet<String> hiddenAppIdStringSet = new HashSet<>();

        for (Integer hiddenAppId : hiddenAppIds) {
            hiddenAppIdStringSet.add(hiddenAppId.toString());
        }

        hiddenAppsPrefs
                .edit()
                .putStringSet(uuidString, hiddenAppIdStringSet)
                .apply();
    }
}
