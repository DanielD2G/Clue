package com.clue.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

public class HostFoldersTest {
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
    public void foldersAreReadInTheHostsOrder() {
        List<HostFolders.Folder> f = HostFolders.parseFolders("{\"folders\":[{\"id\":\"games\",\"name\":\"Games\",\"access\":\"read\"},"
                + "{\"id\":\"saves\",\"access\":\"write\"},{\"name\":\"no id\"},3]}");
        assertEquals(2, f.size());
        assertEquals("games", f.get(0).id);
        assertEquals("Games", f.get(0).name);
        assertEquals("read", f.get(0).access);
        assertEquals("saves", f.get(1).name);
        assertNull(HostFolders.parseFolders("nope"));
    }

    @Test
    public void entriesPutFoldersFirstAndDropWhatAPathCantHold() {
        List<HostFolders.Entry> e = HostFolders.parseEntries("{\"path\":\"saves\",\"entries\":["
                + "{\"name\":\"slot1.sav\",\"kind\":\"file\",\"size\":4096,\"modified_unix_ms\":1792000000000},"
                + "{\"name\":\"old\",\"kind\":\"dir\",\"size\":0},"
                + "{\"name\":\"link\",\"kind\":\"symlink\"},{\"name\":\"..\",\"kind\":\"dir\"},{\"name\":\"a/b\",\"kind\":\"file\"}]}");
        assertEquals(2, e.size());
        assertEquals("old", e.get(0).name);
        assertTrue(e.get(0).dir);
        assertEquals("slot1.sav", e.get(1).name);
        assertFalse(e.get(1).dir);
        assertEquals(4096, e.get(1).size);
    }

    @Test
    public void pathsGoDownAndUp() {
        assertEquals("a", HostFolders.child("", "a"));
        assertEquals("a/b c", HostFolders.child("a", "b c"));
        assertEquals("a", HostFolders.parent("a/b c"));
        assertEquals("", HostFolders.parent("a"));
        assertEquals("", HostFolders.parent(""));
    }

    @Test
    public void entriesAskForTheFolderAndPath() {
        reply = TinyHttpServer.Reply.json(200, "{\"path\":\"\",\"entries\":[]}");
        HostFiles.Outcome<List<HostFolders.Entry>> o = HostFolders.entries(http, "games", "");
        assertTrue(o.ok());
        assertEquals("/api/native/v1/folders/games/entries", server.last.path);
        assertTrue(server.last.query, server.last.query.startsWith("uniqueid=ID&"));

        HostFolders.entries(http, "games", "My Saves/slot+1");
        assertTrue(server.last.query, server.last.query.startsWith("path=My%20Saves%2Fslot%2B1&uniqueid=ID&"));
    }

    @Test
    public void aRefusalCarriesTheHostsSentence() {
        reply = TinyHttpServer.Reply.json(403, "{\"error\":{\"code\":\"forbidden\",\"message\":\"This folder isn't shared with this device.\"}}");
        HostFiles.Outcome<List<HostFolders.Folder>> o = HostFolders.list(http);
        assertFalse(o.ok());
        assertEquals("forbidden", o.code);
        assertEquals("This folder isn't shared with this device.", o.message);
        assertEquals("/api/native/v1/folders", server.last.path);
    }

    @Test
    public void contentIsDownloadedWithItsLengthChecked() throws Exception {
        byte[] data = new byte[100_000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i * 3);
        }
        reply = new TinyHttpServer.Reply(200, data, "application/octet-stream");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HostFiles.Outcome<Long> o = HostFolders.download(http, "games", "saves/slot1.sav", out, new BulkTraffic.Pacer(0), null);
        assertTrue(o.ok());
        assertArrayEquals(data, out.toByteArray());
        assertEquals("/api/native/v1/folders/games/content", server.last.path);
        assertTrue(server.last.query.startsWith("path=saves%2Fslot1.sav&"));
    }
}
