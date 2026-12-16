package com.clue.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.clue.input.KeyboardLayoutReport;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** The keyboard layout report (0x553E): sent only to a host that takes it, once per layout. */
public class HostExtensionsKeyboardLayoutTest {

    private static final class FakeHost implements HostExtensions.Host {
        final List<Integer> sentTypes = new ArrayList<>();
        final List<byte[]> sentPayloads = new ArrayList<>();
        String tag;
        int result;

        @Override public int sendControlMessage(int messageType, byte[] payload) {
            sentTypes.add(messageType);
            sentPayloads.add(payload);
            return result;
        }
        @Override public void setFecReports(boolean enabled) {}
        @Override public void setPhaseLockReports(boolean enabled) {}
        @Override public String phaseLockSummary() { return null; }
        @Override public byte[] displayLuminanceReport() { return null; }
        @Override public void runOnUiThread(Runnable task) {}
        @Override public void onNoticeChanged() {}
        @Override public String keyboardLayoutTag() { return tag; }

        List<byte[]> layouts() {
            List<byte[]> out = new ArrayList<>();
            for (int i = 0; i < sentTypes.size(); i++) {
                if (sentTypes.get(i) == HostCapabilities.KEYBOARD_LAYOUT) out.add(sentPayloads.get(i));
            }
            return out;
        }
    }

    private static HostCapabilities rubylight(int keyboardLayoutVersion) {
        return HostCapabilities.of(new int[]{0x5538, 0x5539, HostCapabilities.KEYBOARD_LAYOUT}, 1, false)
                .withKeyboardLayoutVersion(keyboardLayoutVersion);
    }

    @Test
    public void capabilitiesNeedTheIdAndTheServerinfoVersion() {
        assertTrue(rubylight(1).keyboardLayout());
        assertFalse("not in serverinfo", rubylight(0).keyboardLayout());
        assertFalse("not in DESCRIBE",
                HostCapabilities.of(new int[]{0x5539}, 1, false).withKeyboardLayoutVersion(1).keyboardLayout());
        assertFalse("ClueHost", HostCapabilities.of(null, 0, true).keyboardLayout());
        assertFalse(HostCapabilities.NONE.keyboardLayout());
    }

    @Test
    public void reportsTheLayoutAtStreamStart() {
        FakeHost host = new FakeHost();
        host.tag = "de-DE";
        new HostExtensions(host).onStreamStarted(rubylight(1), false);
        assertEquals(1, host.layouts().size());
        assertArrayEquals(KeyboardLayoutReport.encode("de-DE"), host.layouts().get(0));
    }

    @Test
    public void settingOffOrNoKeyboardSendsNothing() {
        FakeHost host = new FakeHost();  // keyboardLayoutTag() null: the setting is off or no keyboard
        HostExtensions ext = new HostExtensions(host);
        ext.onStreamStarted(rubylight(1), false);
        ext.reportKeyboardLayout();
        assertTrue(host.layouts().isEmpty());
    }

    @Test
    public void hostWithoutTheExtensionGetsNothing() {
        FakeHost host = new FakeHost();
        host.tag = "de-DE";
        HostExtensions ext = new HostExtensions(host);
        ext.onStreamStarted(HostCapabilities.NONE, false);
        ext.onStreamStarted(rubylight(0), false);
        ext.onStreamStarted(HostCapabilities.of(null, 0, true).withKeyboardLayoutVersion(1), false);
        ext.reportKeyboardLayout();
        assertTrue(host.layouts().isEmpty());
    }

    @Test
    public void reportsOnlyChangesAndGoesBackWhenTheKeyboardLeaves() {
        FakeHost host = new FakeHost();
        host.tag = "de-DE";
        HostExtensions ext = new HostExtensions(host);
        ext.onStreamStarted(rubylight(1), false);
        ext.reportKeyboardLayout();
        assertEquals("the same layout is not sent again", 1, host.layouts().size());

        host.tag = "fr-FR";
        ext.reportKeyboardLayout();
        assertArrayEquals(KeyboardLayoutReport.encode("fr-FR"), host.layouts().get(1));

        host.tag = null;
        ext.reportKeyboardLayout();
        assertArrayEquals(KeyboardLayoutReport.encodeUnknown(), host.layouts().get(2));
        ext.reportKeyboardLayout();
        assertEquals(3, host.layouts().size());
    }

    @Test
    public void aNewStreamReportsAgainAndAFailedSendIsRetried() {
        FakeHost host = new FakeHost();
        host.tag = "de-DE";
        HostExtensions ext = new HostExtensions(host);
        ext.onStreamStarted(rubylight(1), false);
        ext.onStreamStarted(rubylight(1), false);
        assertEquals(2, host.layouts().size());

        host.result = -2;
        ext.onStreamStarted(rubylight(1), false);
        host.result = 0;
        ext.reportKeyboardLayout();
        assertEquals(4, host.layouts().size());
    }
}
