package com.clue.net;

import com.limelight.grid.assets.CachedAppAssetLoader;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CLUE: the covers a host's native library names (Rubylight), for the asset loaders. An app with
 * one is fetched from its cover path instead of /appasset, and cached under a name that carries
 * the cover's version: a new cover replaces the old one, and the /appasset placeholder cached
 * before the library arrived is not used. Apps of other hosts are not here and load as upstream.
 */
public final class NativeCovers {
    private static final class Cover {
        final String path;
        final String version;

        Cover(String path, String version) {
            this.path = path;
            this.version = version;
        }
    }

    // Written on the UI thread when a library arrives, read by the loaders' threads
    private static final ConcurrentHashMap<String, Cover> covers = new ConcurrentHashMap<>();

    private NativeCovers() {
    }

    private static String key(String computerUuid, String appUuid) {
        return computerUuid + "/" + (appUuid == null ? "" : appUuid.toLowerCase(Locale.ROOT));
    }

    /**
     * Records the covers of a host's library. Returns true when any app's cover changed, so its
     * views should bind their art again.
     */
    public static boolean update(String computerUuid, java.util.Collection<String> appUuids, NativeLibrary library) {
        boolean changed = false;
        for (String uuid : appUuids) {
            NativeLibrary.Game g = library.get(uuid);
            String k = key(computerUuid, uuid);
            Cover old = covers.get(k);
            if (g != null && g.coverPath != null && g.coverVersion != null) {
                if (old == null || !old.path.equals(g.coverPath) || !old.version.equals(g.coverVersion)) {
                    covers.put(k, new Cover(g.coverPath, g.coverVersion));
                    changed = true;
                }
            } else if (old != null) {
                covers.remove(k);
                changed = true;
            }
        }
        return changed;
    }

    /** The cover path for this app, or null to use /appasset. */
    public static String path(CachedAppAssetLoader.LoaderTuple tuple) {
        Cover c = covers.get(key(tuple.computer.uuid, tuple.app.getUuid()));
        return c == null ? null : c.path;
    }

    /**
     * The cache name of this app's art: upstream's "appId" for /appasset, "appId-n" plus the
     * cover's version (letters and digits only) for a native cover.
     */
    public static String cacheName(CachedAppAssetLoader.LoaderTuple tuple) {
        Cover c = covers.get(key(tuple.computer.uuid, tuple.app.getUuid()));
        if (c == null) {
            return String.valueOf(tuple.app.getAppId());
        }
        StringBuilder b = new StringBuilder().append(tuple.app.getAppId()).append("-n");
        for (int i = 0; i < c.version.length() && i < 32; i++) {
            char ch = c.version.charAt(i);
            if ((ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) {
                b.append(ch);
            }
        }
        return b.toString();
    }
}
