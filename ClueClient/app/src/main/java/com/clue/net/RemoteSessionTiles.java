package com.clue.net;

import com.limelight.nvstream.http.NvApp;

/**
 * The remote-session entries a host mixes into its app list for clients that only know how to
 * launch apps: "Remote Monitor", "Remote Input", "Disconnect Monitor", "Disconnect Input" and,
 * while another device plays, that device's game, "Resume" and "Terminate". Launching one is a
 * command to the host (Terminate ends the other device's game), not a game, so the launcher never
 * lists them.
 *
 * <p>Rubylight ({@code rust/core/session/src/remote.rs}, {@code identify}) and ClueHost/Vibepollo
 * ({@code src/remote_session.h}) use the same identities: a UUID that ends in the control's number
 * (1 to 7), and an app ID in one of three fixed ranges. The other device's running game keeps a
 * derived app ID, so only its UUID marks it. Entries are recognized by UUID or ID, never by name.
 */
public final class RemoteSessionTiles {
    // 9a1c5a25-58fe-40e0-b9aa-7d3f0000000N, N = 1 (Resume), 2 (Disconnect Monitor),
    // 3 (Disconnect Input), 4 (Terminate), 5 (Remote Monitor), 6 (Remote Input), 7 (running game)
    private static final String UUID_PREFIX = "9a1c5a25-58fe-40e0-b9aa-7d3f0000000";
    private static final int FIRST_CONTROL = 1, LAST_CONTROL = 7;

    private static final int PRIMARY_BASE = 2147483500;   // the device's own entries
    private static final int SECONDARY_BASE = 2147483510; // while another device plays
    private static final int LEGACY_BASE = 2147483600;    // older hosts

    private RemoteSessionTiles() {}

    /** Whether the host's app list entry is a remote-session entry rather than an app. */
    public static boolean isTile(NvApp app) {
        return isTileId(app.getAppId()) || isTileUuid(app.getUuid());
    }

    public static boolean isTileId(int appId) {
        return isControl(appId - PRIMARY_BASE) || isControl(appId - LEGACY_BASE)
                || isSecondaryControl(appId - SECONDARY_BASE);
    }

    public static boolean isTileUuid(String uuid) {
        if (uuid == null || uuid.length() != UUID_PREFIX.length() + 1
                || !uuid.regionMatches(true, 0, UUID_PREFIX, 0, UUID_PREFIX.length())) {
            return false;
        }
        return isControl(uuid.charAt(uuid.length() - 1) - '0');
    }

    private static boolean isControl(int number) {
        return number >= FIRST_CONTROL && number <= LAST_CONTROL;
    }

    // Only Resume, Terminate, Remote Monitor and Remote Input have a second ID
    private static boolean isSecondaryControl(int number) {
        return number == 1 || number == 4 || number == 5 || number == 6;
    }
}
