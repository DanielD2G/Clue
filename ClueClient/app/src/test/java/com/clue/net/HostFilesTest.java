package com.clue.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

public class HostFilesTest {
    private TinyHttpServer server;
    private PairedHttps http;
    private volatile TinyHttpServer.Reply reply;

    @Before
    public void start() throws Exception {
        server = new TinyHttpServer(r -> reply);
        http = new PairedHttps(new OkHttpClient(), HttpUrl.get(server.base()), "ID");
    }

    @After
    public void stop() throws Exception {
        server.close();
    }

    @Test
    public void theListingIsReadNewestFirst() {
        HostFiles.Listing l = HostFiles.parseListing("{\"folder\":\"C:\\\\Users\\\\Player\\\\Downloads\\\\Rubylight\","
                + "\"free_bytes\":1000,\"max_file_bytes\":4294967296,\"files\":["
                + "{\"name\":\"old.txt\",\"size\":5,\"modified_unix_ms\":1},"
                + "{\"name\":\"clip (1).mp4\",\"size\":52428800,\"modified_unix_ms\":1792000000000},"
                + "{\"size\":3},{\"name\":\"\"},7]}");
        assertEquals("C:\\Users\\Player\\Downloads\\Rubylight", l.folder);
        assertEquals(1000, l.freeBytes);
        assertEquals(4294967296L, l.maxFileBytes);
        assertEquals(2, l.files.size());
        assertEquals("clip (1).mp4", l.files.get(0).name);
        assertEquals(52428800, l.files.get(0).size);
        assertEquals("old.txt", l.files.get(1).name);
    }

    @Test
    public void anUploadOnlyDeviceGetsAnEmptyListAndJunkIsNoListing() {
        HostFiles.Listing l = HostFiles.parseListing("{\"folder\":\"D:\\\\x\",\"free_bytes\":1,\"max_file_bytes\":2}");
        assertTrue(l.files.isEmpty());
        assertNull(HostFiles.parseListing("nope"));
        assertNull(HostFiles.parseListing(null));
        assertEquals(-1, HostFiles.parseListing("{}").freeBytes);
    }

    @Test
    public void localNamesBecomeNamesWindowsTakes() {
        assertEquals("photo.jpg", HostFiles.safeName("photo.jpg"));
        assertEquals("a_b_c_.txt", HostFiles.safeName("a:b*c?.txt"));
        assertEquals("x.txt", HostFiles.safeName("/storage/emulated/0/x.txt"));
        assertEquals("y.txt", HostFiles.safeName("C:\\dir\\y.txt"));
        assertEquals("trail", HostFiles.safeName("trail. . "));
        assertEquals("_CON.txt", HostFiles.safeName("CON.txt"));
        assertEquals("_lpt1", HostFiles.safeName("lpt1"));
        assertEquals("console.txt", HostFiles.safeName("console.txt"));
        assertEquals("video.part_", HostFiles.safeName("video.part"));
        assertEquals("file", HostFiles.safeName(null));
        assertEquals("file", HostFiles.safeName("..."));
        assertEquals("tab_x", HostFiles.safeName("tab\tx"));
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longName.append('n');
        }
        String cut = HostFiles.safeName(longName + ".mkv");
        assertEquals(HostFiles.MAX_NAME, cut.length());
        assertTrue(cut.endsWith(".mkv"));
    }

    @Test
    public void listRefusalCarriesTheHostsSentence() {
        reply = TinyHttpServer.Reply.json(403, "{\"error\":{\"code\":\"file_transfer_disabled\","
                + "\"message\":\"File transfer is off on this PC.\"}}");
        HostFiles.Outcome<HostFiles.Listing> o = HostFiles.list(http);
        assertFalse(o.ok());
        assertEquals(403, o.status);
        assertEquals("file_transfer_disabled", o.code);
        assertEquals("File transfer is off on this PC.", o.message);
        assertEquals("/api/native/v1/files", server.last.path);
    }

    @Test
    public void uploadSendsTheBodyWithItsLengthAndEncodedName() throws Exception {
        reply = TinyHttpServer.Reply.json(201, "{\"name\":\"a b+c (1).txt\",\"size\":5}");
        byte[] data = "hello".getBytes("UTF-8");
        List<Long> progress = new ArrayList<>();
        HostFiles.Outcome<String> o = HostFiles.upload(http, "a b+c.txt", data.length, new ByteArrayInputStream(data),
                new BulkTraffic.Pacer(0), progress::add);
        assertTrue(o.ok());
        assertEquals("a b+c (1).txt", o.value);
        assertEquals("POST", server.last.method);
        assertEquals("/api/native/v1/files", server.last.path);
        assertTrue(server.last.query, server.last.query.startsWith("name=a%20b%2Bc.txt&uniqueid=ID&uuid="));
        assertEquals("5", server.last.header("Content-Length"));
        assertArrayEquals(data, server.last.body);
        assertEquals(Long.valueOf(5), progress.get(progress.size() - 1));
    }

    @Test
    public void uploadOfAFileThatShrankIsNotSent() throws Exception {
        reply = TinyHttpServer.Reply.json(201, "{\"name\":\"x\",\"size\":10}");
        HostFiles.Outcome<String> o = HostFiles.upload(http, "x", 10, new ByteArrayInputStream(new byte[4]),
                new BulkTraffic.Pacer(0), null);
        assertFalse(o.ok());
    }

    @Test
    public void downloadChecksTheLength() throws Exception {
        byte[] data = new byte[300_000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i * 7);
        }
        reply = new TinyHttpServer.Reply(200, data, "application/octet-stream");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HostFiles.Outcome<Long> o = HostFiles.download(http, "clip (1).mp4", out, new BulkTraffic.Pacer(0), null);
        assertTrue(o.ok());
        assertEquals(Long.valueOf(data.length), o.value);
        assertArrayEquals(data, out.toByteArray());
        assertEquals("/api/native/v1/files/content", server.last.path);
        assertTrue(server.last.query.startsWith("name=clip%20%281%29.mp4&") || server.last.query.startsWith("name=clip%20(1).mp4&"));

        reply = TinyHttpServer.Reply.json(404, "{\"error\":{\"code\":\"not_found\",\"message\":\"No such file.\"}}");
        HostFiles.Outcome<Long> missing = HostFiles.download(http, "gone", new ByteArrayOutputStream(), new BulkTraffic.Pacer(0), null);
        assertFalse(missing.ok());
        assertEquals("not_found", missing.code);
    }
}
