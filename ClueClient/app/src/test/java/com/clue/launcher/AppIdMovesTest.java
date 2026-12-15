package com.clue.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.clue.testing.FakePrefs;
import com.limelight.nvstream.http.NvApp;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

public class AppIdMovesTest {
    private static final String HALO = "3f2b8c1e-0d4a-4f6b-9c7e-1a2b3c4d5e6f";
    private static final String DOOM = "a1b2c3d4-0000-4000-8000-000000000001";

    private final FakePrefs launcher = new FakePrefs();
    private final FakePrefs hidden = new FakePrefs();
    private final LauncherStore store = new LauncherStore(launcher, hidden, "pc");

    private static NvApp app(String name, int id, String uuid) {
        NvApp app = new NvApp(name, id, false);
        if (uuid != null) {
            app.setUuid(uuid);
        }
        return app;
    }

    private static Map<Integer, Integer> map(int... pairs) {
        Map<Integer, Integer> m = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put(pairs[i], pairs[i + 1]);
        }
        return m;
    }

    /** Runs what AppView does with each app list and returns the moves it made. */
    private Map<Integer, Integer> receive(NvApp... apps) {
        List<NvApp> list = Arrays.asList(apps);
        Map<String, Integer> known = AppIdMoves.known(launcher, "pc");
        Map<Integer, Integer> moves = AppIdMoves.moves(known, list);
        store.moveApps(moves);
        AppIdMoves.remember(launcher, "pc", known, list);
        return moves;
    }

    @Test
    public void aRenumberedGameKeepsItsHiddenMarkFavouriteAndHistory() {
        receive(app("Halo", 100, HALO), app("Doom", 200, DOOM));
        store.saveHiddenAppIds(new HashSet<>(Collections.singletonList(100)));
        store.setFavourite("1:100", true);
        store.recordPlayed("1:200");
        store.recordPlayed("1:100");

        // A new cover on the PC: Rubylight's CRC32 id changes, the UUID does not
        assertEquals(map(100, 777), receive(app("Halo", 777, HALO), app("Doom", 200, DOOM)));

        assertEquals(new HashSet<>(Collections.singletonList(777)), store.hiddenAppIds());
        assertEquals(new HashSet<>(Collections.singletonList("1:777")), store.favourites());
        assertEquals(Arrays.asList("1:777", "1:200"), new java.util.ArrayList<>(store.history().keySet()));
    }

    @Test
    public void theFirstListOnlyRecordsTheIds() {
        store.setFavourite("1:100", true);
        assertTrue(receive(app("Halo", 100, HALO)).isEmpty());
        assertEquals(new HashSet<>(Collections.singletonList("1:100")), store.favourites());
        assertEquals(Integer.valueOf(100), AppIdMoves.known(launcher, "pc").get(HALO));
    }

    @Test
    public void appsWithoutUuidsAreNeverMovedOrRemembered() {
        // ClueHost's classic list, Sunshine: no UUIDs, so nothing changes
        receive(app("Halo", 100, null), app("Doom", 200, ""));
        assertTrue(receive(app("Halo", 101, null), app("Doom", 201, "")).isEmpty());
        assertFalse(launcher.values.containsKey("appids:pc"));
    }

    @Test
    public void anOldIdThatAnotherAppNowHasIsNotTaken() {
        receive(app("Halo", 100, HALO), app("Doom", 200, DOOM));
        // Two games swapped ids: each id still belongs to an app in the list
        assertTrue(receive(app("Halo", 200, HALO), app("Doom", 100, DOOM)).isEmpty());
    }

    @Test
    public void aGameThatLeavesAndComesBackStillFindsItsState() {
        receive(app("Halo", 100, HALO));
        store.setFavourite("1:100", true);
        receive(app("Doom", 200, DOOM));
        assertEquals(map(100, 300), receive(app("Halo 2", 300, HALO), app("Doom", 200, DOOM)));
        assertEquals(new HashSet<>(Collections.singletonList("1:300")), store.favourites());
    }

    @Test
    public void uuidsCompareWithoutCase() {
        receive(app("Halo", 100, HALO.toUpperCase()));
        assertEquals(map(100, 300), receive(app("Halo 2", 300, HALO)));
    }

    @Test
    public void whatTheNewIdAlreadyHasWins() {
        receive(app("Halo", 100, HALO));
        store.recordPlayed("1:100");
        store.recordPlayed("1:300");
        receive(app("Halo 2", 300, HALO));
        assertEquals(2, store.history().size());
        assertTrue(store.history().containsKey("1:300"));
    }
}
