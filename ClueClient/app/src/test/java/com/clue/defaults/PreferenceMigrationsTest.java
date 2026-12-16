package com.clue.defaults;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.clue.input.TouchMode;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class PreferenceMigrationsTest {
    private static final String RES = PreferenceConfiguration.RESOLUTION_PREF_STRING;
    private static final String FPS = PreferenceConfiguration.FPS_PREF_STRING;
    private static final String BITRATE = PreferenceConfiguration.BITRATE_PREF_STRING;
    private static final String PACING = PreferenceConfiguration.FRAME_PACING_PREF_STRING;

    /** Stored values, read as they were before the run; writes go to {@link #written}. */
    private static final class Store implements PreferenceMigrations.Prefs, PreferenceMigrations.Editor {
        final Map<String, Object> stored = new HashMap<>();
        final Map<String, Object> written = new HashMap<>();
        final Set<String> removed = new HashSet<>();

        Store with(String key, Object value) {
            stored.put(key, value);
            return this;
        }

        Store migrated() {
            return with(ClueDefaults.PACING_FIXED_MIGRATION_PREF, true)
                    .with(ClueDefaults.FPS_NATIVE_MIGRATION_PREF, true)
                    .with(TouchMode.MIGRATION_PREF, true);
        }

        @Override
        public boolean contains(String key) {
            return stored.containsKey(key);
        }

        @Override
        public String getString(String key, String fallback) {
            Object v = stored.get(key);
            return v != null ? (String) v : fallback;
        }

        @Override
        public boolean getBoolean(String key, boolean fallback) {
            Object v = stored.get(key);
            return v != null ? (Boolean) v : fallback;
        }

        @Override
        public int getInt(String key, int fallback) {
            Object v = stored.get(key);
            return v != null ? (Integer) v : fallback;
        }

        @Override
        public void putString(String key, String value) {
            written.put(key, value);
        }

        @Override
        public void putInt(String key, int value) {
            written.put(key, value);
        }

        @Override
        public void putBoolean(String key, boolean value) {
            written.put(key, value);
        }

        @Override
        public void remove(String key) {
            removed.add(key);
        }
    }

    private static final class Panel implements PreferenceMigrations.Display {
        final String resolution;
        final float modeMax;
        final float peak;
        int reads;

        Panel(String resolution, float modeMax, float peak) {
            this.resolution = resolution;
            this.modeMax = modeMax;
            this.peak = peak;
        }

        @Override
        public String nativeResolution(String fallback) {
            reads++;
            return resolution != null ? resolution : fallback;
        }

        @Override
        public float maxModeRefreshRate() {
            reads++;
            return modeMax;
        }

        @Override
        public float peakRefreshRate() {
            reads++;
            return peak;
        }
    }

    private static final Panel LEGION = new Panel("3040x1904", 165, 0);

    @Test
    public void freshInstallGetsTheNativeSettings() {
        Store s = new Store();
        assertTrue(PreferenceMigrations.apply(s, s, LEGION));
        assertEquals("3040x1904", s.written.get(RES));
        assertEquals(ClueDefaults.BITRATE_KBPS, s.written.get(BITRATE));
        assertEquals(ClueDefaults.FRAME_PACING, s.written.get(PACING));
        assertEquals("165", s.written.get(FPS));
        assertEquals(TouchMode.DEFAULT, s.written.get(TouchMode.PREF));
        assertTrue(s.removed.contains(TouchMode.LEGACY_TRACKPAD_PREF));
        assertEquals(true, s.written.get(ClueDefaults.PACING_FIXED_MIGRATION_PREF));
        assertEquals(true, s.written.get(ClueDefaults.FPS_NATIVE_MIGRATION_PREF));
        assertEquals(true, s.written.get(TouchMode.MIGRATION_PREF));
    }

    @Test
    public void migratedInstallIsLeftAloneAndTheDisplayIsNotRead() {
        Store s = new Store().migrated().with(RES, "1920x1080").with(BITRATE, 50000).with(FPS, "60");
        Panel panel = new Panel("3040x1904", 165, 0);
        assertFalse(PreferenceMigrations.apply(s, s, panel));
        assertTrue(s.written.isEmpty());
        assertTrue(s.removed.isEmpty());
        assertEquals(0, panel.reads);
    }

    @Test
    public void removedResolutionIsReplacedByTheNativeOne() {
        Store s = new Store().migrated().with(RES, "854x480").with(BITRATE, 50000);
        assertTrue(PreferenceMigrations.apply(s, s, LEGION));
        assertEquals("3040x1904", s.written.get(RES));
    }

    @Test
    public void legacyKeysKeepTheirSettings() {
        Store s = new Store().migrated()
                .with(PreferenceConfiguration.LEGACY_RES_FPS_PREF_STRING, "1280x720@60")
                .with(PreferenceConfiguration.BITRATE_PREF_OLD_STRING, 20);
        assertFalse(PreferenceMigrations.apply(s, s, LEGION));
        assertNull(s.written.get(RES));
        assertNull(s.written.get(BITRATE));
    }

    @Test
    public void unknownDisplayFallsBackToTheDefaultResolution() {
        Store s = new Store().migrated().with(BITRATE, 50000);
        PreferenceMigrations.apply(s, s, new Panel(null, 0, 0));
        assertEquals(PreferenceConfiguration.DEFAULT_RESOLUTION, s.written.get(RES));
    }

    @Test
    public void anOldPacingChoiceMovesToTheCluePresenterOnce() {
        Store s = new Store().with(RES, "3040x1904").with(BITRATE, 50000).with(PACING, "latency")
                .with(ClueDefaults.FPS_NATIVE_MIGRATION_PREF, true).with(TouchMode.MIGRATION_PREF, true);
        assertTrue(PreferenceMigrations.apply(s, s, LEGION));
        assertEquals(ClueDefaults.FRAME_PACING, s.written.get(PACING));
        assertEquals(true, s.written.get(ClueDefaults.PACING_FIXED_MIGRATION_PREF));
    }

    @Test
    public void anExplicitFrameRateIsKeptAndTheMigrationEnds() {
        Store s = new Store().with(RES, "3040x1904").with(BITRATE, 50000).with(FPS, "60")
                .with(ClueDefaults.PACING_FIXED_MIGRATION_PREF, true).with(TouchMode.MIGRATION_PREF, true);
        assertTrue(PreferenceMigrations.apply(s, s, LEGION));
        assertNull(s.written.get(FPS));
        assertEquals(true, s.written.get(ClueDefaults.FPS_NATIVE_MIGRATION_PREF));
    }

    @Test
    public void aPeakRefreshCapWinsAndKeepsTheMigrationPending() {
        Store s = new Store().with(RES, "3040x1904").with(BITRATE, 50000)
                .with(ClueDefaults.PACING_FIXED_MIGRATION_PREF, true).with(TouchMode.MIGRATION_PREF, true);
        assertTrue(PreferenceMigrations.apply(s, s, new Panel("3040x1904", 165, 120)));
        assertEquals("120", s.written.get(FPS));
        assertNull(s.written.get(ClueDefaults.FPS_NATIVE_MIGRATION_PREF));
    }

    private static final String DZ = PreferenceConfiguration.LEGACY_DEADZONE_PREF_STRING;
    private static final String DZ_LEFT = PreferenceConfiguration.LEFT_DEADZONE_PREF_STRING;
    private static final String DZ_RIGHT = PreferenceConfiguration.RIGHT_DEADZONE_PREF_STRING;

    private static Store settled() {
        return new Store().migrated().with(RES, "3040x1904").with(BITRATE, 50000);
    }

    @Test
    public void theOldDeadZoneGoesToBothSticks() {
        Store s = settled().with(DZ, 12);
        assertTrue(PreferenceMigrations.apply(s, s, LEGION));
        assertEquals(12, s.written.get(DZ_LEFT));
        assertEquals(12, s.written.get(DZ_RIGHT));
        assertTrue(s.removed.contains(DZ));
    }

    @Test
    public void aStickThatHasItsOwnDeadZoneKeepsIt() {
        Store s = settled().with(DZ, 12).with(DZ_LEFT, 3);
        assertTrue(PreferenceMigrations.apply(s, s, LEGION));
        assertNull(s.written.get(DZ_LEFT));
        assertEquals(12, s.written.get(DZ_RIGHT));
        assertTrue(s.removed.contains(DZ));
    }

    @Test
    public void noOldDeadZoneWritesNothing() {
        Store s = settled();
        assertFalse(PreferenceMigrations.apply(s, s, LEGION));
        assertNull(s.written.get(DZ_LEFT));
        assertNull(s.written.get(DZ_RIGHT));
    }

    @Test
    public void theMouseEmulationSwitchIsRemoved() {
        Store s = settled().with(PreferenceMigrations.LEGACY_MOUSE_EMULATION_PREF, true);
        assertTrue(PreferenceMigrations.apply(s, s, LEGION));
        assertTrue(s.removed.contains(PreferenceMigrations.LEGACY_MOUSE_EMULATION_PREF));
    }
}
