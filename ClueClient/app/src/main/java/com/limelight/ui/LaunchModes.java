package com.limelight.ui;

import com.limelight.nvstream.http.NvApp;

// CLUE: ClueHost's four launch modes. The host publishes them in the app list with these fixed IDs
// (src/launch_modes.h in ClueHost); the Library shows them as the choices at the top instead
// of as app cards. Desktop is one screen that replaces the PC's monitor; Second screen adds a
// screen and keeps the monitor on; Mirror shows the monitor as it is; Xbox mode is Desktop's
// screen with Windows in its Xbox mode, on the PCs whose Windows has it. Every app in the list
// replaces the monitor.
public final class LaunchModes {
    public static final int DESKTOP_ID = 2147483620;
    public static final int SECOND_SCREEN_ID = 2147483621;
    public static final int MIRROR_ID = 2147483622;
    public static final int XBOX_ID = 2147483623;

    private LaunchModes() {}

    public static boolean isMode(NvApp app) {
        return isModeId(app.getAppId());
    }

    public static boolean isModeId(int appId) {
        return appId == DESKTOP_ID || appId == SECOND_SCREEN_ID || appId == MIRROR_ID || appId == XBOX_ID;
    }
}
