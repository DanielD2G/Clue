package com.clue.trace;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.preference.PreferenceManager;

import com.clue.measure.MeasurementKnobs;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Starts a stream's trace: applies the controller loss knob and opens a {@link TraceSession} with
 * the stream's settings as its metadata. Game calls {@link #start} once, before the connection
 * starts, so the session exists before the first decode unit can arrive.
 */
public final class TraceSetup {
    /** The "Performance traces" switch in Settings (on by default, as in preferences.xml). */
    public static final String TRACE_ENABLED_PREF = "clue_trace_enabled";

    private TraceSetup() {
    }

    /**
     * Applies the {@code clue_drop_every} knob to the native input path and starts a trace session
     * when tracing is on.
     *
     * @return the session, or null when tracing is off
     */
    public static TraceSession start(Context context, PreferenceConfiguration config) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String present = MeasurementKnobs.presentVariant(prefs);
        int dropEvery = MeasurementKnobs.dropEvery(prefs);
        MoonBridge.clueSetInputDropEvery(dropEvery);
        Map<String, String> meta = meta(Build.MODEL, config.width, config.height, config.fps,
                config.bitrate, config.framePacing, present,
                com.limelight.BuildConfig.VERSION_NAME, dropEvery);
        if (config.clueAdpfHints) {
            meta.put("adpfHints", "on"); // the setting only; logcat says whether a session opened
        }
        if (!prefs.getBoolean(TRACE_ENABLED_PREF, true)) {
            return null;
        }
        return TraceSession.start(context, meta);
    }

    /**
     * The session metadata, in the order meta.txt lists it. {@code inputDropEvery} is present only
     * while the controller loss knob is on.
     */
    public static Map<String, String> meta(String device, int width, int height, int fps,
                                           int bitrateKbps, int framePacing, String present,
                                           String appVersion, int dropEvery) {
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("device", device);
        meta.put("resolution", width + "x" + height);
        meta.put("fps", String.valueOf(fps));
        meta.put("bitrateKbps", String.valueOf(bitrateKbps));
        meta.put("framePacing", String.valueOf(framePacing));
        meta.put("present", present);
        meta.put("appVersion", appVersion);
        if (dropEvery > 0) {
            meta.put("inputDropEvery", String.valueOf(dropEvery));
        }
        return meta;
    }
}
