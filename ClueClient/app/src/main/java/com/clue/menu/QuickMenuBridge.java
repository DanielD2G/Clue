package com.clue.menu;

import android.app.Activity;
import android.os.Build;
import android.view.View;

import com.clue.ui.StreamOverlays;
import com.limelight.Game;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.NvApp;
import com.limelight.preferences.PreferenceConfiguration;

/**
 * What the quick menu (GameMenu) reads and changes during a stream: the frame meter, the touch
 * mode, the local cursor, the on-screen controls and face-button settings, the soft keyboard, the
 * microphone's mute, and what is streaming. Game builds one in onCreate and hands it to GameMenu;
 * the touch mode and the cursor stay in Game, which lends them through {@link Input}.
 */
public final class QuickMenuBridge {
    /** The input state that lives in Game. */
    public interface Input {
        int mouseMode();

        void applyMouseMode(int mode);

        boolean localCursorShown();

        void toggleLocalCursor();
    }

    private final Activity activity;
    private final PreferenceConfiguration prefConfig;
    private final StreamOverlays overlays;
    private final View streamView;
    private final String pcName;
    private final String appName;
    private final NvApp app;
    private final Input input;
    private final com.clue.audio.MicrophoneSession microphone;

    private long streamStartMs; // when the stream started, for the menu's session clock
    private StreamBitrate bitrate;

    private com.clue.input.gyro.GyroAim gyro;

    /** Gyro aiming; Game sets it once, before the menu can open. */
    public void setGyro(com.clue.input.gyro.GyroAim gyro) {
        this.gyro = gyro;
    }

    /** Gyro aiming's settings now. */
    public com.clue.input.gyro.GyroSettings gyroSettings() {
        return gyro != null ? gyro.settings() : com.clue.input.gyro.GyroSettings.load(activity);
    }

    /** Changes one gyro setting now and for the next streams (the same as in Settings). */
    public void setGyroSetting(String key, Object value) {
        android.content.SharedPreferences.Editor e = android.preference.PreferenceManager.getDefaultSharedPreferences(activity).edit();
        if (value instanceof Boolean) {
            e.putBoolean(key, (Boolean) value);
        } else if (value instanceof Integer) {
            e.putInt(key, (Integer) value);
        } else {
            e.putString(key, String.valueOf(value));
        }
        e.apply();
        if (gyro != null) {
            gyro.apply(com.clue.input.gyro.GyroSettings.load(activity));
        }
    }

    /** The live bitrate of the stream; Game sets it once, before the menu can open. */
    public void setStreamBitrate(StreamBitrate bitrate) {
        this.bitrate = bitrate;
    }

    /** The live bitrate, or null when the host of the current stream does not let the client change it. */
    public StreamBitrate liveBitrate() {
        return bitrate != null && bitrate.supported() ? bitrate : null;
    }

    public QuickMenuBridge(Activity activity, PreferenceConfiguration prefConfig, StreamOverlays overlays,
                           View streamView, String pcName, String appName, NvApp app, Input input,
                           com.clue.audio.MicrophoneSession microphone) {
        this.activity = activity;
        this.prefConfig = prefConfig;
        this.overlays = overlays;
        this.streamView = streamView;
        this.pcName = pcName;
        this.appName = appName;
        this.app = app;
        this.input = input;
        this.microphone = microphone;
    }

    /** Starts the session clock; Game calls it when the connection is up. */
    public void onStreamStarted() {
        streamStartMs = android.os.SystemClock.elapsedRealtime();
    }

    // State lines of the quick menu cards (read once when the menu opens)
    public int hudLevel() {
        return overlays.hud().level();
    }

    public int mouseMode() {
        return input.mouseMode();
    }

    public boolean onscreenControllerShown() {
        return prefConfig.onscreenController;
    }

    /** Frame meter: FrameMeterHud.OFF, COMPACT or FULL. */
    public void setHudLevel(int level) {
        overlays.setMeterLevel(level);
    }

    /** Frame meter corner: FrameMeterView.TOP_LEFT, TOP_RIGHT or BOTTOM_LEFT. */
    public int meterPosition() {
        return overlays.hud().position();
    }

    public void setMeterPosition(int position) {
        overlays.hud().setPosition(position);
    }

    /** Sets the touchscreen mode from the quick menu's choice list (remembered when the user asked). */
    public void setMouseMode(int mode) {
        input.applyMouseMode(mode);
        if (prefConfig.rememberMouseMode) {
            android.preference.PreferenceManager.getDefaultSharedPreferences(activity).edit()
                    .putString(com.clue.input.TouchMode.PREF, String.valueOf(mode)).apply();
        }
    }

    public boolean localCursorShown() {
        return input.localCursorShown();
    }

    public void toggleLocalCursor() {
        input.toggleLocalCursor();
    }

    /** Whether the tablet's microphone goes to the PC in this stream (muted or not). */
    public boolean microphoneActive() {
        return microphone != null && microphone.active();
    }

    public boolean microphoneMuted() {
        return microphone != null && microphone.muted();
    }

    /** Mutes or unmutes the microphone; while muted Android stops recording and nothing is sent. */
    public void setMicrophoneMuted(boolean muted) {
        if (microphone != null) {
            microphone.setMuted(muted);
        }
    }

    public boolean faceButtonsSwapped() {
        return prefConfig.flipFaceButtons;
    }

    /** Swaps A/B and X/Y now and for the next streams (the same setting as in Settings). */
    public void setFaceButtonsSwapped(boolean swapped) {
        prefConfig.flipFaceButtons = swapped;
        PreferenceConfiguration.saveFlipFaceButtons(activity, swapped);
    }

    /** Whether the soft keyboard is up (Android 11+; false when it can't be told). */
    public boolean keyboardShown() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && streamView != null) {
            android.view.WindowInsets insets = streamView.getRootWindowInsets();
            return insets != null && insets.isVisible(android.view.WindowInsets.Type.ime());
        }
        return false;
    }

    public String pcName() {
        return pcName;
    }

    /** The title as displayed (the quit dialog), without the padding some hosts sort by. */
    public String appName() {
        return com.clue.ui.AppNames.display(app != null ? app.getAppName() : appName);
    }

    public int appId() {
        return app != null ? app.getAppId() : StreamConfiguration.INVALID_APP_ID;
    }

    /** The launch mode being streamed (LaunchModes.*_ID), or 0 for a game. */
    public int modeId() {
        int mode = activity.getIntent().getIntExtra(Game.EXTRA_APP_MODE, 0);
        return mode != 0 ? mode : com.clue.net.LaunchModes.isModeId(appId()) ? appId() : 0;
    }

    /** The quick menu header's live line: "PC · 1904p · 165 FPS · AV1 · 1:24:07". */
    public String sessionLine() {
        long elapsedMs = streamStartMs > 0 ? android.os.SystemClock.elapsedRealtime() - streamStartMs : -1;
        return SessionLine.format(pcName, prefConfig.height, prefConfig.fps,
                overlays.hud().codecLabel(), elapsedMs);
    }
}
