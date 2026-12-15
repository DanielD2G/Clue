package com.clue.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;


import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

public class ClipboardImageTest {
    private TinyHttpServer server;
    private PairedHttps http;
    private final AtomicReference<String> query = new AtomicReference<>();
    private final AtomicReference<String> method = new AtomicReference<>();
    private final AtomicReference<String> contentType = new AtomicReference<>();
    private final AtomicReference<byte[]> received = new AtomicReference<>();
    private volatile int status = 200;
    private volatile byte[] reply = new byte[0];

    /** A PNG's first 24 bytes and some more, {@code w} x {@code h}. */
    static byte[] png(int w, int h, int extra) {
        byte[] b = new byte[24 + extra];
        byte[] head = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
        System.arraycopy(head, 0, b, 0, head.length);
        b[16] = (byte) (w >>> 24); b[17] = (byte) (w >>> 16); b[18] = (byte) (w >>> 8); b[19] = (byte) w;
        b[20] = (byte) (h >>> 24); b[21] = (byte) (h >>> 16); b[22] = (byte) (h >>> 8); b[23] = (byte) h;
        for (int i = 24; i < b.length; i++) {
            b[i] = (byte) i;
        }
        return b;
    }

    @Before
    public void start() throws Exception {
        server = new TinyHttpServer(r -> {
            assertEquals("/actions/clipboard", r.path);
            query.set(r.query);
            method.set(r.method);
            contentType.set(r.header("Content-Type"));
            received.set(r.body);
            return new TinyHttpServer.Reply(status, status == 200 ? reply : null, status == 200 ? "image/png" : null);
        });
        http = new PairedHttps(new OkHttpClient(), HttpUrl.get(server.base()), "ID");
    }

    @After
    public void stop() throws Exception {
        server.close();
    }

    @Test
    public void statusesMapAsTheHostDocumentsThem() {
        assertEquals(ClipboardImage.Result.OK, ClipboardImage.fromStatus(200));
        assertEquals(ClipboardImage.Result.NOT_PNG, ClipboardImage.fromStatus(400));
        assertEquals(ClipboardImage.Result.FORBIDDEN, ClipboardImage.fromStatus(403));
        assertEquals(ClipboardImage.Result.NO_IMAGE, ClipboardImage.fromStatus(404));
        assertEquals(ClipboardImage.Result.TOO_LARGE, ClipboardImage.fromStatus(413));
        assertEquals(ClipboardImage.Result.UNSUPPORTED, ClipboardImage.fromStatus(415));
        assertEquals(ClipboardImage.Result.BUSY, ClipboardImage.fromStatus(429));
        assertEquals(ClipboardImage.Result.FAILED, ClipboardImage.fromStatus(500));
    }

    @Test
    public void headersAreCheckedAgainstTheHostsLimits() {
        assertEquals(ClipboardImage.Result.OK, ClipboardImage.checkHeader(png(1920, 1080, 0), 100));
        assertEquals(ClipboardImage.Result.TOO_LARGE, ClipboardImage.checkHeader(png(16385, 10, 0), 100));
        assertEquals(ClipboardImage.Result.TOO_LARGE, ClipboardImage.checkHeader(png(8000, 8000, 0), 100));
        assertEquals(ClipboardImage.Result.TOO_LARGE, ClipboardImage.checkHeader(png(10, 10, 0), ClipboardImage.MAX_BYTES + 1));
        assertEquals(ClipboardImage.Result.NOT_PNG, ClipboardImage.checkHeader(png(0, 10, 0), 100));
        assertEquals(ClipboardImage.Result.NOT_PNG, ClipboardImage.checkHeader("GIF89a not a png at all!".getBytes(), 100));
        assertEquals(ClipboardImage.Result.NOT_PNG, ClipboardImage.checkHeader(new byte[3], 3));
        assertFalse(ClipboardImage.isPng(null));
    }

    @Test
    public void getAsksForThePngTypeAndStoresTheImage() throws Exception {
        reply = png(4, 4, 1000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(ClipboardImage.Result.OK, ClipboardImage.get(http, out, new BulkTraffic.Pacer(0)));
        assertArrayEquals(reply, out.toByteArray());
        assertEquals("GET", method.get());
        assertTrue(query.get(), query.get().startsWith("type=png&uniqueid=ID&uuid="));
    }

    @Test
    public void getReportsAnEmptyClipboard() throws Exception {
        status = 404;
        assertEquals(ClipboardImage.Result.NO_IMAGE, ClipboardImage.get(http, new ByteArrayOutputStream(), new BulkTraffic.Pacer(0)));
    }

    @Test
    public void sendPostsThePngWithItsType() throws Exception {
        File f = File.createTempFile("clip", ".png");
        byte[] image = png(64, 64, 5000);
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(image);
        }
        try {
            assertEquals(ClipboardImage.Result.OK, ClipboardImage.send(http, f, new BulkTraffic.Pacer(0)));
            assertEquals("POST", method.get());
            assertEquals("image/png", contentType.get());
            assertArrayEquals(image, received.get());
            assertTrue(query.get().startsWith("type=png&"));

            status = 413;
            assertEquals(ClipboardImage.Result.TOO_LARGE, ClipboardImage.send(http, f, new BulkTraffic.Pacer(0)));
        } finally {
            assertTrue(f.delete());
        }
    }

    @Test
    public void sendRefusesAnImageTheHostWouldRefuseWithoutAsking() throws Exception {
        File f = File.createTempFile("clip", ".png");
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(png(20000, 10, 10));
        }
        try {
            method.set(null);
            assertEquals(ClipboardImage.Result.TOO_LARGE, ClipboardImage.send(http, f, new BulkTraffic.Pacer(0)));
            assertEquals(null, method.get());
        } finally {
            assertTrue(f.delete());
        }
    }
}
