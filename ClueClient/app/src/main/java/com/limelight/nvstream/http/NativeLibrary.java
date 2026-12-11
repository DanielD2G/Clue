package com.limelight.nvstream.http;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * CLUE: what Rubylight's native library (GET /api/native/v1/library) says about each app beyond
 * the classic app list: its store, whether it is installed, its own cover and when it was last
 * played. Keyed by the app's UUID in lower case (the entry's "install_id"). Hosts without the
 * native API (ClueHost, Sunshine, Apollo) have none, and the launcher falls back to /applist and
 * /appasset.
 */
public final class NativeLibrary {
    /** One app's entry. Fields the host left out are null (0 for lastPlayedMs). */
    public static final class Game {
        /** The store's key ("steam", "battlenet", "microsoft"...), or null for an app added by hand. */
        public final String storeSource;
        /** The store's name to show ("Steam", "Battle.net"...), or null. */
        public final String storeName;
        /** From the host's last launcher scan; null for an app added by hand or before a scan. */
        public final Boolean installed;
        /** The cover's path on the host's HTTPS origin, or null when the app has none of its own. */
        public final String coverPath;
        /** Changes when the cover's file changes; null when there is no cover. */
        public final String coverVersion;
        /** When its store says it was last played, in ms since the epoch; 0 when unknown or never. */
        public final long lastPlayedMs;

        Game(String storeSource, String storeName, Boolean installed, String coverPath, String coverVersion,
             long lastPlayedMs) {
            this.storeSource = storeSource;
            this.storeName = storeName;
            this.installed = installed;
            this.coverPath = coverPath;
            this.coverVersion = coverVersion;
            this.lastPlayedMs = lastPlayedMs;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Game)) {
                return false;
            }
            Game g = (Game) o;
            return lastPlayedMs == g.lastPlayedMs && Objects.equals(storeSource, g.storeSource)
                    && Objects.equals(storeName, g.storeName) && Objects.equals(installed, g.installed)
                    && Objects.equals(coverPath, g.coverPath) && Objects.equals(coverVersion, g.coverVersion);
        }

        @Override
        public int hashCode() {
            return Objects.hash(storeSource, storeName, installed, coverPath, coverVersion, lastPlayedMs);
        }
    }

    public static final NativeLibrary EMPTY = new NativeLibrary(Collections.emptyMap());

    private final Map<String, Game> games;

    private NativeLibrary(Map<String, Game> games) {
        this.games = games;
    }

    /** The entry of the app with this UUID (any case), or null. */
    public Game get(String uuid) {
        return uuid == null ? null : games.get(uuid.toLowerCase(Locale.ROOT));
    }

    public int size() {
        return games.size();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NativeLibrary && games.equals(((NativeLibrary) o).games);
    }

    @Override
    public int hashCode() {
        return games.hashCode();
    }

    /**
     * Parses a library response. Null when the body is not one (no "games" array, as a host
     * without the native API answers); entries without an install_id are skipped, and malformed
     * fields read as absent.
     */
    public static NativeLibrary parse(String json) {
        Map<String, Game> out = new HashMap<>();
        try {
            com.google.gson.JsonElement root = com.google.gson.JsonParser.parseString(json);
            com.google.gson.JsonElement list = root.isJsonObject() ? root.getAsJsonObject().get("games") : null;
            if (list == null || !list.isJsonArray()) {
                return null;
            }
            for (com.google.gson.JsonElement e : list.getAsJsonArray()) {
                if (!e.isJsonObject()) {
                    continue;
                }
                com.google.gson.JsonObject game = e.getAsJsonObject();
                String uuid = string(game, "install_id");
                if (uuid == null || uuid.isEmpty()) {
                    continue;
                }
                com.google.gson.JsonObject store = object(game, "store");
                com.google.gson.JsonObject art = object(game, "artwork");
                com.google.gson.JsonElement installed = game.get("installed");
                com.google.gson.JsonElement played = game.get("last_played");
                String cover = art != null ? string(art, "cover") : null;
                String version = art != null ? string(art, "version") : null;
                // Seconds since the epoch; 0 means never played, absent or malformed means unknown
                long seconds = played != null && played.isJsonPrimitive() && played.getAsJsonPrimitive().isNumber()
                        ? played.getAsLong() : 0;
                out.put(uuid.toLowerCase(Locale.ROOT), new Game(
                        store != null ? string(store, "source") : null,
                        store != null ? string(store, "name") : null,
                        installed != null && installed.isJsonPrimitive() && installed.getAsJsonPrimitive().isBoolean()
                                ? installed.getAsBoolean() : null,
                        cover != null && cover.startsWith("/") ? cover : null,
                        cover != null && version != null && !version.isEmpty() ? version : null,
                        Math.max(0, seconds) * 1000L));
            }
        } catch (RuntimeException e) {
            return null;
        }
        return new NativeLibrary(out);
    }

    private static String string(com.google.gson.JsonObject o, String key) {
        com.google.gson.JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static com.google.gson.JsonObject object(com.google.gson.JsonObject o, String key) {
        com.google.gson.JsonElement e = o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }
}
