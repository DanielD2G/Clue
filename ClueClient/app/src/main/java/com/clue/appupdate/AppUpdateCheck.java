package com.clue.appupdate;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * CLUE: whether a newer Clue is out. Once per process, when the launcher opens, it asks GitHub for
 * the latest release (drafts and pre-releases are never "latest") off the main thread, and keeps
 * its tag, so the next launch shows the answer before the network does. The top bar's update
 * button ({@code com.clue.launcher.TopBar}) shows while that tag is newer than this build.
 *
 * The request carries no device or user data, only a generic User-Agent, which GitHub requires.
 * Interface's "Check for updates" turns it off. Launcher only: nothing here runs in a stream.
 */
public final class AppUpdateCheck {
    /** Settings' switch. */
    public static final String PREF_ENABLED = "checkbox_clue_update_check";
    /** Where the update button sends the user: the latest release, with its APKs. */
    public static final String RELEASE_PAGE = "https://github.com/DanielD2G/Clue/releases/latest";

    static final String LATEST_API = "https://api.github.com/repos/DanielD2G/Clue/releases/latest";
    private static final String KEY_TAG = "clue_update_latest_tag";

    private static boolean started; // main thread
    private static final ArrayList<WeakReference<Runnable>> listeners = new ArrayList<>(); // main thread
    // The switch or the stored tag changed (Android calls it on the main thread): the buttons follow,
    // and turning checks on asks at once. Static, so the preferences keep it.
    private static Context appContext;
    private static final SharedPreferences.OnSharedPreferenceChangeListener prefsChanged = (p, key) -> {
        if (PREF_ENABLED.equals(key) || KEY_TAG.equals(key)) {
            if (PREF_ENABLED.equals(key) && appContext != null) {
                checkOnce(appContext);
            }
            changed();
        }
    };

    private AppUpdateCheck() {
    }

    /** The newer version the last check found ("0.1.2"), or null: none, unknown, or checks off. */
    public static String available(Context c) {
        String tag = availableTag(c);
        return tag != null ? ReleaseVersion.name(tag) : null;
    }

    /** The same release's tag ("v0.1.2"), or null. */
    public static String availableTag(Context c) {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(c);
        if (!p.getBoolean(PREF_ENABLED, true)) {
            return null;
        }
        String tag = p.getString(KEY_TAG, null);
        return ReleaseVersion.code(tag) > com.limelight.BuildConfig.VERSION_CODE ? tag : null;
    }

    private static OkHttpClient http;

    // One client for the check and the download (any thread)
    static synchronized OkHttpClient http() {
        if (http == null) {
            http = new OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .build();
        }
        return http;
    }

    /**
     * {@code r} runs on the main thread when what {@link #available} says may have changed. Held weakly:
     * the caller keeps it (a field) for as long as it wants the calls.
     */
    public static void listen(Context c, Runnable r) {
        if (appContext == null) {
            appContext = c.getApplicationContext();
            PreferenceManager.getDefaultSharedPreferences(appContext).registerOnSharedPreferenceChangeListener(prefsChanged);
        }
        for (int i = listeners.size() - 1; i >= 0; i--) {
            if (listeners.get(i).get() == null) {
                listeners.remove(i);
            }
        }
        listeners.add(new WeakReference<>(r));
    }

    /** Asks GitHub, once per process and only while checks are on. Call on the main thread. */
    public static void checkOnce(Context context) {
        final Context app = context.getApplicationContext();
        if (started || !PreferenceManager.getDefaultSharedPreferences(app).getBoolean(PREF_ENABLED, true)) {
            return;
        }
        started = true;
        Thread t = new Thread(() -> {
            String tag = fetchLatestTag();
            if (tag == null) {
                return; // offline, rate-limited or no release: keep what the last check found
            }
            SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(app);
            if (tag.equals(p.getString(KEY_TAG, null))) {
                return;
            }
            p.edit().putString(KEY_TAG, tag).apply(); // prefsChanged tells the buttons
        }, "Clue update check");
        t.setDaemon(true);
        t.start();
    }

    private static void changed() {
        for (WeakReference<Runnable> ref : new ArrayList<>(listeners)) {
            Runnable r = ref.get();
            if (r != null) {
                r.run();
            }
        }
    }

    // The latest release's tag, or null when GitHub can't say
    private static String fetchLatestTag() {
        Request request = new Request.Builder()
                .url(LATEST_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Clue")
                .build();
        try (Response response = http().newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                return null;
            }
            JSONObject release = new JSONObject(body.string());
            String tag = release.optString("tag_name", null);
            return ReleaseVersion.code(tag) > 0 ? tag : null;
        } catch (Exception e) {
            return null;
        }
    }
}
