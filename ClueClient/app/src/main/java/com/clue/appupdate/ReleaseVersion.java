package com.clue.appupdate;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CLUE: a release tag's version, ordered the way app/build.gradle orders versionCode:
 * MAJOR*1000000 + MINOR*10000 + PATCH*100 + (N for -rc.N, 99 for the final release). So a tag
 * compares with {@code BuildConfig.VERSION_CODE} directly.
 */
public final class ReleaseVersion {
    private static final Pattern VERSION = Pattern.compile("^v?(\\d{1,3})\\.(\\d{1,2})\\.(\\d{1,2})(?:-rc\\.(\\d{1,2}))?$");

    private ReleaseVersion() {
    }

    /** The versionCode a tag ("v0.1.2", "0.1.2-rc.3") builds with; -1 when it is no Clue version. */
    public static int code(String tag) {
        if (tag == null) {
            return -1;
        }
        Matcher m = VERSION.matcher(tag.trim());
        if (!m.matches()) {
            return -1;
        }
        int rc = 99;
        if (m.group(4) != null) {
            rc = Integer.parseInt(m.group(4));
            if (rc < 1 || rc > 98) {
                return -1;
            }
        }
        return Integer.parseInt(m.group(1)) * 1000000 + Integer.parseInt(m.group(2)) * 10000
                + Integer.parseInt(m.group(3)) * 100 + rc;
    }

    /** The tag without its "v": what the app shows. */
    public static String name(String tag) {
        String t = tag.trim();
        return t.startsWith("v") ? t.substring(1) : t;
    }
}
