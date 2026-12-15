package com.clue.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.clue.input.HostKeyboard;
import com.clue.input.TextInputNotice;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Text field notices (0x553B): asked for only when the host advertised them and the user wants them. */
public class HostExtensionsTextInputTest {

    private static final class FakeUi implements HostKeyboard.Ui {
        final List<Runnable> posted = new ArrayList<>();
        int shows;

        @Override public void post(Runnable task) { posted.add(task); }
        @Override public boolean keyboardVisible() { return false; }
        @Override public boolean hardwareKeyboard() { return false; }
        @Override public boolean mayOpen() { return true; }
        @Override public void showKeyboard() { shows++; }
        @Override public void hideKeyboard() {}
    }

    private static final class FakeHost implements HostExtensions.Host {
        final List<Integer> sentTypes = new ArrayList<>();
        final List<byte[]> sentPayloads = new ArrayList<>();
        final List<Runnable> uiTasks = new ArrayList<>();
        HostKeyboard keyboard;

        @Override public int sendControlMessage(int messageType, byte[] payload) {
            sentTypes.add(messageType);
            sentPayloads.add(payload);
            return 0;
        }
        @Override public void setFecReports(boolean enabled) {}
        @Override public void setPhaseLockReports(boolean enabled) {}
        @Override public String phaseLockSummary() { return null; }
        @Override public byte[] displayLuminanceReport() { return null; }
        @Override public void runOnUiThread(Runnable task) { uiTasks.add(task); }
        @Override public void onNoticeChanged() {}
        @Override public HostKeyboard hostKeyboard() { return keyboard; }

        void runUi() {
            List<Runnable> tasks = new ArrayList<>(uiTasks);
            uiTasks.clear();
            for (Runnable task : tasks) task.run();
        }
    }

    private static HostCapabilities rubylight(int textInputVersion) {
        return HostCapabilities.of(new int[]{0x5538, 0x5539, HostCapabilities.TEXT_INPUT}, 1, false)
                .withTextInputVersion(textInputVersion);
    }

    private static byte[] raise(int serial) {
        byte[] b = new byte[TextInputNotice.HEADER_BYTES];
        b[0] = 1;
        b[1] = (byte) TextInputNotice.KIND_RAISE;
        b[4] = (byte) serial;
        return b;
    }

    @Test
    public void capabilitiesNeedTheIdAndTheServerinfoVersion() {
        assertTrue(rubylight(1).textInput());
        assertFalse(rubylight(1).textInputElementIds());
        assertTrue(rubylight(2).textInputElementIds());
        assertFalse("not in serverinfo", rubylight(0).textInput());
        assertFalse("not in DESCRIBE", HostCapabilities.of(new int[]{0x5539}, 1, false).withTextInputVersion(2).textInput());
        assertFalse("ClueHost", HostCapabilities.of(null, 0, true).textInput());
        assertFalse(HostCapabilities.NONE.textInput());
    }

    @Test
    public void settingOffAsksNothing() {
        FakeHost host = new FakeHost();
        HostExtensions ext = new HostExtensions(host);
        ext.onStreamStarted(rubylight(2), false);
        assertFalse(host.sentTypes.contains(HostCapabilities.TEXT_INPUT));
        host.runUi();

        // A host that sends notices anyway is ignored
        ext.onControlMessage(HostCapabilities.TEXT_INPUT, raise(1));
        assertTrue(host.uiTasks.isEmpty());
    }

    @Test
    public void hostWithoutTheExtensionGetsNoRequest() {
        FakeHost host = new FakeHost();
        FakeUi ui = new FakeUi();
        host.keyboard = new HostKeyboard(ui);
        HostExtensions ext = new HostExtensions(host);

        ext.onStreamStarted(HostCapabilities.NONE, false);
        ext.onStreamStarted(rubylight(0), false);  // listed in DESCRIBE, missing from serverinfo
        ext.onStreamStarted(HostCapabilities.of(new int[]{0x5538}, 1, false).withTextInputVersion(2), false);
        assertFalse(host.sentTypes.contains(HostCapabilities.TEXT_INPUT));

        ext.onControlMessage(HostCapabilities.TEXT_INPUT, raise(1));
        assertTrue(ui.posted.isEmpty());
    }

    @Test
    public void requestAsksForElementIdsFromVersionTwo() {
        FakeHost host = new FakeHost();
        host.keyboard = new HostKeyboard(new FakeUi());
        HostExtensions ext = new HostExtensions(host);

        ext.onStreamStarted(rubylight(1), false);
        int at = host.sentTypes.indexOf(HostCapabilities.TEXT_INPUT);
        assertArrayEquals(new byte[]{1, 1, 0, 0}, host.sentPayloads.get(at));

        host.sentTypes.clear();
        host.sentPayloads.clear();
        ext.onStreamStarted(rubylight(2), false);
        at = host.sentTypes.indexOf(HostCapabilities.TEXT_INPUT);
        assertArrayEquals(new byte[]{1, 5, 0, 0}, host.sentPayloads.get(at));
    }

    @Test
    public void noticeReachesTheKeyboardOnTheUiThread() {
        FakeHost host = new FakeHost();
        FakeUi ui = new FakeUi();
        host.keyboard = new HostKeyboard(ui);
        HostExtensions ext = new HostExtensions(host);
        ext.onStreamStarted(rubylight(2), false);
        host.runUi();

        ext.onControlMessage(HostCapabilities.TEXT_INPUT, raise(1));
        assertEquals("nothing happens on the callback thread", 0, ui.shows);
        assertEquals(1, ui.posted.size());
        ui.posted.get(0).run();
        assertEquals(1, ui.shows);
    }
}
