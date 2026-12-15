package com.clue.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * CLUE: the folders a PC shares with this device, as Rubylight's native API documents them
 * (docs/native-api.md, "Shared folders"; served by rust/host/web/src/native_api/folders.rs). Used
 * only where the host lists {@link NativeFeatures#FOLDERS}. Read only here: browsing and
 * downloading; uploading into a {@code write} grant ({@code PUT /folders/{id}/content}) is not
 * offered.
 *
 * <ul>
 *   <li>{@code GET /api/native/v1/folders}: the folders this device holds a grant for;</li>
 *   <li>{@code GET /folders/{id}/entries?path=}: one level, folders first, then plain files;</li>
 *   <li>{@code GET /folders/{id}/content?path=}: a file's bytes, sent as {@code /files/content}
 *       sends them (exact {@code Content-Length}, ended early if the file changes).</li>
 * </ul>
 *
 * {@code path} is names below the folder separated by {@code /}, empty for the folder itself.
 */
public final class HostFolders {
    private HostFolders() {
    }

    /** A folder the PC shares with this device. */
    public static final class Folder {
        public final String id;
        public final String name;
        /** {@code read}, {@code write}, or what a newer host says. */
        public final String access;

        Folder(String id, String name, String access) {
            this.id = id;
            this.name = name;
            this.access = access;
        }
    }

    /** One entry of a folder level. */
    public static final class Entry {
        public final String name;
        public final boolean dir;
        public final long size;
        public final long modifiedMs;

        Entry(String name, boolean dir, long size, long modifiedMs) {
            this.name = name;
            this.dir = dir;
            this.size = size;
            this.modifiedMs = modifiedMs;
        }
    }

    // ---------- parsing ----------

    /** Parses a {@code GET /folders} answer, in the host's order; null when it is not one. */
    public static List<Folder> parseFolders(String json) {
        JsonObject o = object(json);
        if (o == null) {
            return null;
        }
        List<Folder> out = new ArrayList<>();
        JsonElement list = o.get("folders");
        if (list != null && list.isJsonArray()) {
            for (JsonElement e : (JsonArray) list) {
                if (!e.isJsonObject()) {
                    continue;
                }
                JsonObject f = e.getAsJsonObject();
                String id = string(f, "id");
                if (id == null || id.isEmpty()) {
                    continue;
                }
                String name = string(f, "name");
                out.add(new Folder(id, name != null && !name.isEmpty() ? name : id, string(f, "access")));
            }
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * Parses a {@code GET /entries} answer: folders first, then files, each in the host's order.
     * Entries of an unknown kind are left out. Null when it is not one.
     */
    public static List<Entry> parseEntries(String json) {
        JsonObject o = object(json);
        if (o == null) {
            return null;
        }
        List<Entry> dirs = new ArrayList<>(), files = new ArrayList<>();
        JsonElement list = o.get("entries");
        if (list != null && list.isJsonArray()) {
            for (JsonElement e : (JsonArray) list) {
                if (!e.isJsonObject()) {
                    continue;
                }
                JsonObject f = e.getAsJsonObject();
                String name = string(f, "name");
                String kind = string(f, "kind");
                if (name == null || name.isEmpty() || name.contains("/") || name.equals(".") || name.equals("..")) {
                    continue;
                }
                if ("dir".equals(kind)) {
                    dirs.add(new Entry(name, true, 0, number(f, "modified_unix_ms")));
                } else if ("file".equals(kind)) {
                    files.add(new Entry(name, false, number(f, "size"), number(f, "modified_unix_ms")));
                }
            }
        }
        dirs.addAll(files);
        return Collections.unmodifiableList(dirs);
    }

    /** {@code name} inside {@code path}. */
    public static String child(String path, String name) {
        return path == null || path.isEmpty() ? name : path + "/" + name;
    }

    /** The level above {@code path}; empty at the folder itself. */
    public static String parent(String path) {
        int slash = path == null ? -1 : path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    // ---------- requests ----------

    private static HttpUrl url(PairedHttps http, String id, String what, String path) {
        HttpUrl.Builder b = http.url("api/native/v1/folders").addPathSegment(id).addPathSegment(what);
        if (path != null && !path.isEmpty()) {
            b.addQueryParameter("path", path);
        }
        return http.withIds(b);
    }

    /** {@code GET /folders}. */
    public static HostFiles.Outcome<List<Folder>> list(PairedHttps http) {
        return json(http, http.withIds(http.url("api/native/v1/folders")), true);
    }

    /** {@code GET /folders/{id}/entries?path=}. */
    public static HostFiles.Outcome<List<Entry>> entries(PairedHttps http, String id, String path) {
        return json(http, url(http, id, "entries", path), false);
    }

    @SuppressWarnings("unchecked")
    private static <T> HostFiles.Outcome<T> json(PairedHttps http, HttpUrl url, boolean folders) {
        try (Response r = http.call(new Request.Builder().url(url).get().build())) {
            String body = PairedHttps.text(r, 4 * 1024 * 1024);
            if (!r.isSuccessful()) {
                return HostFiles.Outcome.refused(r.code(), body);
            }
            Object value = folders ? parseFolders(body) : parseEntries(body);
            return value != null ? HostFiles.Outcome.of((T) value, r.code()) : HostFiles.Outcome.broken();
        } catch (IOException e) {
            return HostFiles.Outcome.broken();
        }
    }

    /**
     * {@code GET /folders/{id}/content?path=} into {@code out}, at the pacer's rate; as
     * {@link HostFiles#download}, a short body is not ok and {@code out} must be thrown away.
     */
    public static HostFiles.Outcome<Long> download(PairedHttps http, String id, String path, OutputStream out,
                                                   BulkTraffic.Pacer pacer, BulkTraffic.Progress progress)
            throws InterruptedIOException {
        try (Response r = http.call(new Request.Builder().url(url(http, id, "content", path)).get().build())) {
            if (!r.isSuccessful()) {
                return HostFiles.Outcome.refused(r.code(), PairedHttps.text(r, 64 * 1024));
            }
            ResponseBody body = r.body();
            if (body == null) {
                return HostFiles.Outcome.broken();
            }
            long expected = body.contentLength();
            long n = BulkTraffic.copy(body.byteStream(), out, pacer, progress);
            return expected < 0 || n == expected ? HostFiles.Outcome.of(n, r.code()) : HostFiles.Outcome.broken();
        } catch (InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            return HostFiles.Outcome.broken();
        }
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

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static long number(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        try {
            return e.getAsLong();
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
