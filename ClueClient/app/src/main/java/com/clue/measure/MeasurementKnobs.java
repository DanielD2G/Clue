package com.clue.measure;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.clue.audio.ClueAudio;
import com.clue.audio.MicrophonePolicy;
import com.clue.defaults.ClueDefaults;
import com.clue.video.PresentPolicy;
import com.limelight.preferences.PreferenceConfiguration;

import java.util.Arrays;
import java.util.List;

/**
 * Settings that measurement scripts change at launch through {@code am start} extras on PcView, and the
 * reads of the ones the stream uses. Each choice is stored as a preference and persists until a script
 * passes the extra again. The Settings screen shows none of them.
 */
public final class MeasurementKnobs {
    /** --es clue_pacing &lt;mode&gt;, stored as the frame pacing setting. */
    public static final String PACING = "clue_pacing";
    /** --ez clue_aaudio &lt;bool&gt;, the AAudio output path. */
    public static final String AAUDIO = ClueAudio.PREF;
    /** --ei clue_drop_every &lt;N&gt;, test-only controller loss injection, 0 turns it off. */
    public static final String DROP_EVERY = "clue_drop_every";
    /** --ei clue_photon_test &lt;presses&gt;, a one-shot button-to-frame test for the next stream. */
    public static final String PHOTON_TEST = "clue_photon_test";
    /** --es clue_present &lt;base|ready|ready-margin&gt;, the presenter variant; "default" forgets it. */
    public static final String PRESENT = "clue_present";
    /** --ez clue_async_decode &lt;bool&gt;, the async MediaCodec output path. */
    public static final String ASYNC_DECODE = "clue_async_decode";
    /** --ez clue_adpf_hints &lt;bool&gt;, stored as the decoder performance hints setting. */
    public static final String ADPF_HINTS = "clue_adpf_hints";
    /** --ei clue_bitrate_kbps &lt;kbps&gt;, stored as the bitrate setting. */
    public static final String BITRATE_KBPS = "clue_bitrate_kbps";
    /** --es clue_video_format &lt;value&gt;, stored as the codec setting. */
    public static final String VIDEO_FORMAT = "clue_video_format";
    /** --es clue_fps &lt;n&gt;, stored as the frame rate setting. */
    public static final String FPS = "clue_fps";
    /** --ez clue_mic &lt;bool&gt;, stored as the microphone setting (grant RECORD_AUDIO with pm grant). */
    public static final String MIC = "clue_mic";
    /** --es clue_mic_source &lt;mic|voice&gt;, the Android audio source of the microphone; "default" forgets it. */
    public static final String MIC_SOURCE = "clue_mic_source";

    /** The value of {@link #PRESENT} that removes the stored variant. */
    static final String PRESENT_FORGET = "default";

    // Only values the settings screen itself offers are accepted. Anything else is ignored.
    static final List<String> PACING_VALUES = Arrays.asList("clue", "latency", "balanced", "cap-fps", "smoothness");
    static final List<String> VIDEO_FORMAT_VALUES = Arrays.asList("auto", "forceav1", "forceh265", "neverh265");
    static final List<String> FPS_VALUES = Arrays.asList("30", "60", "90", "120", "144", "165");
    static final int MIN_BITRATE_KBPS = 500;

    private MeasurementKnobs() {
    }

    /** The extras of a launch intent, behind an interface so the rules run in JVM tests. */
    interface Extras {
        boolean has(String key);

        String getString(String key);

        int getInt(String key, int defaultValue);

        boolean getBoolean(String key, boolean defaultValue);
    }

    /** Stores every knob the launch intent carries. Called once by PcView.onCreate. */
    public static void storeFromIntent(Context context, final Intent intent) {
        if (intent == null) {
            return;
        }
        SharedPreferences.Editor editor = PreferenceManager.getDefaultSharedPreferences(context).edit();
        boolean changed = store(new Extras() {
            @Override
            public boolean has(String key) {
                return intent.hasExtra(key);
            }

            @Override
            public String getString(String key) {
                return intent.getStringExtra(key);
            }

            @Override
            public int getInt(String key, int defaultValue) {
                return intent.getIntExtra(key, defaultValue);
            }

            @Override
            public boolean getBoolean(String key, boolean defaultValue) {
                return intent.getBooleanExtra(key, defaultValue);
            }
        }, editor);
        if (changed) {
            editor.apply();
        }
    }

    /** Writes the knobs present in {@code extras} to {@code editor}; returns whether it wrote anything. */
    static boolean store(Extras extras, SharedPreferences.Editor editor) {
        boolean changed = false;

        String pacing = extras.getString(PACING);
        if (pacing != null && PACING_VALUES.contains(pacing)) {
            editor.putString(PreferenceConfiguration.FRAME_PACING_PREF_STRING, pacing);
            changed = true;
        }
        if (extras.has(AAUDIO)) {
            editor.putBoolean(AAUDIO, extras.getBoolean(AAUDIO, true));
            changed = true;
        }
        if (extras.has(DROP_EVERY)) {
            editor.putInt(DROP_EVERY, extras.getInt(DROP_EVERY, 0));
            changed = true;
        }
        if (extras.has(PHOTON_TEST)) {
            editor.putInt(PHOTON_TEST, extras.getInt(PHOTON_TEST, 0));
            changed = true;
        }
        if (extras.has(PRESENT)) {
            String present = extras.getString(PRESENT);
            if (PRESENT_FORGET.equals(present)) {
                editor.remove(PRESENT);
            } else {
                editor.putString(PRESENT, present);
            }
            changed = true;
        }
        if (extras.has(ASYNC_DECODE)) {
            editor.putBoolean(ASYNC_DECODE, extras.getBoolean(ASYNC_DECODE, false));
            changed = true;
        }
        if (extras.has(ADPF_HINTS)) {
            editor.putBoolean(com.clue.perf.DecoderHints.PREF, extras.getBoolean(ADPF_HINTS, false));
            changed = true;
        }

        int kbps = extras.getInt(BITRATE_KBPS, 0);
        if (kbps >= MIN_BITRATE_KBPS && kbps <= ClueDefaults.MAX_BITRATE_KBPS) {
            editor.putInt(PreferenceConfiguration.BITRATE_PREF_STRING, kbps);
            changed = true;
        }
        String format = extras.getString(VIDEO_FORMAT);
        if (format != null && VIDEO_FORMAT_VALUES.contains(format)) {
            editor.putString(PreferenceConfiguration.VIDEO_FORMAT_PREF_STRING, format);
            changed = true;
        }
        String fps = extras.getString(FPS);
        if (fps != null && FPS_VALUES.contains(fps)) {
            editor.putString(PreferenceConfiguration.FPS_PREF_STRING, fps);
            changed = true;
        }
        if (extras.has(MIC)) {
            editor.putBoolean(PreferenceConfiguration.MICROPHONE_PREF_STRING, extras.getBoolean(MIC, false));
            changed = true;
        }
        String micSource = extras.getString(MIC_SOURCE);
        if (PRESENT_FORGET.equals(micSource)) {
            editor.remove(MIC_SOURCE);
            changed = true;
        } else if (MicrophonePolicy.isSource(micSource)) {
            editor.putString(MIC_SOURCE, micSource);
            changed = true;
        }
        return changed;
    }

    /** The presenter variant for the next stream. */
    public static String presentVariant(SharedPreferences prefs) {
        return prefs.getString(PRESENT, PresentPolicy.DEFAULT_VARIANT);
    }

    /** Controller loss injection: drop every Nth input packet, 0 for none. */
    public static int dropEvery(SharedPreferences prefs) {
        return prefs.getInt(DROP_EVERY, 0);
    }

    /** The Android audio source of the microphone (MicrophonePolicy.audioSource). */
    public static int micSource(SharedPreferences prefs) {
        return MicrophonePolicy.audioSource(prefs.getString(MIC_SOURCE, MicrophonePolicy.SOURCE_MIC));
    }

    /** Whether the async decode path is on. */
    public static boolean asyncDecode(SharedPreferences prefs) {
        return prefs.getBoolean(ASYNC_DECODE, false);
    }

    /**
     * The presses of a requested photon test, 0 when none is pending. A pending request is
     * removed, so it runs once.
     */
    public static int takePhotonTestPresses(SharedPreferences prefs) {
        int presses = prefs.getInt(PHOTON_TEST, 0);
        if (presses > 0) {
            prefs.edit().remove(PHOTON_TEST).apply();
        }
        return presses;
    }
}
