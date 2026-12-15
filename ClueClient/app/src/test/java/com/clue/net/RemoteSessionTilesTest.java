package com.clue.net;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.nvstream.http.NvApp;

import org.junit.Test;

public class RemoteSessionTilesTest {

    private static NvApp app(String name, int id, String uuid) {
        NvApp app = new NvApp(name, id, false);
        app.setUuid(uuid);
        return app;
    }

    @Test
    public void everyControlIsATileByItsId() {
        // rust/core/session/src/remote.rs identify(): 2147483500 + N and 2147483600 + N for
        // N = 1..7, and 2147483510 + N for Resume, Terminate, Remote Monitor and Remote Input
        for (int n = 1; n <= 7; n++) {
            assertTrue("primary " + n, RemoteSessionTiles.isTileId(2147483500 + n));
            assertTrue("legacy " + n, RemoteSessionTiles.isTileId(2147483600 + n));
        }
        for (int n : new int[] {1, 4, 5, 6}) {
            assertTrue("secondary " + n, RemoteSessionTiles.isTileId(2147483510 + n));
        }
    }

    @Test
    public void idsAroundTheRangesAreApps() {
        for (int id : new int[] {0, 1, 73, 2147483500, 2147483508, 2147483510, 2147483512, 2147483513,
                2147483517, 2147483600, 2147483608, Integer.MAX_VALUE, -1, Integer.MIN_VALUE}) {
            assertFalse("id " + id, RemoteSessionTiles.isTileId(id));
        }
    }

    @Test
    public void theLaunchModesAreNotTiles() {
        for (int id : new int[] {LaunchModes.DESKTOP_ID, LaunchModes.SECOND_SCREEN_ID,
                LaunchModes.MIRROR_ID, LaunchModes.XBOX_ID}) {
            assertFalse("mode " + id, RemoteSessionTiles.isTileId(id));
        }
        for (String uuid : new String[] {LaunchModes.DESKTOP_UUID, LaunchModes.SECOND_SCREEN_UUID,
                LaunchModes.MIRROR_UUID, LaunchModes.XBOX_UUID}) {
            assertFalse("mode " + uuid, RemoteSessionTiles.isTileUuid(uuid));
        }
    }

    @Test
    public void everyControlIsATileByItsUuid() {
        for (int n = 1; n <= 7; n++) {
            assertTrue("uuid " + n, RemoteSessionTiles.isTileUuid("9a1c5a25-58fe-40e0-b9aa-7d3f0000000" + n));
        }
        assertTrue(RemoteSessionTiles.isTileUuid("9A1C5A25-58FE-40E0-B9AA-7D3F00000004"));
    }

    @Test
    public void otherUuidsAreApps() {
        for (String uuid : new String[] {null, "", "9a1c5a25-58fe-40e0-b9aa-7d3f00000000",
                "9a1c5a25-58fe-40e0-b9aa-7d3f00000008", "9a1c5a25-58fe-40e0-b9aa-7d3f0000000a",
                "9a1c5a25-58fe-40e0-b9aa-7d3f000000011", "9a1c5a25-58fe-40e0-b9aa-7d3f0000001",
                "8a1c5a25-58fe-40e0-b9aa-7d3f00000001", "3f2b8c1e-0d4a-4f6b-9c7e-1a2b3c4d5e6f"}) {
            assertFalse("uuid " + uuid, RemoteSessionTiles.isTileUuid(uuid));
        }
    }

    @Test
    public void theOtherDevicesRunningGameIsATileOnlyByItsUuid() {
        // Its app ID is derived from the game's (running_game_id), so it is outside the ranges
        assertTrue(RemoteSessionTiles.isTile(app("     Halo", 1073741897, "9a1c5a25-58fe-40e0-b9aa-7d3f00000007")));
        assertFalse(RemoteSessionTiles.isTile(app("Halo", 1073741897, "")));
    }

    @Test
    public void aTileIsRecognizedWithoutAUuidAndWhateverItsName() {
        // Classic clients' view: no UUID. And the name never decides.
        assertTrue(RemoteSessionTiles.isTile(app("Anything", 2147483504, "")));
        assertFalse(RemoteSessionTiles.isTile(app("Terminate", 12, "")));
        assertFalse(RemoteSessionTiles.isTile(app("Remote Monitor", 13, "3f2b8c1e-0d4a-4f6b-9c7e-1a2b3c4d5e6f")));
    }
}
