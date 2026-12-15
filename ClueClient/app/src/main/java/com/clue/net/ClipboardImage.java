package com.clue.net;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;

/**
 * CLUE: the host's image clipboard, {@code type=png} on {@code /actions/clipboard}, as Rubylight
 * documents it (docs/native-api.md, "Image clipboard"; served by
 * rust/host/stream/src/nvhttp/clipboard_route.rs). Only used where the host lists the
 * {@link NativeFeatures#CLIPBOARD_IMAGE} feature. The route answers with the status alone:
 *
 * <ul>
 *   <li>GET: 200 {@code image/png}, 404 while the PC's clipboard holds no image, 413 too large,
 *       415 an image the host can't convert;</li>
 *   <li>POST ({@code Content-Type: image/png}): 200, 400 not a PNG, 413 over the host's limit
 *       (16 MiB by default, at most 64), 415 one it can't decode;</li>
 *   <li>both: 403 without the clipboard permissions or a session of this device, 429 while this
 *       device's last image request still runs.</li>
 * </ul>
 */
public final class ClipboardImage {
    /** The largest image the host can be set to take, so the largest worth sending or receiving. */
    public static final long MAX_BYTES = 64L * 1024 * 1024;
    /** The host refuses a side above this, before it decodes the pixels. */
    public static final int MAX_SIDE = 16384;
    /** The host refuses more pixels than this. */
    public static final long MAX_PIXELS = 32_000_000L;

    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
    private static final byte[] IHDR = {0, 0, 0, 13, 'I', 'H', 'D', 'R'};
    private static final MediaType PNG = MediaType.get("image/png");

    /** How one request ended, for what Clue tells the user. */
    public enum Result {
        OK,
        /** GET: the PC's clipboard holds no image (404). */
        NO_IMAGE,
        /** 403: no permission, no session of this device, or the image clipboard turned off. */
        FORBIDDEN,
        /** 413, or over {@link #MAX_BYTES} / the pixel limits before sending. */
        TOO_LARGE,
        /** 415: the host can't convert the image. */
        UNSUPPORTED,
        /** 400, or not a PNG at all. */
        NOT_PNG,
        /** 429: this device's last image request is still running. */
        BUSY,
        /** Anything else: the host could not be reached, or answered with another status. */
        FAILED
    }

    private ClipboardImage() {
    }

    /** What a status code of the route means. */
    public static Result fromStatus(int code) {
        if (code >= 200 && code < 300) {
            return Result.OK;
        }
        switch (code) {
            case 400: return Result.NOT_PNG;
            case 403: return Result.FORBIDDEN;
            case 404: return Result.NO_IMAGE;
            case 413: return Result.TOO_LARGE;
            case 415: return Result.UNSUPPORTED;
            case 429: return Result.BUSY;
            default: return Result.FAILED;
        }
    }

    /** Whether {@code head} starts with the PNG signature. */
    public static boolean isPng(byte[] head) {
        if (head == null || head.length < SIGNATURE.length) {
            return false;
        }
        for (int i = 0; i < SIGNATURE.length; i++) {
            if (head[i] != SIGNATURE[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks a PNG's first 24 bytes (signature, then IHDR with width and height) against the
     * host's limits: {@link Result#OK}, {@link Result#NOT_PNG} or {@link Result#TOO_LARGE}.
     */
    public static Result checkHeader(byte[] head, long length) {
        if (length > MAX_BYTES) {
            return Result.TOO_LARGE;
        }
        if (head == null || head.length < 24 || !isPng(head)) {
            return Result.NOT_PNG;
        }
        for (int i = 0; i < IHDR.length; i++) {
            if (head[8 + i] != IHDR[i]) {
                return Result.NOT_PNG;
            }
        }
        long w = readUInt(head, 16), h = readUInt(head, 20);
        if (w == 0 || h == 0) {
            return Result.NOT_PNG;
        }
        return fits(w, h) ? Result.OK : Result.TOO_LARGE;
    }

    /** Whether a {@code w} x {@code h} image is within the host's side and pixel limits. */
    public static boolean fits(long w, long h) {
        return w <= MAX_SIDE && h <= MAX_SIDE && w * h <= MAX_PIXELS;
    }

    private static long readUInt(byte[] b, int at) {
        return ((long) (b[at] & 0xff) << 24) | ((b[at + 1] & 0xff) << 16) | ((b[at + 2] & 0xff) << 8) | (b[at + 3] & 0xff);
    }

    /** Reads up to the first 24 bytes of a file. */
    public static byte[] head(File file) throws IOException {
        byte[] head = new byte[24];
        try (InputStream in = new FileInputStream(file)) {
            int got = 0, n;
            while (got < head.length && (n = in.read(head, got, head.length - got)) != -1) {
                got += n;
            }
            if (got < head.length) {
                byte[] shorter = new byte[got];
                System.arraycopy(head, 0, shorter, 0, got);
                return shorter;
            }
        }
        return head;
    }

    /**
     * {@code GET /actions/clipboard?type=png} into {@code out}, at the pacer's rate. On anything
     * but {@link Result#OK}, {@code out} holds nothing usable.
     */
    public static Result get(PairedHttps http, OutputStream out, BulkTraffic.Pacer pacer) throws IOException {
        Request request = new Request.Builder()
                .url(http.withIds(http.url("actions/clipboard").addQueryParameter("type", "png")))
                .get().build();
        try (Response r = http.call(request)) {
            Result result = fromStatus(r.code());
            if (result != Result.OK) {
                return result;
            }
            ResponseBody body = r.body();
            if (body == null) {
                return Result.FAILED;
            }
            if (body.contentLength() > MAX_BYTES) {
                return Result.TOO_LARGE;
            }
            long n = BulkTraffic.copy(new Capped(body.byteStream(), MAX_BYTES), out, pacer, null);
            return n > 0 ? Result.OK : Result.FAILED;
        } catch (Capped.Over e) {
            return Result.TOO_LARGE;
        }
    }

    /** {@code POST /actions/clipboard?type=png} with {@code png}, at the pacer's rate. */
    public static Result send(PairedHttps http, File png, BulkTraffic.Pacer pacer) throws IOException {
        Result checked = checkHeader(head(png), png.length());
        if (checked != Result.OK) {
            return checked;
        }
        RequestBody body = new RequestBody() {
            @Override
            public MediaType contentType() {
                return PNG;
            }

            @Override
            public long contentLength() {
                return png.length();
            }

            @Override
            public void writeTo(BufferedSink sink) throws IOException {
                try (InputStream in = new FileInputStream(png)) {
                    BulkTraffic.copy(in, sink.outputStream(), pacer, null);
                }
            }
        };
        Request request = new Request.Builder()
                .url(http.withIds(http.url("actions/clipboard").addQueryParameter("type", "png")))
                .post(body).build();
        try (Response r = http.call(request)) {
            return fromStatus(r.code());
        }
    }

    /** An input stream that fails once more than {@code limit} bytes come through. */
    static final class Capped extends java.io.FilterInputStream {
        static final class Over extends IOException {
            Over() {
                super("Over the image limit");
            }
        }

        private long left;

        Capped(InputStream in, long limit) {
            super(in);
            left = limit;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0 && --left < 0) {
                throw new Over();
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0 && (left -= n) < 0) {
                throw new Over();
            }
            return n;
        }
    }
}
