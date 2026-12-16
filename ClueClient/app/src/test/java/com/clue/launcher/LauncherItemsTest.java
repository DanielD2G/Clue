package com.clue.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.clue.net.LaunchModes;
import com.clue.net.NativeLibrary;
import com.limelight.R;
import com.limelight.nvstream.http.NvApp;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LauncherItemsTest {

    private static NvApp app(String name, int id) {
        return new NvApp(name, id, false);
    }

    private static LauncherHome.Item played(int id, long when, boolean hidden) {
        LauncherHome.Item it = new LauncherHome.Item(LauncherHome.KIND_APP, id, null, "g" + id);
        it.lastPlayed = when;
        it.hidden = hidden;
        return it;
    }

    @Test
    public void splitTakesTheFourModesOutAndKeepsTheAppOrder() {
        NvApp desktop = app("Desktop", LaunchModes.DESKTOP_ID);
        NvApp second = app("Second screen", LaunchModes.SECOND_SCREEN_ID);
        NvApp mirror = app("Mirror", LaunchModes.MIRROR_ID);
        NvApp xbox = app("Xbox mode", LaunchModes.XBOX_ID);
        NvApp a = app("A", 1), b = app("B", 2), c = app("C", 3);

        LauncherItems.Modes m = LauncherItems.split(Arrays.asList(a, mirror, b, desktop, xbox, c, second));
        assertSame(desktop, m.desktop);
        assertSame(second, m.secondScreen);
        assertSame(mirror, m.mirror);
        assertSame(xbox, m.xbox);
        assertEquals(Arrays.asList(a, b, c), m.apps);
    }

    @Test
    public void splitDropsTheRemoteSessionEntries() {
        // What Rubylight lists while another device plays "Halo": that game, Resume and Terminate
        // in front, Remote Input and Remote Monitor at the end
        NvApp running = app("     Halo", 1073741897);
        running.setUuid("9a1c5a25-58fe-40e0-b9aa-7d3f00000007");
        NvApp resume = app("  Resume", 2147483511);
        resume.setUuid("9a1c5a25-58fe-40e0-b9aa-7d3f00000001");
        NvApp terminate = app(" Terminate", 2147483514);
        terminate.setUuid("9a1c5a25-58fe-40e0-b9aa-7d3f00000004");
        NvApp input = app("   Remote Input", 2147483516);
        input.setUuid("9a1c5a25-58fe-40e0-b9aa-7d3f00000006");
        NvApp monitor = app("    Remote Monitor", 2147483515);
        monitor.setUuid("9a1c5a25-58fe-40e0-b9aa-7d3f00000005");
        NvApp desktop = app("Desktop", LaunchModes.DESKTOP_ID);
        NvApp halo = app("Halo", 73), b = app("B", 2);

        LauncherItems.Modes m = LauncherItems.split(
                Arrays.asList(running, resume, terminate, halo, desktop, b, input, monitor));
        assertSame(desktop, m.desktop);
        assertEquals(Arrays.asList(halo, b), m.apps);
    }

    @Test
    public void splitFindsAModeMarkedByUuid() {
        // Rubylight lists a mode as an app of its own whose UUID is the mode's reserved one
        NvApp desktop = app("Desktop", 1511956749);
        desktop.setUuid("7FFFFFE4-0000-4000-8000-00000000C1E0");
        LauncherItems.Modes m = LauncherItems.split(Arrays.asList(desktop, app("A", 1)));
        assertSame(desktop, m.desktop);
        assertEquals(1, m.apps.size());
    }

    @Test
    public void splitWithoutModesLeavesThemNull() {
        LauncherItems.Modes m = LauncherItems.split(Collections.singletonList(app("A", 1)));
        assertNull(m.desktop);
        assertNull(m.secondScreen);
        assertNull(m.mirror);
        assertNull(m.xbox);
    }

    @Test
    public void modeCardsComeInTheFixedOrderWithTheirStyles() {
        NvApp desktop = app("Desktop", LaunchModes.DESKTOP_ID);
        NvApp second = app("Second screen", LaunchModes.SECOND_SCREEN_ID);
        NvApp mirror = app("Mirror", LaunchModes.MIRROR_ID);
        NvApp xbox = app("Xbox mode", LaunchModes.XBOX_ID);

        List<LauncherHome.Item> cards = LauncherItems.modes(desktop, xbox, null, second, mirror,
                LaunchModes.XBOX_ID, res -> "s" + res);
        assertEquals(4, cards.size());
        assertSame(desktop, cards.get(0).payload);
        assertSame(xbox, cards.get(1).payload);
        assertSame(second, cards.get(2).payload);
        assertSame(mirror, cards.get(3).payload);

        LauncherHome.Item d = cards.get(0);
        assertEquals(LauncherHome.KIND_MODE, d.kind);
        assertEquals(LaunchModes.DESKTOP_ID, d.id);
        assertEquals("s" + R.string.clue_mode_desktop, d.name);
        assertEquals("s" + R.string.clue_mode_desktop_line, d.line);
        assertEquals(LauncherHome.STYLE_DESKTOP, d.style);
        assertEquals(R.drawable.clue_ic_monitor, d.icon);
        assertFalse(d.running);

        assertEquals(LauncherHome.STYLE_XBOX, cards.get(1).style);
        assertTrue(cards.get(1).running);
        assertEquals(LauncherHome.STYLE_SECONDARY, cards.get(2).style);
        assertEquals(R.drawable.clue_ic_second, cards.get(2).icon);
        assertEquals(LauncherHome.STYLE_SECONDARY, cards.get(3).style);
        assertEquals(R.drawable.clue_ic_mirror, cards.get(3).icon);
    }

    @Test
    public void steamBigPictureIsAModeCardAfterXboxMode() {
        NvApp desktop = app("Desktop", LaunchModes.DESKTOP_ID);
        NvApp xbox = app("Xbox mode", LaunchModes.XBOX_ID);
        NvApp bigPicture = app("Steam Big Picture", 1880399436);
        NvApp game = app("Game", 5);

        LauncherItems.Modes m = LauncherItems.split(Arrays.asList(desktop, bigPicture, game, xbox));
        assertSame(bigPicture, m.bigPicture);
        assertEquals(Collections.singletonList(game), m.apps);

        List<LauncherHome.Item> cards = LauncherItems.modes(m.desktop, m.xbox, m.bigPicture, null, null,
                1880399436, res -> "s" + res);
        assertEquals(3, cards.size());
        assertSame(bigPicture, cards.get(2).payload);
        LauncherHome.Item bp = cards.get(2);
        assertEquals(LauncherHome.KIND_MODE, bp.kind);
        assertEquals(1880399436, bp.id); // the host's own ID is what gets launched
        assertEquals("s" + R.string.clue_mode_big_picture, bp.name);
        assertEquals("s" + R.string.clue_mode_big_picture_line, bp.line);
        assertEquals(LauncherHome.STYLE_SECONDARY, bp.style);
        assertEquals(R.drawable.clue_ic_steam, bp.icon);
        assertTrue(bp.running);
    }

    @Test
    public void missingModesGetNoCard() {
        NvApp mirror = app("Mirror", LaunchModes.MIRROR_ID);
        List<LauncherHome.Item> cards = LauncherItems.modes(null, null, null, null, mirror, 0, res -> "");
        assertEquals(1, cards.size());
        assertSame(mirror, cards.get(0).payload);
    }

    @Test
    public void libraryItemTakesTheHostsStoreAndTheLaterLastPlayed() {
        NativeLibrary lib = NativeLibrary.parse("{\"revision\":\"r\",\"games\":["
                + "{\"install_id\":\"u1\",\"app_id\":1,\"title\":\"Forza\",\"last_played\":1700000000,"
                + "\"store\":{\"source\":\"microsoft\",\"id\":\"x\",\"name\":\"Microsoft Store and Xbox\"},\"installed\":true,"
                + "\"artwork\":{\"cover\":\"/appasset?appid=1&AssetType=2&AssetIdx=0\",\"version\":\"v1\"}},"
                + "{\"install_id\":\"u2\",\"app_id\":2,\"title\":\"Dota 2\",\"last_played\":1600000000,"
                + "\"store\":{\"source\":\"steam\",\"id\":\"570\",\"name\":\"Steam\"},\"installed\":false}]}");
        Object payload = new Object();
        Map<String, Long> played = new HashMap<>();
        played.put("1:2", 1650000000000L);
        played.put("1:1", 1500000000000L);

        LauncherHome.Item forza = LauncherItems.libraryItem(app("Forza", 1), payload, true, false, lib.get("u1"), played);
        assertEquals(LauncherHome.KIND_APP, forza.kind);
        assertSame(payload, forza.payload);
        assertEquals("Forza", forza.name);
        assertTrue(forza.running);
        assertFalse(forza.hidden);
        assertEquals("Xbox", forza.store);
        assertEquals(Boolean.TRUE, forza.installed);
        assertEquals("v1", forza.art);
        assertEquals(1700000000000L, forza.lastPlayed);

        LauncherHome.Item dota = LauncherItems.libraryItem(app("Dota 2", 2), payload, false, true, lib.get("u2"), played);
        assertEquals("Steam", dota.store);
        assertEquals(Boolean.FALSE, dota.installed);
        assertTrue(dota.hidden);
        assertEquals(1650000000000L, dota.lastPlayed);
    }

    @Test
    public void libraryItemWithoutTheHostLibraryUsesOnlyLocalHistory() {
        Map<String, Long> played = new HashMap<>();
        played.put("1:7", 42L);
        LauncherHome.Item it = LauncherItems.libraryItem(app("Game", 7), null, false, false, null, played);
        assertNull(it.store);
        assertNull(it.installed);
        assertNull(it.art);
        assertEquals(42L, it.lastPlayed);
        assertEquals(0L, LauncherItems.libraryItem(app("Other", 8), null, false, false, null, played).lastPlayed);
    }

    @Test
    public void continueShelfIsNewestFirstWithoutHiddenOrUnplayedGames() {
        List<LauncherHome.Item> library = Arrays.asList(
                played(1, 100, false), played(2, 0, false), played(3, 300, true), played(4, 200, false));
        List<LauncherHome.Item> shelf = LauncherItems.continueShelf(library);
        assertEquals(2, shelf.size());
        assertEquals(4, shelf.get(0).id);
        assertEquals(1, shelf.get(1).id);
    }

    @Test
    public void continueShelfKeepsTheTenNewest() {
        List<LauncherHome.Item> library = new ArrayList<>();
        for (int i = 1; i <= 15; i++) {
            library.add(played(i, i * 10L, false));
        }
        List<LauncherHome.Item> shelf = LauncherItems.continueShelf(library);
        assertEquals(LauncherStore.RECENT_MAX, shelf.size());
        assertEquals(15, shelf.get(0).id);
        assertEquals(6, shelf.get(9).id);
    }
}
