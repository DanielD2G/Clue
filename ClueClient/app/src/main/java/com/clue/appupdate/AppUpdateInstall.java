package com.clue.appupdate;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import com.clue.ui.ClueDialog;
import com.clue.ui.ClueToast;
import com.limelight.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.security.MessageDigest;
import java.util.Locale;

import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * CLUE: the update button's Download: fetches the newer release's APK for this build's variant
 * (standard or game, by the app's category) into the cache, checks it against the release's
 * SHA256SUMS.txt and that it is this app, and hands it to Android's installer through a
 * {@link PackageInstaller} session. Android then asks the user to confirm ({@link InstallResult}
 * opens that screen) and refuses an APK signed with another key.
 *
 * The first time, Android needs "Install unknown apps" for Clue: a dialog sends the user to that
 * setting. A debug build (another package) can't take a release: it offers the release page instead.
 * The download runs on its own thread under a busy dialog that shows the progress and cancels.
 */
public final class AppUpdateInstall {
    private static final String RELEASE_BY_TAG = "https://api.github.com/repos/DanielD2G/Clue/releases/tags/";
    private static final String SUMS = "SHA256SUMS.txt";

    // The screen that started the last install, for the installer's result (InstallResult)
    static WeakReference<Activity> starter = new WeakReference<>(null);

    private final Activity a;
    private final String tag, version, apkName;
    private AlertDialog busy;
    private volatile boolean cancelled;
    private volatile Call call;

    private AppUpdateInstall(Activity a, String tag) {
        this.a = a;
        this.tag = tag;
        this.version = ReleaseVersion.name(tag);
        boolean game = a.getApplicationInfo().category == ApplicationInfo.CATEGORY_GAME;
        this.apkName = "clue-" + version + (game ? "-game" : "-standard") + ".apk";
    }

    /** Downloads and installs the newer release the last check found. UI thread. */
    public static void start(Activity a) {
        String tag = AppUpdateCheck.availableTag(a);
        if (tag == null) {
            return;
        }
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            ClueDialog.confirm(a, a.getString(R.string.clue_app_update_allow_title), a.getString(R.string.clue_app_update_allow_text),
                    a.getString(R.string.clue_app_update_allow_action), false, () -> {
                        try {
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (android.content.ActivityNotFoundException e) {
                            openReleasePage(a);
                        }
                    }, null);
            return;
        }
        new AppUpdateInstall(a, tag).run();
    }

    /** The release page in the browser: where to get the APK by hand. */
    public static void openReleasePage(Activity a) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdateCheck.RELEASE_PAGE)));
        } catch (android.content.ActivityNotFoundException e) {
            ClueToast.show(a, a.getString(R.string.clue_app_update_no_browser));
        }
    }

    private void run() {
        busy = ClueDialog.busy(a, a.getString(R.string.clue_app_update_downloading, version), apkName, () -> {
            cancelled = true;
            Call c = call;
            if (c != null) {
                c.cancel();
            }
        });
        Thread t = new Thread(this::work, "Clue update download");
        t.setDaemon(true);
        t.start();
    }

    // The download thread
    private void work() {
        File dir = new File(a.getCacheDir(), "appupdate");
        File apk = new File(dir, apkName);
        try {
            deleteAll(dir);
            if (!dir.mkdirs() && !dir.isDirectory()) {
                throw new IOException("no cache folder");
            }
            JSONObject release = new JSONObject(text(RELEASE_BY_TAG + Uri.encode(tag)));
            JSONArray assets = release.getJSONArray("assets");
            String apkUrl = null, sumsUrl = null;
            long size = -1;
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                String name = asset.optString("name");
                if (apkName.equals(name)) {
                    apkUrl = asset.getString("browser_download_url");
                    size = asset.optLong("size", -1);
                } else if (SUMS.equals(name)) {
                    sumsUrl = asset.getString("browser_download_url");
                }
            }
            if (apkUrl == null || sumsUrl == null) {
                fail(a.getString(R.string.clue_app_update_no_apk, apkName));
                return;
            }
            String expected = expectedSum(text(sumsUrl), apkName);
            if (expected == null) {
                fail(a.getString(R.string.clue_app_update_no_apk, apkName));
                return;
            }
            String got = download(apkUrl, apk, size);
            if (got == null) {
                return; // cancelled
            }
            if (!expected.equals(got)) {
                fail(a.getString(R.string.clue_app_update_bad_sum));
                return;
            }
            PackageInfo info = a.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
            if (info == null || !a.getPackageName().equals(info.packageName)) {
                fail(a.getString(R.string.clue_app_update_other_app, a.getPackageName()));
                return;
            }
            install(apk);
            ui(() -> busy.dismiss());
        } catch (Exception e) {
            if (!cancelled) {
                fail(a.getString(R.string.clue_app_update_failed));
            }
        } finally {
            // The session holds its own copy
            //noinspection ResultOfMethodCallIgnored
            apk.delete();
        }
    }

    // A small text file (the release's JSON, SHA256SUMS.txt)
    private String text(String url) throws IOException {
        Call c = AppUpdateCheck.http().newCall(request(url));
        call = c;
        try (Response r = c.execute()) {
            ResponseBody body = r.body();
            if (!r.isSuccessful() || body == null) {
                throw new IOException("HTTP " + r.code());
            }
            return body.string();
        }
    }

    // The APK into {@code to}, the progress on the bar; its SHA-256, or null when cancelled
    private String download(String url, File to, long size) throws Exception {
        Call c = AppUpdateCheck.http().newCall(request(url));
        call = c;
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (Response r = c.execute()) {
            ResponseBody body = r.body();
            if (!r.isSuccessful() || body == null) {
                throw new IOException("HTTP " + r.code());
            }
            long total = size > 0 ? size : body.contentLength();
            byte[] buf = new byte[64 * 1024];
            long done = 0;
            int lastPercent = -1;
            try (InputStream in = body.byteStream(); OutputStream out = new FileOutputStream(to)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelled) {
                        return null;
                    }
                    out.write(buf, 0, n);
                    sha.update(buf, 0, n);
                    done += n;
                    int percent = total > 0 ? (int) (done * 100 / total) : -1;
                    if (percent != lastPercent && percent >= 0) {
                        lastPercent = percent;
                        final float f = percent / 100f;
                        ui(() -> ClueDialog.setBusyProgress(busy, f));
                    }
                }
            }
        } catch (IOException e) {
            if (cancelled) {
                return null;
            }
            throw e;
        }
        return cancelled ? null : hex(sha.digest());
    }

    private static Request request(String url) {
        return new Request.Builder().url(url)
                .header("Accept", url.startsWith("https://api.github.com/") ? "application/vnd.github+json" : "*/*")
                .header("User-Agent", "Clue")
                .build();
    }

    // The APK to Android's installer; InstallResult hears back
    private void install(File apk) throws IOException {
        PackageInstaller installer = a.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(a.getPackageName());
        params.setSize(apk.length());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = session.openWrite("clue.apk", 0, apk.length())) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                session.fsync(out);
            }
            starter = new WeakReference<>(a);
            Intent result = new Intent(a, InstallResult.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(a, id, result, flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw e;
        }
    }

    // The error, with the release page as the way out
    private void fail(String why) {
        ui(() -> {
            busy.dismiss();
            ClueDialog.show(a, a.getString(R.string.clue_app_update_failed_title), why, null,
                    new CharSequence[]{a.getString(R.string.clue_app_update_later), a.getString(R.string.clue_app_update_page)},
                    new Runnable[]{null, () -> openReleasePage(a)});
        });
    }

    private void ui(Runnable r) {
        a.runOnUiThread(() -> {
            if (!a.isFinishing() && !a.isDestroyed()) {
                r.run();
            }
        });
    }

    /** The SHA-256 SHA256SUMS.txt lists for {@code name} ("<hex>  <name>" lines), lower case; null if none. */
    static String expectedSum(String sums, String name) {
        for (String line : sums.split("\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length == 2 && (parts[1].equals(name) || parts[1].equals("*" + name)) && parts[0].matches("[0-9a-fA-F]{64}")) {
                return parts[0].toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 0xF, 16)).append(Character.forDigit(x & 0xF, 16));
        }
        return sb.toString();
    }

    private static void deleteAll(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }
}
