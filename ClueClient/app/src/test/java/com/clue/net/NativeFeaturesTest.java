package com.clue.net;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

public class NativeFeaturesTest {
    private static final String RUBYLIGHT = "{\"api_version\":1,\"host\":{\"name\":\"PC\",\"version\":\"4.3.3\"},"
            + "\"features\":[\"library\",\"session\",\"clipboard.image\",\"files.upload\",\"files.download\","
            + "\"folders\",\"something.new\"],"
            + "\"permissions\":{\"list\":true,\"view\":true,\"launch\":true,\"host_control\":false,"
            + "\"file_upload\":true,\"file_download\":false,\"shared_folders\":true}}";

    @After
    public void forget() {
        NativeFeatures.forgetAll();
    }

    @Test
    public void listedFeaturesAndPermissionsAreRead() {
        NativeFeatures f = NativeFeatures.parse(RUBYLIGHT);
        assertTrue(f.has(NativeFeatures.CLIPBOARD_IMAGE));
        assertTrue(f.has(NativeFeatures.FILES_UPLOAD));
        assertTrue(f.has(NativeFeatures.FILES_DOWNLOAD));
        assertTrue(f.has(NativeFeatures.FOLDERS));
        assertTrue(f.has("something.new"));
        assertTrue(f.fileUpload);
        assertFalse(f.fileDownload);
        assertTrue(f.sharedFolders);
    }

    @Test
    public void anOlderHostWithoutThePermissionsDecodesThemAsFalse() {
        NativeFeatures f = NativeFeatures.parse("{\"api_version\":1,\"features\":[\"library\"],"
                + "\"permissions\":{\"list\":true}}");
        assertFalse(f.has(NativeFeatures.CLIPBOARD_IMAGE));
        assertFalse(f.fileUpload);
        assertFalse(f.fileDownload);
        assertFalse(f.sharedFolders);
    }

    @Test
    public void junkIsNothing() {
        assertSame(NativeFeatures.NONE, NativeFeatures.parse(null));
        assertSame(NativeFeatures.NONE, NativeFeatures.parse("<root status_code=\"404\"/>"));
        assertSame(NativeFeatures.NONE, NativeFeatures.parse("[1,2]"));
        NativeFeatures odd = NativeFeatures.parse("{\"features\":[1,null,{\"a\":1}],\"permissions\":{\"file_upload\":\"yes\"}}");
        assertFalse(odd.fileUpload);
        assertFalse(odd.has("1"));
    }

    @Test
    public void notFoundMeansNoNativeApiAndOtherFailuresMeanAskAgain() {
        assertSame(NativeFeatures.NONE, NativeFeatures.fromAnswer(404, "not found"));
        assertNull(NativeFeatures.fromAnswer(503, null));
        assertNull(NativeFeatures.fromAnswer(401, null));
        assertTrue(NativeFeatures.fromAnswer(200, RUBYLIGHT).has(NativeFeatures.CLIPBOARD_IMAGE));
    }

    @Test
    public void rememberedPerPcIgnoringCase() {
        assertNull(NativeFeatures.known("ABC"));
        NativeFeatures f = NativeFeatures.parse(RUBYLIGHT);
        NativeFeatures.remember("ABC", f);
        assertSame(f, NativeFeatures.known("abc"));
        NativeFeatures.remember("abc", null);
        assertNull(NativeFeatures.known("ABC"));
        NativeFeatures.remember(null, f);
        assertNull(NativeFeatures.known(null));
    }

    @Test
    public void theLaunchersUpdateCheckRemembersWhatThePcAdvertised() {
        HostUpdate.check(path -> new HostUpdateFollower.Answer(path.equals("capabilities") ? 200 : 404,
                path.equals("capabilities") ? RUBYLIGHT : null), "PC-1");
        assertTrue(NativeFeatures.known("pc-1").has(NativeFeatures.FILES_UPLOAD));

        HostUpdate.check(path -> new HostUpdateFollower.Answer(404, null), "CLUEHOST");
        assertSame(NativeFeatures.NONE, NativeFeatures.known("cluehost"));
        HostUpdate.forgetAll();
    }
}
