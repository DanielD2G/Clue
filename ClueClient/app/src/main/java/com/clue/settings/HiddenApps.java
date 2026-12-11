package com.clue.settings;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;

import com.limelight.AppView;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.utils.CacheHelper;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The hidden games of the current PC, for the Settings row that lists them: the ids the launcher
 * stored, their names from the app list it cached, and unhiding one.
 */
final class HiddenApps {
    private final Activity a;
    private final Handler main;
    private final String hostUuid;
    // app id -> name (from the cached app list)
    private final Map<Integer, String> appNames = new HashMap<>();

    HiddenApps(Activity a, Handler main, String hostUuid) {
        this.a = a;
        this.main = main;
        this.hostUuid = hostUuid;
    }

    /** The app's name, or null while the cached app list has not been read. */
    String name(int id) {
        return appNames.get(id);
    }

    /** Shows the app again on the PC's Home and Library. */
    void unhide(int id) {
        Set<String> set = new HashSet<>(hiddenPrefs().getStringSet(hostUuid, new HashSet<>()));
        set.remove(String.valueOf(id));
        hiddenPrefs().edit().putStringSet(hostUuid, set).apply();
    }

    private SharedPreferences hiddenPrefs() {
        return a.getSharedPreferences(AppView.HIDDEN_APPS_PREF_FILENAME, Context.MODE_PRIVATE);
    }

    List<Integer> hiddenIds() {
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
        sortByName(out, appNames);
        return out;
    }

    // Names of the PC's apps, from the app list the launcher cached
    void loadHiddenNames() {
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

    /** Sorts app ids by name, ignoring case. While a name is not known, the two ids compare by id. */
    static void sortByName(List<Integer> ids, Map<Integer, String> names) {
        java.util.Collections.sort(ids, (x, y) -> {
            String nx = names.get(x), ny = names.get(y);
            return nx != null && ny != null ? nx.compareToIgnoreCase(ny) : Integer.compare(x, y);
        });
    }
}
