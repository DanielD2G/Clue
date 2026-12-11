package com.limelight.nvstream.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NativeLibraryTest {
    @Test
    public void lastPlayedIsKeyedByUuidInMilliseconds() {
        String body = "{\"revision\":\"r\",\"games\":["
                + "{\"install_id\":\"C6F1A9A4-0000-4000-8000-000000000001\",\"app_id\":1,\"title\":\"A\",\"last_played\":1788025796},"
                + "{\"install_id\":\"b\",\"app_id\":2,\"title\":\"B\",\"last_played\":0},"
                + "{\"install_id\":\"c\",\"app_id\":3,\"title\":\"C\"},"
                + "{\"install_id\":\"d\",\"app_id\":4,\"title\":\"D\",\"last_played\":\"soon\"},"
                + "{\"app_id\":5,\"title\":\"E\",\"last_played\":1700000000}]}";
        NativeLibrary lib = NativeLibrary.parse(body);
        assertEquals(4, lib.size());
        assertEquals(1788025796000L, lib.get("c6f1a9a4-0000-4000-8000-000000000001").lastPlayedMs);
        assertEquals(1788025796000L, lib.get("C6F1A9A4-0000-4000-8000-000000000001").lastPlayedMs);
        assertEquals(0, lib.get("b").lastPlayedMs);
        assertEquals(0, lib.get("c").lastPlayedMs);
        assertEquals(0, lib.get("d").lastPlayedMs);
    }

    @Test
    public void storeInstalledAndCoverAreRead() {
        String body = "{\"revision\":\"r\",\"games\":["
                + "{\"install_id\":\"a\",\"app_id\":1,\"title\":\"Dota 2\",\"game_id\":\"steam:570\","
                + "\"store\":{\"source\":\"steam\",\"id\":\"570\",\"name\":\"Steam\"},\"installed\":true,\"running\":false,"
                + "\"artwork\":{\"cover\":\"/appasset?appid=1&AssetType=2&AssetIdx=0\",\"version\":\"a41c09e2\"}},"
                + "{\"install_id\":\"b\",\"app_id\":2,\"title\":\"Diablo IV\","
                + "\"store\":{\"source\":\"battlenet\",\"id\":\"fenris\",\"name\":\"Battle.net\"},\"installed\":false,"
                + "\"artwork\":{\"version\":\"\"}},"
                + "{\"install_id\":\"c\",\"app_id\":3,\"title\":\"Desktop\",\"store\":null,\"installed\":null,"
                + "\"artwork\":{\"cover\":\"https://elsewhere/x.png\",\"version\":\"1\"}}]}";
        NativeLibrary lib = NativeLibrary.parse(body);
        NativeLibrary.Game dota = lib.get("a");
        assertEquals("steam", dota.storeSource);
        assertEquals("Steam", dota.storeName);
        assertTrue(dota.installed);
        assertEquals("/appasset?appid=1&AssetType=2&AssetIdx=0", dota.coverPath);
        assertEquals("a41c09e2", dota.coverVersion);

        NativeLibrary.Game diablo = lib.get("b");
        assertEquals("Battle.net", diablo.storeName);
        assertFalse(diablo.installed);
        assertNull(diablo.coverPath);
        assertNull(diablo.coverVersion);

        // No store, unknown install state, and a cover off the host's origin is not followed
        NativeLibrary.Game desktop = lib.get("c");
        assertNull(desktop.storeName);
        assertNull(desktop.installed);
        assertNull(desktop.coverPath);
    }

    @Test
    public void equalLibrariesCompareEqual() {
        String a = "{\"games\":[{\"install_id\":\"a\",\"store\":{\"source\":\"steam\",\"name\":\"Steam\"},\"last_played\":5}]}";
        String b = "{\"games\":[{\"install_id\":\"a\",\"store\":{\"source\":\"steam\",\"name\":\"Steam\"},\"last_played\":6}]}";
        assertEquals(NativeLibrary.parse(a), NativeLibrary.parse(a));
        assertNotEquals(NativeLibrary.parse(a), NativeLibrary.parse(b));
    }

    @Test
    public void aBodyWithoutGamesIsNoLibrary() {
        assertNull(NativeLibrary.parse("{\"error\":{\"code\":\"not_found\"}}"));
        assertNull(NativeLibrary.parse("<root status_code=\"404\"/>"));
        assertEquals(0, NativeLibrary.parse("{\"revision\":\"r\",\"games\":[]}").size());
    }
}
