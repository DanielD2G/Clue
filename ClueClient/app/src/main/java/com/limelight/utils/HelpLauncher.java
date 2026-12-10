package com.limelight.utils;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.limelight.HelpActivity;

public class HelpLauncher {
    public static void launchUrl(Context context, String url) {
        // Try to launch the default browser
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setData(Uri.parse(url));

            // CLUE: upstream always used the WebView on Android TV; Clue does not target TVs
            context.startActivity(i);
            return;
        } catch (Exception e) {
            // This is only supposed to throw ActivityNotFoundException but
            // it can (at least) also throw SecurityException if a user's default
            // browser is not exported. We'll catch everything to workaround this.

            // Fall through
        }

        // This platform has no browser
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
