package com.clue.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class LauncherStoreTest {

    /** A SharedPreferences that keeps values in a map, as the device stores them. */
    private static final class FakePrefs implements SharedPreferences, SharedPreferences.Editor {
        final Map<String, Object> values = new HashMap<>();

        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String k, Set<String> d) { return values.containsKey(k) ? (Set<String>) values.get(k) : d; }
        @Override public String getString(String k, String d) { return values.containsKey(k) ? (String) values.get(k) : d; }
        @Override public Map<String, ?> getAll() { return values; }
        @Override public int getInt(String k, int d) { return d; }
        @Override public long getLong(String k, long d) { return d; }
        @Override public float getFloat(String k, float d) { return d; }
        @Override public boolean getBoolean(String k, boolean d) { return d; }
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
        @Override public boolean commit() { return true; }
        @Override public void apply() { }
    }

    private final FakePrefs launcher = new FakePrefs();
    private final FakePrefs hidden = new FakePrefs();
    private final LauncherStore store = new LauncherStore(launcher, hidden, "pc-uuid");

    private static Set<String> setOf(String... s) {
        return new HashSet<>(Arrays.asList(s));
    }

    // The stored format must stay what AppView wrote: these keys, in these two files
    @Test
    public void writesTheKeysAppViewUsed() {
        store.setFavourite("1:7", true);
        store.recordPlayed("1:7");
        store.rememberSearch("halo");
        store.saveHiddenAppIds(new HashSet<>(Arrays.asList(12, 30)));

        assertEquals(setOf("fav:pc-uuid", "recent:pc-uuid", "searches"), launcher.values.keySet());
        assertEquals(setOf("pc-uuid"), hidden.values.keySet());
        assertEquals(setOf("1:7"), launcher.values.get("fav:pc-uuid"));
        assertEquals("halo", launcher.values.get("searches"));
        assertEquals(setOf("12", "30"), hidden.values.get("pc-uuid"));
        assertTrue(((String) launcher.values.get("recent:pc-uuid")).matches("1:7=\\d+"));
    }

    // Values as an earlier build stored them read back the same
    @Test
    public void readsValuesInTheOldFormat() {
        launcher.values.put("fav:pc-uuid", setOf("1:7", "0:2147483620"));
        launcher.values.put("recent:pc-uuid", "1:7=1700000000000,bad,=5,1:9=oops,0:2147483620=1690000000000");
        launcher.values.put("searches", "halo\nforza");
        hidden.values.put("pc-uuid", setOf("12", "30"));

        assertEquals(setOf("1:7", "0:2147483620"), store.favourites());
        Map<String, Long> expected = new LinkedHashMap<>();
        expected.put("1:7", 1700000000000L);
        expected.put("0:2147483620", 1690000000000L);
        assertEquals(expected, store.history());
        assertEquals(Arrays.asList("1:7", "0:2147483620"), Arrays.asList(store.history().keySet().toArray()));
        assertEquals(Arrays.asList("halo", "forza"), store.recentSearches());
        assertEquals(new HashSet<>(Arrays.asList(12, 30)), store.hiddenAppIds());
    }

    @Test
    public void anotherPcSeesNothing() {
        store.setFavourite("1:7", true);
        store.saveHiddenAppIds(new HashSet<>(Arrays.asList(12)));
        LauncherStore other = new LauncherStore(launcher, hidden, "other-pc");
        assertTrue(other.favourites().isEmpty());
        assertTrue(other.history().isEmpty());
        assertTrue(other.hiddenAppIds().isEmpty());
    }

    @Test
    public void favouritesAddAndRemove() {
        store.setFavourite("1:7", true);
        store.setFavourite("1:9", true);
        store.setFavourite("1:7", false);
        assertEquals(setOf("1:9"), store.favourites());
    }

    @Test
    public void playingMovesAGameToTheFrontAndKeepsTwentyEntries() {
        StringBuilder old = new StringBuilder();
        for (int i = 0; i < 25; i++) {
            old.append(i > 0 ? "," : "").append("1:").append(i).append('=').append(1000 + i);
        }
        launcher.values.put("recent:pc-uuid", old.toString());

        store.recordPlayed("1:5");
        List<String> keys = Arrays.asList(store.history().keySet().toArray(new String[0]));
        assertEquals(2 * LauncherStore.RECENT_MAX, keys.size());
        assertEquals("1:5", keys.get(0));
        assertEquals("1:0", keys.get(1));
        assertEquals(1, keys.stream().filter("1:5"::equals).count());
    }

    @Test
    public void searchesAreTrimmedDeduplicatedAndCappedAtThree() {
        store.rememberSearch("  halo ");
        store.rememberSearch("forza");
        store.rememberSearch("   ");
        store.rememberSearch("doom");
        store.rememberSearch("halo");
        store.rememberSearch("celeste");
        assertEquals(Arrays.asList("celeste", "halo", "doom"), store.recentSearches());
        assertEquals("celeste\nhalo\ndoom", launcher.values.get("searches"));
    }
}
