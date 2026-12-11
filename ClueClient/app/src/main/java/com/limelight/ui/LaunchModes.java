package com.limelight.ui;

import com.limelight.nvstream.http.NvApp;

// CLUE: ClueHost's four launch modes. The host publishes them in the app list with these fixed IDs
// (src/launch_modes.h in ClueHost); the Library shows them as the choices at the top instead
// of as app cards. Desktop is one screen that replaces the PC's monitor; Second screen adds a
// screen and keeps the monitor on; Mirror shows the monitor as it is; Xbox mode is Desktop's
// screen with Windows in its Xbox mode, on the PCs whose Windows has it. Every app in the list
// replaces the monitor.
//
// Hosts that derive every app's ID themselves (Rubylight hashes the UUID and the cover) cannot
// publish those IDs, so an app there is a mode when its UUID is one of MODE_UUIDS: the mode's ID
// in hex, then a fixed tail. The host's own app ID is still what gets launched.
public final class LaunchModes {
    public static final int DESKTOP_ID = 2147483620;
    public static final int SECOND_SCREEN_ID = 2147483621;
    public static final int MIRROR_ID = 2147483622;
    public static final int XBOX_ID = 2147483623;

    private static final String UUID_TAIL = "-0000-4000-8000-00000000c1e0";
    public static final String DESKTOP_UUID = "7fffffe4" + UUID_TAIL;
    public static final String SECOND_SCREEN_UUID = "7fffffe5" + UUID_TAIL;
    public static final String MIRROR_UUID = "7fffffe6" + UUID_TAIL;
    public static final String XBOX_UUID = "7fffffe7" + UUID_TAIL;

    private LaunchModes() {}

    public static boolean isMode(NvApp app) {
        return modeOf(app) != 0;
    }

    public static boolean isModeId(int appId) {
        return appId == DESKTOP_ID || appId == SECOND_SCREEN_ID || appId == MIRROR_ID || appId == XBOX_ID;
    }

    /** The mode an app is (one of the *_ID constants), by its fixed ID or its UUID; 0 for a game. */
    public static int modeOf(NvApp app) {
        if (isModeId(app.getAppId())) {
            return app.getAppId();
        }
        return modeOfUuid(app.getUuid());
    }

    public static int modeOfUuid(String uuid) {
        if (uuid == null || uuid.length() != 36) {
            return 0;
        }
        if (DESKTOP_UUID.equalsIgnoreCase(uuid)) {
            return DESKTOP_ID;
        } else if (SECOND_SCREEN_UUID.equalsIgnoreCase(uuid)) {
            return SECOND_SCREEN_ID;
        } else if (MIRROR_UUID.equalsIgnoreCase(uuid)) {
            return MIRROR_ID;
        } else if (XBOX_UUID.equalsIgnoreCase(uuid)) {
            return XBOX_ID;
        }
        return 0;
    }
}
