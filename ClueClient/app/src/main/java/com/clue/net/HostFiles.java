package com.clue.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;

/**
 * CLUE: file transfer with a PC's transfer folder, as Rubylight's native API documents it
 * (docs/native-api.md, "Files"; served by rust/host/web/src/native_api/files.rs). Used only where
 * the host lists {@link NativeFeatures#FILES_UPLOAD} or {@link NativeFeatures#FILES_DOWNLOAD}:
 *
 * <ul>
 *   <li>{@code GET /api/native/v1/files}: the folder's plain files ({@link Listing});</li>
 *   <li>{@code POST /api/native/v1/files?name=} with the file as the body and its exact
 *       {@code Content-Length}: 201 with the name the host gave it (a taken name is numbered);</li>
 *   <li>{@code GET /api/native/v1/files/content?name=}: the file's bytes, with its exact
 *       {@code Content-Length}; the host ends the connection early if the file changes.</li>
 * </ul>
 *
 * A refusal carries {@code {"error": {"code", "message"}}}, and its message is the host's own
 * sentence for the user.
 */
public final class HostFiles {
    /** The longest name the host takes, in UTF-16 units. */
    public static final int MAX_NAME = 200;

    private static final Pattern DEVICE = Pattern.compile("(CON|PRN|AUX|NUL|COM[0-9¹²³]|LPT[0-9¹²³])",
            Pattern.CASE_INSENSITIVE);

    private HostFiles() {
    }

    /** One file in the PC's transfer folder. */
    public static final class Entry {
        public final String name;
        public final long size;
        public final long modifiedMs;

        Entry(String name, long size, long modifiedMs) {
            this.name = name;
            this.size = size;
            this.modifiedMs = modifiedMs;
        }
    }

    /** What {@code GET /files} says. */
    public static final class Listing {
        /** The folder on the PC, for the user to know where files went; may be null. */
        public final String folder;
        /** What an upload may use now; -1 when unknown. */
        public final long freeBytes;
        /** The largest file the host takes; -1 when unknown. */
        public final long maxFileBytes;
        /** Empty for a device with Upload files but not Download files. */
        public final List<Entry> files;

        Listing(String folder, long freeBytes, long maxFileBytes, List<Entry> files) {
            this.folder = folder;
            this.freeBytes = freeBytes;
            this.maxFileBytes = maxFileBytes;
            this.files = files;
        }
    }

    /** How a request ended. */
    public static final class Outcome<T> {
        /** The HTTP status; 0 when the host could not be reached or the transfer broke off. */
        public final int status;
        /** The host's error code ({@code transfer_busy}, {@code too_large}...), or null. */
        public final String code;
        /** The host's sentence for the user, cleaned, or null. */
        public final String message;
        /** The answer, when it succeeded. */
        public final T value;

        Outcome(int status, String code, String message, T value) {
            this.status = status;
            this.code = code;
            this.message = message;
            this.value = value;
        }

        public boolean ok() {
            return value != null;
        }

        static <T> Outcome<T> of(T value, int status) {
            return new Outcome<>(status, null, null, value);
        }

        static <T> Outcome<T> refused(int status, String body) {
            return new Outcome<>(status, HostUpdate.errorCode(body), HostUpdate.errorMessage(body), null);
        }

        static <T> Outcome<T> broken() {
            return new Outcome<>(0, null, null, null);
        }
    }

    // ---------- parsing ----------

    /** Parses a {@code GET /files} answer; null when it is not one. */
    public static Listing parseListing(String json) {
        JsonObject o = object(json);
        if (o == null) {
            return null;
        }
        List<Entry> files = new ArrayList<>();
        JsonElement list = o.get("files");
        if (list != null && list.isJsonArray()) {
            for (JsonElement e : (JsonArray) list) {
                if (!e.isJsonObject()) {
                    continue;
                }
                JsonObject f = e.getAsJsonObject();
                String name = string(f, "name");
                if (name == null || name.isEmpty()) {
                    continue;
                }
                files.add(new Entry(name, number(f, "size", 0), number(f, "modified_unix_ms", 0)));
            }
        }
        // Newest first: what the user just put there
        Collections.sort(files, (a, b) -> Long.compare(b.modifiedMs, a.modifiedMs));
        return new Listing(string(o, "folder"), number(o, "free_bytes", -1), number(o, "max_file_bytes", -1),
                Collections.unmodifiableList(files));
    }

    /** The name a 201 upload answer gives (the host numbers a taken name); null when absent. */
    public static String uploadedName(String json) {
        JsonObject o = object(json);
        return o != null ? string(o, "name") : null;
    }

    /**
     * A file name the host accepts, made from a local one: no path, nothing Windows refuses
     * ({@code \ / : * ? " < > |}, control characters, a trailing dot or space, a device name such
     * as {@code CON}), not ending in {@code .part}, at most {@link #MAX_NAME} UTF-16 units with
     * the extension kept. Never empty.
     */
    public static String safeName(String raw) {
        String name = raw == null ? "" : raw;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            sb.append(c < 0x20 || c == 0x7f || "\\/:*?\"<>|".indexOf(c) >= 0 ? '_' : c);
        }
        name = sb.toString().trim();
        while (name.endsWith(".") || name.endsWith(" ")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.isEmpty()) {
            name = "file";
        }
        if (name.toLowerCase(Locale.ROOT).endsWith(".part")) {
            name = name + "_";
        }
        int dot = name.indexOf('.');
        String stem = dot < 0 ? name : name.substring(0, dot);
        if (DEVICE.matcher(stem.trim()).matches()) {
            name = "_" + name;
        }
        if (name.length() > MAX_NAME) {
            int ext = name.lastIndexOf('.');
            String extension = ext > 0 && name.length() - ext <= 20 ? name.substring(ext) : "";
            String head = name.substring(0, MAX_NAME - extension.length());
            // Don't cut a surrogate pair in half
            if (Character.isHighSurrogate(head.charAt(head.length() - 1))) {
                head = head.substring(0, head.length() - 1);
            }
            name = head.trim() + extension;
        }
        return name;
    }

    // ---------- requests ----------

    /** {@code GET /files}. */
    public static Outcome<Listing> list(PairedHttps http) {
        Request request = new Request.Builder().url(http.withIds(http.url("api/native/v1/files"))).get().build();
        try (Response r = http.call(request)) {
            String body = PairedHttps.text(r, 4 * 1024 * 1024);
            if (!r.isSuccessful()) {
                return Outcome.refused(r.code(), body);
            }
            Listing l = parseListing(body);
            return l != null ? Outcome.of(l, r.code()) : Outcome.broken();
        } catch (IOException e) {
            return Outcome.broken();
        }
    }

    /**
     * {@code POST /files?name=}: sends {@code length} bytes of {@code in} as {@code name}, at the
     * pacer's rate. The value is the name the file got on the PC.
     */
    public static Outcome<String> upload(PairedHttps http, String name, long length, InputStream in,
                                         BulkTraffic.Pacer pacer, BulkTraffic.Progress progress) throws java.io.InterruptedIOException {
        RequestBody body = new RequestBody() {
            @Override
            public MediaType contentType() {
                return MediaType.get("application/octet-stream");
            }

            @Override
            public long contentLength() {
                return length;
            }

            @Override
            public boolean isOneShot() {
                return true;
            }

            @Override
            public void writeTo(BufferedSink sink) throws IOException {
                long n = BulkTraffic.copy(new Bounded(in, length), sink.outputStream(), pacer, progress);
                if (n != length) {
                    throw new IOException("The file changed while it was sent");
                }
            }
        };
        Request request = new Request.Builder()
                .url(http.withIds(http.url("api/native/v1/files").addQueryParameter("name", name)))
                .post(body).build();
        try (Response r = http.call(request)) {
            String text = PairedHttps.text(r, 64 * 1024);
            if (!r.isSuccessful()) {
                return Outcome.refused(r.code(), text);
            }
            String given = uploadedName(text);
            return Outcome.of(given != null ? given : name, r.code());
        } catch (java.io.InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            return Outcome.broken();
        }
    }

    /**
     * {@code GET /files/content?name=} into {@code out}, at the pacer's rate. The value is the
     * byte count, which matched the host's {@code Content-Length}; anything else (the host ending
     * early because the file changed) is not ok, and {@code out} must be thrown away.
     */
    public static Outcome<Long> download(PairedHttps http, String name, OutputStream out, BulkTraffic.Pacer pacer,
                                         BulkTraffic.Progress progress) throws java.io.InterruptedIOException {
        Request request = new Request.Builder()
                .url(http.withIds(http.url("api/native/v1/files/content").addQueryParameter("name", name)))
                .get().build();
        try (Response r = http.call(request)) {
            if (!r.isSuccessful()) {
                return Outcome.refused(r.code(), PairedHttps.text(r, 64 * 1024));
            }
            ResponseBody body = r.body();
            if (body == null) {
                return Outcome.broken();
            }
            long expected = body.contentLength();
            long n = BulkTraffic.copy(body.byteStream(), out, pacer, progress);
            return expected < 0 || n == expected ? Outcome.of(n, r.code()) : Outcome.broken();
        } catch (java.io.InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            return Outcome.broken();
        }
    }

    /** Reads at most {@code limit} bytes of a stream, so a body never runs past its length. */
    static final class Bounded extends java.io.FilterInputStream {
        private long left;

        Bounded(InputStream in, long limit) {
            super(in);
            left = limit;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) {
                return -1;
            }
            int b = super.read();
            if (b >= 0) {
                left--;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) {
                return -1;
            }
            int n = super.read(b, off, (int) Math.min(len, left));
            if (n > 0) {
                left -= n;
            }
            return n;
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

    private static long number(JsonObject o, String key, long fallback) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        try {
            return e.getAsLong();
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
