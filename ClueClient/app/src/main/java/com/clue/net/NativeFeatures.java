package com.clue.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * CLUE: what a PC's native API advertised ({@code GET /api/native/v1/capabilities}, Rubylight's
 * docs/native-api.md): the feature strings it lists and this device's permissions. Clue turns on a
 * host feature (the image clipboard, file transfer, shared folders) only when it is listed here,
 * never because of the host's name. A host without the native API (ClueHost, Sunshine, Apollo)
 * answers 404 and gets {@link #NONE}, so every check is false there.
 *
 * <p>The answer is remembered per PC for the life of the process. {@code HostUpdate.check} fills
 * it when the launcher asks a PC about updates, so a stream normally starts with it known and
 * asks nothing more.
 */
public final class NativeFeatures {
    /** The image clipboard: {@code type=png} on {@code /actions/clipboard}. */
    public static final String CLIPBOARD_IMAGE = "clipboard.image";
    /** Sending files to the PC's transfer folder: {@code POST /files}. */
    public static final String FILES_UPLOAD = "files.upload";
    /** Fetching files from the PC's transfer folder: {@code GET /files}. */
    public static final String FILES_DOWNLOAD = "files.download";
    /** Folders the PC shares: {@code /folders}. */
    public static final String FOLDERS = "folders";

    /** No native API, or an unreadable answer: nothing is advertised. */
    public static final NativeFeatures NONE = new NativeFeatures(Collections.emptySet(), false, false, false);

    private final Set<String> features;
    /** This device's Upload files bit. */
    public final boolean fileUpload;
    /** This device's Download files bit. */
    public final boolean fileDownload;
    /** This device holds a grant for at least one shared folder. */
    public final boolean sharedFolders;

    NativeFeatures(Set<String> features, boolean fileUpload, boolean fileDownload, boolean sharedFolders) {
        this.features = features;
        this.fileUpload = fileUpload;
        this.fileDownload = fileDownload;
        this.sharedFolders = sharedFolders;
    }

    /** Whether the host listed {@code feature}. */
    public boolean has(String feature) {
        return features.contains(feature);
    }

    /**
     * Parses a capabilities answer. Unknown feature strings are kept and ignored; a missing
     * permission is false, as the contract says for older hosts. {@link #NONE} for anything that
     * is not a capabilities object.
     */
    public static NativeFeatures parse(String json) {
        JsonObject root = object(json);
        if (root == null) {
            return NONE;
        }
        Set<String> features = new HashSet<>();
        JsonElement list = root.get("features");
        if (list != null && list.isJsonArray()) {
            for (JsonElement f : (JsonArray) list) {
                if (f.isJsonPrimitive() && f.getAsJsonPrimitive().isString()) {
                    features.add(f.getAsString());
                }
            }
        }
        JsonElement p = root.get("permissions");
        JsonObject perms = p != null && p.isJsonObject() ? p.getAsJsonObject() : new JsonObject();
        return new NativeFeatures(Collections.unmodifiableSet(features), isTrue(perms.get("file_upload")),
                isTrue(perms.get("file_download")), isTrue(perms.get("shared_folders")));
    }

    /**
     * What one {@code GET /capabilities} answer says: parsed for a 2xx, {@link #NONE} for a 404
     * (no native API), and null for anything else (a host that could not answer now; ask again
     * later).
     */
    public static NativeFeatures fromAnswer(int code, String body) {
        if (code >= 200 && code < 300) {
            return parse(body);
        }
        return code == 404 ? NONE : null;
    }

    // ---------- what each PC last said, for this process ----------

    private static final Map<String, NativeFeatures> KNOWN = new HashMap<>();

    /** Records what a PC advertised; null forgets it, so the next user action asks again. */
    public static synchronized void remember(String uuid, NativeFeatures features) {
        if (uuid == null) {
            return;
        }
        String key = uuid.toLowerCase(Locale.ROOT);
        if (features == null) {
            KNOWN.remove(key);
        } else {
            KNOWN.put(key, features);
        }
    }

    /** What the PC last advertised in this process, or null when it was never asked. */
    public static synchronized NativeFeatures known(String uuid) {
        return uuid == null ? null : KNOWN.get(uuid.toLowerCase(Locale.ROOT));
    }

    /** For tests. */
    static synchronized void forgetAll() {
        KNOWN.clear();
    }

    private static JsonObject object(String json) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            return root.isJsonObject() ? root.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean isTrue(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }
}
