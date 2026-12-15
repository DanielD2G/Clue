package com.clue.measure;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import com.clue.video.PresentPolicy;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class MeasurementKnobsTest {

    /** Launch extras backed by a map, as am start would deliver them. */
    private static final class MapExtras implements MeasurementKnobs.Extras {
        final Map<String, Object> values = new HashMap<>();

        MapExtras with(String key, Object value) {
            values.put(key, value);
            return this;
        }

        @Override
        public boolean has(String key) {
            return values.containsKey(key);
        }

        @Override
        public String getString(String key) {
            Object v = values.get(key);
            return v instanceof String ? (String) v : null;
        }

        @Override
        public int getInt(String key, int defaultValue) {
            Object v = values.get(key);
            return v instanceof Integer ? (Integer) v : defaultValue;
        }

        @Override
        public boolean getBoolean(String key, boolean defaultValue) {
            Object v = values.get(key);
            return v instanceof Boolean ? (Boolean) v : defaultValue;
        }
    }

    /** In-memory preferences; the editor writes straight through. */
    private static final class FakePrefs implements SharedPreferences, SharedPreferences.Editor {
        final Map<String, Object> values = new HashMap<>();
        int applies;

        @Override public Map<String, ?> getAll() { return values; }
        @Override public String getString(String k, String d) { return values.containsKey(k) ? (String) values.get(k) : d; }
        @Override public Set<String> getStringSet(String k, Set<String> d) { return d; }
        @Override public int getInt(String k, int d) { return values.containsKey(k) ? (Integer) values.get(k) : d; }
        @Override public long getLong(String k, long d) { return d; }
        @Override public float getFloat(String k, float d) { return d; }
        @Override public boolean getBoolean(String k, boolean d) { return values.containsKey(k) ? (Boolean) values.get(k) : d; }
        @Override public boolean contains(String k) { return values.containsKey(k); }
        @Override public Editor edit() { return this; }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }

        @Override public Editor putString(String k, String v) { values.put(k, v); return this; }
        @Override public Editor putStringSet(String k, Set<String> v) { values.put(k, v); return this; }
        @Override public Editor putInt(String k, int v) { values.put(k, v); return this; }
        @Override public Editor putLong(String k, long v) { values.put(k, v); return this; }
        @Override public Editor putFloat(String k, float v) { values.put(k, v); return this; }
        @Override public Editor putBoolean(String k, boolean v) { values.put(k, v); return this; }
        @Override public Editor remove(String k) { values.remove(k); return this; }
        @Override public Editor clear() { values.clear(); return this; }
        @Override public boolean commit() { applies++; return true; }
        @Override public void apply() { applies++; }
    }

    @Test
    public void noExtrasWritesNothing() {
        FakePrefs prefs = new FakePrefs();
        assertFalse(MeasurementKnobs.store(new MapExtras(), prefs));
        assertTrue(prefs.values.isEmpty());
    }

    @Test
    public void pacingAcceptsOnlyTheSettingsScreenModes() {
        for (String mode : new String[]{"clue", "latency", "balanced", "cap-fps", "smoothness"}) {
            FakePrefs prefs = new FakePrefs();
            assertTrue(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.PACING, mode), prefs));
            assertEquals(mode, prefs.values.get(PreferenceConfiguration.FRAME_PACING_PREF_STRING));
        }
        FakePrefs prefs = new FakePrefs();
        assertFalse(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.PACING, "fast"), prefs));
        assertTrue(prefs.values.isEmpty());
    }

    @Test
    public void presentStoresTheVariantAndDefaultForgetsIt() {
        FakePrefs prefs = new FakePrefs();
        MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.PRESENT, "base"), prefs);
        assertEquals("base", MeasurementKnobs.presentVariant(prefs));

        assertTrue(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.PRESENT, "default"), prefs));
        assertFalse(prefs.values.containsKey(MeasurementKnobs.PRESENT));
        assertEquals(PresentPolicy.DEFAULT_VARIANT, MeasurementKnobs.presentVariant(prefs));
    }

    @Test
    public void micKnobStoresTheSetting() {
        FakePrefs prefs = new FakePrefs();
        assertTrue(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.MIC, true), prefs));
        assertEquals(Boolean.TRUE, prefs.values.get(PreferenceConfiguration.MICROPHONE_PREF_STRING));
        assertTrue(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.MIC, false), prefs));
        assertEquals(Boolean.FALSE, prefs.values.get(PreferenceConfiguration.MICROPHONE_PREF_STRING));
    }

    @Test
    public void micSourceDefaultsToThePlainMicAndAcceptsOnlyKnownSources() {
        FakePrefs prefs = new FakePrefs();
        assertEquals(android.media.MediaRecorder.AudioSource.MIC, MeasurementKnobs.micSource(prefs));

        assertTrue(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.MIC_SOURCE, "voice"), prefs));
        assertEquals(android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION, MeasurementKnobs.micSource(prefs));

        assertFalse(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.MIC_SOURCE, "camcorder"), prefs));
        assertEquals("voice", prefs.values.get(MeasurementKnobs.MIC_SOURCE));

        assertTrue(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.MIC_SOURCE, "default"), prefs));
        assertFalse(prefs.values.containsKey(MeasurementKnobs.MIC_SOURCE));
        assertEquals(android.media.MediaRecorder.AudioSource.MIC, MeasurementKnobs.micSource(prefs));
    }

    @Test
    public void booleanKnobsKeepTheirOwnDefaults() {
        // A boolean extra of the wrong type falls back: AAudio to true, async decode to false
        FakePrefs prefs = new FakePrefs();
        MeasurementKnobs.store(new MapExtras()
                .with(MeasurementKnobs.AAUDIO, "yes")
                .with(MeasurementKnobs.ASYNC_DECODE, "yes"), prefs);
        assertEquals(Boolean.TRUE, prefs.values.get(MeasurementKnobs.AAUDIO));
        assertEquals(Boolean.FALSE, prefs.values.get(MeasurementKnobs.ASYNC_DECODE));
        assertFalse(MeasurementKnobs.asyncDecode(prefs));

        MeasurementKnobs.store(new MapExtras()
                .with(MeasurementKnobs.AAUDIO, false)
                .with(MeasurementKnobs.ASYNC_DECODE, true), prefs);
        assertEquals(Boolean.FALSE, prefs.values.get(MeasurementKnobs.AAUDIO));
        assertTrue(MeasurementKnobs.asyncDecode(prefs));
    }

    @Test
    public void adpfHintsKnobStoresTheVisibleSetting() {
        FakePrefs prefs = new FakePrefs();
        assertTrue(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.ADPF_HINTS, true), prefs));
        assertEquals(Boolean.TRUE, prefs.values.get(com.clue.perf.DecoderHints.PREF));
        MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.ADPF_HINTS, "yes"), prefs);
        assertEquals("a wrong type turns it off", Boolean.FALSE, prefs.values.get(com.clue.perf.DecoderHints.PREF));
    }

    @Test
    public void dropEveryZeroIsStoredToTurnItOff() {
        FakePrefs prefs = new FakePrefs();
        MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.DROP_EVERY, 7), prefs);
        assertEquals(7, MeasurementKnobs.dropEvery(prefs));
        assertTrue(MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.DROP_EVERY, 0), prefs));
        assertEquals(0, MeasurementKnobs.dropEvery(prefs));
    }

    @Test
    public void streamExtrasIgnoreValuesTheSettingsScreenDoesNotOffer() {
        FakePrefs prefs = new FakePrefs();
        assertFalse(MeasurementKnobs.store(new MapExtras()
                .with(MeasurementKnobs.BITRATE_KBPS, 499)
                .with(MeasurementKnobs.VIDEO_FORMAT, "forceh264")
                .with(MeasurementKnobs.FPS, "75"), prefs));
        assertTrue(prefs.values.isEmpty());

        assertFalse(MeasurementKnobs.store(new MapExtras()
                .with(MeasurementKnobs.BITRATE_KBPS, com.clue.defaults.ClueDefaults.MAX_BITRATE_KBPS + 1), prefs));

        assertTrue(MeasurementKnobs.store(new MapExtras()
                .with(MeasurementKnobs.BITRATE_KBPS, 500)
                .with(MeasurementKnobs.VIDEO_FORMAT, "forceav1")
                .with(MeasurementKnobs.FPS, "165"), prefs));
        assertEquals(500, prefs.values.get(PreferenceConfiguration.BITRATE_PREF_STRING));
        assertEquals("forceav1", prefs.values.get(PreferenceConfiguration.VIDEO_FORMAT_PREF_STRING));
        assertEquals("165", prefs.values.get(PreferenceConfiguration.FPS_PREF_STRING));
    }

    @Test
    public void photonTestRunsOnce() {
        FakePrefs prefs = new FakePrefs();
        MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.PHOTON_TEST, 20), prefs);
        assertEquals(20, MeasurementKnobs.takePhotonTestPresses(prefs));
        assertEquals(0, MeasurementKnobs.takePhotonTestPresses(prefs));
    }

    @Test
    public void photonTestWithNoPressesStaysStored() {
        // A zero or negative request is never removed, the same as before the move
        FakePrefs prefs = new FakePrefs();
        MeasurementKnobs.store(new MapExtras().with(MeasurementKnobs.PHOTON_TEST, 0), prefs);
        int appliesBefore = prefs.applies;
        assertEquals(0, MeasurementKnobs.takePhotonTestPresses(prefs));
        assertTrue(prefs.values.containsKey(MeasurementKnobs.PHOTON_TEST));
        assertEquals(appliesBefore, prefs.applies);
    }
}
