package com.clue.menu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class CustomShortcutsStoreTest {

    /** Records what was written and whether it was applied. */
    private static final class FakeEditor implements SharedPreferences.Editor {
        final Map<String, Object> written = new HashMap<>();
        boolean applied;

        @Override public SharedPreferences.Editor putString(String key, String value) { written.put(key, value); return this; }
        @Override public SharedPreferences.Editor putStringSet(String key, Set<String> values) { written.put(key, values); return this; }
        @Override public SharedPreferences.Editor putInt(String key, int value) { written.put(key, value); return this; }
        @Override public SharedPreferences.Editor putLong(String key, long value) { written.put(key, value); return this; }
        @Override public SharedPreferences.Editor putFloat(String key, float value) { written.put(key, value); return this; }
        @Override public SharedPreferences.Editor putBoolean(String key, boolean value) { written.put(key, value); return this; }
        @Override public SharedPreferences.Editor remove(String key) { written.remove(key); return this; }
        @Override public SharedPreferences.Editor clear() { written.clear(); return this; }
        @Override public boolean commit() { applied = true; return true; }
        @Override public void apply() { applied = true; }
    }

    @Test
    public void storesTheFileUnderTheGameMenuKey() {
        FakeEditor editor = new FakeEditor();
        String json = "{\"data\":[{\"id\":\"1\",\"name\":\"F5\",\"keys\":[\"0x74\"]}]}";
        CustomShortcuts.store(editor, json);
        assertEquals(1, editor.written.size());
        assertEquals(json, editor.written.get(GameMenu.KEY_NAME));
        assertTrue(editor.applied);
    }
}
