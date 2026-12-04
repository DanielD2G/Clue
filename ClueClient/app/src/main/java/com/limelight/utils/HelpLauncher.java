package com.limelight.utils;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import com.limelight.HelpActivity;

public class HelpLauncher {
    public static void launchUrl(Context context, String url) {
        // Try to launch the default browser
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setData(Uri.parse(url));

            // Several Android TV devices will lie and say they do have a browser even though the OS
            // just shows an error dialog if we try to use it. We used to try to be clever and check
            // the package name of the resolved intent, but it's not worth it anymore with Android 11's
            // package visibility changes. We'll just always use the WebView on Android TV.
            if (!context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
                context.startActivity(i);
                return;
            }
        } catch (Exception e) {
            // This is only supposed to throw ActivityNotFoundException but
            // it can (at least) also throw SecurityException if a user's default
            // browser is not exported. We'll catch everything to workaround this.

            // Fall through
        }

        // This platform has no browser (possibly a leanback device)
        // We'll launch our WebView activity
        Intent i = new Intent(context, HelpActivity.class);
        i.setData(Uri.parse(url));
        context.startActivity(i);
    }

    // CLUE: help opens Clue's own docs (docs/ in the Clue repo) instead of the Moonlight wiki
    public static final String DOCS_URL = "https://github.com/DanielD2G/Clue/blob/main/docs/";

    public static void launchSetupGuide(Context context) {
        launchUrl(context, DOCS_URL + "setup.md");
    }

    public static void launchTroubleshooting(Context context) {
        launchUrl(context, DOCS_URL + "troubleshooting.md");
    }

    public static void launchGameStreamEolFaq(Context context) {
        // CLUE: Clue only supports ClueHost; the guide explains what to do with a GameStream PC
        launchUrl(context, DOCS_URL + "troubleshooting.md#my-pc-shows-up-as-nvidia-gamestream");
    }
}
