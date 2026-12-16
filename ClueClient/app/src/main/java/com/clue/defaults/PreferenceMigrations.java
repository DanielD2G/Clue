package com.clue.defaults;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.clue.input.TouchMode;
import com.limelight.preferences.PreferenceConfiguration;

/**
 * First-run defaults that the preference XML can't express (the native resolution and a fixed
 * bitrate) and the one-shot moves of stored settings: to the Clue presenter, to the panel's native
 * frame rate, to the Artemis touchscreen modes and to one dead zone per stick. They must run before
 * PreferenceManager.setDefaultValues(), which only fills keys that are still missing.
 *
 * The rules read the stored values as they were before this run and write through one editor,
 * which {@link #apply(Context)} commits only when something changed.
 */
public final class PreferenceMigrations {
    public interface Prefs {
        boolean contains(String key);

        String getString(String key, String fallback);

        boolean getBoolean(String key, boolean fallback);

        int getInt(String key, int fallback);
    }

    public interface Editor {
        void putString(String key, String value);

        void putInt(String key, int value);

        void putBoolean(String key, boolean value);

        void remove(String key);
    }

    /** What the rules need from the display. Each value is read only when a rule needs it. */
    public interface Display {
        /** The resolution setting for the panel's native size, or {@code fallback} when unknown. */
        String nativeResolution(String fallback);

        /** Fastest refresh rate among the default display's modes, 0 when unknown. */
        float maxModeRefreshRate();

        /** The system "peak refresh rate" setting, 0 when missing or unreadable. */
        float peakRefreshRate();
    }

    /** The removed mouse emulation switch. */
    static final String LEGACY_MOUSE_EMULATION_PREF = "checkbox_mouse_emulation";

    private PreferenceMigrations() {
    }

    /** Applies the rules to the default shared preferences. */
    public static void apply(Context context) {
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        final SharedPreferences.Editor editor = prefs.edit();
        boolean changed = apply(new Prefs() {
            @Override
            public boolean contains(String key) {
                return prefs.contains(key);
            }

            @Override
            public String getString(String key, String fallback) {
                return prefs.getString(key, fallback);
            }

            @Override
            public boolean getBoolean(String key, boolean fallback) {
                return prefs.getBoolean(key, fallback);
            }

            @Override
            public int getInt(String key, int fallback) {
                return prefs.getInt(key, fallback);
            }
        }, new Editor() {
            @Override
            public void putString(String key, String value) {
                editor.putString(key, value);
            }

            @Override
            public void putInt(String key, int value) {
                editor.putInt(key, value);
            }

            @Override
            public void putBoolean(String key, boolean value) {
                editor.putBoolean(key, value);
            }

            @Override
            public void remove(String key) {
                editor.remove(key);
            }
        }, new AndroidDisplay(context));
        if (changed) {
            editor.apply();
        }
    }

    /** Applies the rules; true when it wrote anything. */
    public static boolean apply(Prefs prefs, Editor editor, Display display) {
        boolean changed = false;

        // A stored 360p or 480p (no longer offered) is replaced by the native resolution too
        boolean removedRes = ClueDefaults.isRemovedResolution(
                prefs.getString(PreferenceConfiguration.RESOLUTION_PREF_STRING, null));
        if ((!prefs.contains(PreferenceConfiguration.RESOLUTION_PREF_STRING) || removedRes)
                && !prefs.contains(PreferenceConfiguration.LEGACY_RES_FPS_PREF_STRING)) {
            editor.putString(PreferenceConfiguration.RESOLUTION_PREF_STRING,
                    display.nativeResolution(PreferenceConfiguration.DEFAULT_RESOLUTION));
            changed = true;
        }

        if (!prefs.contains(PreferenceConfiguration.BITRATE_PREF_STRING)
                && !prefs.contains(PreferenceConfiguration.BITRATE_PREF_OLD_STRING)) {
            editor.putInt(PreferenceConfiguration.BITRATE_PREF_STRING, ClueDefaults.BITRATE_KBPS);
            changed = true;
        }

        // Frame pacing is fixed to the Clue presenter; the settings row is gone. Every install moves
        // to it once, including an old choice of a Moonlight mode made on the settings screen. After
        // that only measurement scripts change it (am start --es clue_pacing <mode>, see
        // com.clue.measure.MeasurementKnobs), and their choice persists until the next script run.
        if (!prefs.getBoolean(ClueDefaults.PACING_FIXED_MIGRATION_PREF, false)) {
            editor.putString(PreferenceConfiguration.FRAME_PACING_PREF_STRING, ClueDefaults.FRAME_PACING);
            editor.putBoolean(ClueDefaults.PACING_FIXED_MIGRATION_PREF, true);
            changed = true;
        }

        // Default frame rate = the panel's fastest mode (165 on the TB323FU, 120 on the POCO Pad).
        // setDefaultValues() already wrote "120" on existing installs, so "120" or missing moves to
        // the native rate; any other explicit choice is kept. While the system peak refresh rate caps
        // the panel lower (Lenovo sets it per foreground app), the cap wins and the migration stays
        // pending, so a later launch moves up once the cap is lifted.
        if (!prefs.getBoolean(ClueDefaults.FPS_NATIVE_MIGRATION_PREF, false)) {
            float modeMax = display.maxModeRefreshRate();
            float peak = display.peakRefreshRate();
            float usable = peak > 0 ? Math.min(modeMax, peak) : modeMax;
            String fps = ClueDefaults.migratedFps(
                    prefs.getString(PreferenceConfiguration.FPS_PREF_STRING, null),
                    ClueDefaults.nativeFps(usable));
            if (fps != null) {
                editor.putString(PreferenceConfiguration.FPS_PREF_STRING, fps);
                changed = true;
            }
            if (ClueDefaults.fpsMigrationFinal(modeMax, peak)) {
                editor.putBoolean(ClueDefaults.FPS_NATIVE_MIGRATION_PREF, true);
                changed = true;
            }
        }

        // The Artemis touchscreen mode list replaces checkbox_touchscreen_trackpad. Its old default
        // can't be told apart from a choice, so every install moves to Multi-touch once.
        String touchMode = TouchMode.migrationValue(prefs.getBoolean(TouchMode.MIGRATION_PREF, false));
        if (touchMode != null) {
            editor.putString(TouchMode.PREF, touchMode);
            editor.remove(TouchMode.LEGACY_TRACKPAD_PREF);
            editor.putBoolean(TouchMode.MIGRATION_PREF, true);
            changed = true;
        }

        // One dead zone per stick replaces the single slider: its value goes to both sticks
        if (prefs.contains(PreferenceConfiguration.LEGACY_DEADZONE_PREF_STRING)) {
            int deadzone = prefs.getInt(PreferenceConfiguration.LEGACY_DEADZONE_PREF_STRING,
                    PreferenceConfiguration.DEFAULT_DEADZONE);
            if (!prefs.contains(PreferenceConfiguration.LEFT_DEADZONE_PREF_STRING)) {
                editor.putInt(PreferenceConfiguration.LEFT_DEADZONE_PREF_STRING, deadzone);
            }
            if (!prefs.contains(PreferenceConfiguration.RIGHT_DEADZONE_PREF_STRING)) {
                editor.putInt(PreferenceConfiguration.RIGHT_DEADZONE_PREF_STRING, deadzone);
            }
            editor.remove(PreferenceConfiguration.LEGACY_DEADZONE_PREF_STRING);
            changed = true;
        }

        // Mouse emulation is turned on by giving it a controller shortcut (com.clue.input.Shortcuts):
        // its switch is gone
        if (prefs.contains(LEGACY_MOUSE_EMULATION_PREF)) {
            editor.remove(LEGACY_MOUSE_EMULATION_PREF);
            changed = true;
        }

        return changed;
    }

    private static final class AndroidDisplay implements Display {
        private final Context context;

        AndroidDisplay(Context context) {
            this.context = context;
        }

        private android.view.Display defaultDisplay() {
            android.hardware.display.DisplayManager dm =
                    (android.hardware.display.DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            return dm != null ? dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) : null;
        }

        @Override
        public String nativeResolution(String fallback) {
            android.view.Display display = defaultDisplay();
            if (display == null) {
                return fallback;
            }
            android.view.Display.Mode mode = display.getMode();
            return ClueDefaults.nativeResolution(mode.getPhysicalWidth(), mode.getPhysicalHeight());
        }

        @Override
        public float maxModeRefreshRate() {
            android.view.Display display = defaultDisplay();
            if (display == null) {
                return 0;
            }
            float max = display.getRefreshRate();
            for (android.view.Display.Mode mode : display.getSupportedModes()) {
                max = Math.max(max, mode.getRefreshRate());
            }
            return max;
        }

        // That user vote outranks the app's mode request in DisplayModeDirector, so a 165 fps stream
        // on a panel capped at 120 Hz would land on 120 Hz. Lenovo rewrites it per foreground app.
        @Override
        public float peakRefreshRate() {
            try {
                String peak = android.provider.Settings.System.getString(context.getContentResolver(), "peak_refresh_rate");
                return peak != null ? Math.max(0f, Float.parseFloat(peak)) : 0f;
            } catch (RuntimeException e) {
                return 0f; // Not readable or not a number on this build: use the display modes alone
            }
        }
    }
}
