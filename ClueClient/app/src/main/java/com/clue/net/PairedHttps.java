package com.clue.net;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * CLUE: requests to a paired host over its HTTPS port with the paired certificate, for Clue's own
 * host calls (the image clipboard, file transfer, the native API's capabilities), so they live in
 * small {@code com.clue.net} classes instead of in {@code NvHTTP}. {@code NvHTTP.pairedHttps()}
 * builds it with NvHTTP's TLS setup.
 *
 * <p>Every request goes through {@link #bulk}: sockets marked as low-priority traffic
 * ({@link BulkTraffic.Sockets}), never the input or audio class, with timeouts that suit a
 * transfer that may wait on the host's pacing.
 */
public final class PairedHttps {
    private final OkHttpClient bulk;
    private final HttpUrl base;
    private final String uniqueId;

    /**
     * @param tls a client already set up with the paired certificate and the pinned server
     *            certificate
     * @param base {@code https://host:port/}
     */
    public PairedHttps(OkHttpClient tls, HttpUrl base, String uniqueId) {
        this.bulk = tls.newBuilder()
                .socketFactory(new BulkTraffic.Sockets())
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(45, TimeUnit.SECONDS)
                .build();
        this.base = base;
        this.uniqueId = uniqueId;
    }

    /**
     * {@code path} (segments separated by {@code /}) on the host, with the {@code uniqueid} and
     * {@code uuid} query arguments every Moonlight request carries; add the call's own arguments
     * to the builder.
     */
    public HttpUrl.Builder url(String path) {
        return base.newBuilder().addPathSegments(path);
    }

    /** Adds the client id arguments last, after the call's own. */
    public HttpUrl withIds(HttpUrl.Builder url) {
        return url.addQueryParameter("uniqueid", uniqueId)
                .addQueryParameter("uuid", UUID.randomUUID().toString())
                .build();
    }

    /** Runs a request; the caller closes the response. */
    public Response call(Request request) throws IOException {
        return bulk.newCall(request).execute();
    }

    /** The response's body as text, at most {@code max} bytes; null when there is none. */
    public static String text(Response response, int max) throws IOException {
        ResponseBody body = response.body();
        if (body == null) {
            return null;
        }
        okio.BufferedSource source = body.source();
        source.request(max);
        long n = Math.min(source.getBuffer().size(), max);
        return source.getBuffer().readString(n, java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Asks the PC's native API what it advertises and remembers it under {@code pcUuid}. Returns
     * {@link NativeFeatures#NONE} for a host without the native API, and null when the host could
     * not answer now.
     */
    public NativeFeatures askFeatures(String pcUuid) {
        try (Response r = call(new Request.Builder().url(withIds(url("api/native/v1/capabilities"))).get().build())) {
            NativeFeatures f = NativeFeatures.fromAnswer(r.code(), text(r, 64 * 1024));
            NativeFeatures.remember(pcUuid, f);
            return f;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
