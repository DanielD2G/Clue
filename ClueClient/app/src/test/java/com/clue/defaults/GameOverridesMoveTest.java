package com.clue.defaults;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.clue.testing.FakePrefs;

import org.junit.Test;

import java.util.Collections;

public class GameOverridesMoveTest {
    private final FakePrefs prefs = new FakePrefs();

    @Test
    public void theOverridesFollowTheNewId() {
        prefs.putInt("pc/100.w", 2560).putInt("pc/100.h", 1600).putInt("pc/100.fps", 120)
                .putInt("pc/100.kbps", 80000).putBoolean("pc/100.quit", true);
        prefs.putInt("pc/1000.kbps", 5000); // another game whose id starts the same
        prefs.putInt("other/100.kbps", 9000); // the same id on another PC

        GameOverrides.moveApps(prefs, "pc", Collections.singletonMap(100, 777));

        assertEquals(2560, prefs.getInt("pc/777.w", 0));
        assertEquals(1600, prefs.getInt("pc/777.h", 0));
        assertEquals(120, prefs.getInt("pc/777.fps", 0));
        assertEquals(80000, prefs.getInt("pc/777.kbps", 0));
        assertTrue(prefs.getBoolean("pc/777.quit", false));
        assertFalse(prefs.contains("pc/100.w"));
        assertFalse(prefs.contains("pc/100.quit"));
        assertEquals(5000, prefs.getInt("pc/1000.kbps", 0));
        assertEquals(9000, prefs.getInt("other/100.kbps", 0));
    }

    @Test
    public void theDisplayChoiceFollowsTheNewId() {
        prefs.putString("pc/100.display", "extended").putInt("pc/100.scale", 150);

        GameOverrides.moveApps(prefs, "pc", Collections.singletonMap(100, 777));

        assertEquals("extended", prefs.getString("pc/777.display", null));
        assertEquals(150, prefs.getInt("pc/777.scale", 0));
        assertFalse(prefs.contains("pc/100.display"));
        assertFalse(prefs.contains("pc/100.scale"));
    }

    @Test
    public void aNewIdWithOverridesOfItsOwnKeepsThem() {
        prefs.putInt("pc/100.kbps", 80000);
        prefs.putInt("pc/777.fps", 60);

        GameOverrides.moveApps(prefs, "pc", Collections.singletonMap(100, 777));

        assertEquals(60, prefs.getInt("pc/777.fps", 0));
        assertFalse(prefs.contains("pc/777.kbps"));
        assertFalse(prefs.contains("pc/100.kbps"));
    }
}
