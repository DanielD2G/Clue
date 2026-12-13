package com.clue.defaults;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.clue.net.HostCapabilities;
import com.limelight.BuildConfig;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamSettings;

/** One explicit codec choice per PC. The fixed profile never overwrites ordinary stream settings. */
public final class Vbc2Profile {
    public static final String HOST = "com.clue.vbc2.host";
    public static final String OFFERED = "com.clue.vbc2.offered";
    private static final String PREFS = "Vbc2Hosts";

    private Vbc2Profile() {}

    public static boolean supported() {
        return BuildConfig.VBC2 && Build.VERSION.SDK_INT >= 33 && Build.MODEL.endsWith("TB323FU");
    }

    public static Intent settings(Context context, String uuid, ComputerDetails pc) {
        Intent intent = new Intent(context, StreamSettings.class);
        if (supported() && uuid != null) {
            boolean offered = pc != null && uuid.equalsIgnoreCase(pc.uuid) &&
                    pc.state == ComputerDetails.State.ONLINE && pc.offersVbc2;
            intent.putExtra(HOST, uuid).putExtra(OFFERED, offered);
        }
        return intent;
    }

    public static boolean selected(Context context, String uuid) {
        return supported() && uuid != null &&
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(uuid, false);
    }

    public static void select(Context context, String uuid, boolean value) {
        if (supported() && uuid != null) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(uuid, value).apply();
        }
    }

    /** Apply after per-game overrides, only to the in-memory configuration for this connection. */
    public static void apply(PreferenceConfiguration p) {
        p.width = HostCapabilities.VBC2_WIDTH;
        p.height = HostCapabilities.VBC2_HEIGHT;
        p.fps = HostCapabilities.VBC2_FPS;
        p.bitrate = HostCapabilities.VBC2_KBPS;
        // On the native panel use SurfaceHolder.setFixedSize. StreamView's aspect-ratio
        // calculation otherwise truncates 3040 / (3040.0 / 1904) to a 1903-row EGL window.
        p.stretchVideo = true;
        p.enableHdr = false;
        p.automaticFec = false;
        p.framePacing = PreferenceConfiguration.FRAME_PACING_CLUE;
        p.videoFormat = PreferenceConfiguration.FormatOption.AUTO;
    }
}
