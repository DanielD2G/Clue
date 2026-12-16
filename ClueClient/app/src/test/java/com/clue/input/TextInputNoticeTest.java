package com.clue.input;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TextInputNoticeTest {

    /** A notice as the host writes it (docs/control-messages.md, 0x553B). */
    static byte[] notice(int version, int kind, int serial, String text, int element) {
        byte[] t = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] b = new byte[16 + t.length + (version >= 2 ? 4 : 0)];
        b[0] = (byte) version;
        b[1] = (byte) kind;
        b[2] = 4;  // email
        b[3] = 1;  // sensitive
        putU32(b, 4, serial);
        b[8] = (byte) 0xFF; b[9] = (byte) 0xFF;
        b[10] = (byte) 0xFF; b[11] = (byte) 0xFF;
        b[12] = (byte) t.length;
        b[13] = (byte) (t.length >>> 8);
        System.arraycopy(t, 0, b, 16, t.length);
        if (version >= 2) {
            putU32(b, 16 + t.length, element);
        }
        return b;
    }

    private static void putU32(byte[] b, int off, int v) {
        for (int i = 0; i < 4; i++) b[off + i] = (byte) (v >>> (8 * i));
    }

    @Test
    public void requestMatchesTheWireFormat() {
        assertArrayEquals(new byte[]{1, 1, 0, 0}, TextInputNotice.encodeRequest(true, false));
        assertArrayEquals(new byte[]{1, 5, 0, 0}, TextInputNotice.encodeRequest(true, true));
        assertArrayEquals("off asks for nothing", new byte[]{1, 0, 0, 0}, TextInputNotice.encodeRequest(false, true));
        assertEquals(TextInputNotice.REQUEST_BYTES, TextInputNotice.encodeRequest(true, true).length);
    }

    @Test
    public void readsAVersionOneNotice() {
        byte[] b = notice(1, TextInputNotice.KIND_RAISE, 7, "", 0);
        assertTrue(TextInputNotice.valid(b));
        assertEquals(TextInputNotice.KIND_RAISE, TextInputNotice.kind(b));
        assertEquals(7, TextInputNotice.serial(b));
        assertEquals("version 1 names no element", 0, TextInputNotice.element(b));
    }

    @Test
    public void readsTheElementAfterTheText() {
        byte[] b = notice(2, TextInputNotice.KIND_UPDATE, 0x80000001, "héllo", 0xCAFEBABE);
        assertTrue(TextInputNotice.valid(b));
        assertEquals(TextInputNotice.KIND_UPDATE, TextInputNotice.kind(b));
        assertEquals(0x80000001, TextInputNotice.serial(b));
        assertEquals(0xCAFEBABE, TextInputNotice.element(b));
    }

    @Test
    public void ignoresBytesPastTheFieldsItKnows() {
        byte[] b = notice(2, TextInputNotice.KIND_RAISE, 1, "", 42);
        byte[] longer = java.util.Arrays.copyOf(b, b.length + 9);
        assertTrue(TextInputNotice.valid(longer));
        assertEquals(42, TextInputNotice.element(longer));
    }

    @Test
    public void aVersionTwoNoticeCutShortNamesNoElement() {
        byte[] b = notice(2, TextInputNotice.KIND_RAISE, 1, "", 42);
        byte[] cut = java.util.Arrays.copyOf(b, 18);
        assertTrue(TextInputNotice.valid(cut));
        assertEquals(0, TextInputNotice.element(cut));
    }

    @Test
    public void rejectsWhatItCannotRead() {
        assertFalse(TextInputNotice.valid(null));
        assertFalse(TextInputNotice.valid(new byte[15]));
        assertFalse("version 0", TextInputNotice.valid(notice(0, 1, 1, "", 0)));
        assertFalse("version 3", TextInputNotice.valid(notice(3, 1, 1, "", 0)));
        assertFalse("kind 3", TextInputNotice.valid(notice(1, 3, 1, "", 0)));
    }

    @Test
    public void serialsCompareAcrossTheWrap() {
        assertTrue(TextInputNotice.newer(2, 1));
        assertFalse(TextInputNotice.newer(1, 1));
        assertFalse(TextInputNotice.newer(1, 2));
        assertTrue(TextInputNotice.newer(0, 0xFFFFFFFF));
    }
}
