package com.clue.input;

/**
 * Rubylight's text input message, control message 0x553B (docs/control-messages.md in
 * RamazanKara/Rubylight, "0x553B text input").
 *
 * <p>The client asks with a 4-byte request: version 1, flags (bit 0 raise and lower notices,
 * bit 1 the text around the cursor, bit 2 element ids from a {@code TextInputVersion} 2 host),
 * then the most text it takes as a little-endian u16. Clue never asks for the text around the
 * cursor, so it sends 0 there.
 *
 * <p>The host answers with notices of 16 bytes, then {@code text_len} bytes of text, then from
 * version 2 the focused element's id as a u32: version, kind (0 lower, 1 raise, 2 update),
 * input type, flags, a u32 serial that grows by one per notice, the selection (two u16), the
 * text length (u16) and a reserved u16. A reader takes the fields it knows and ignores any bytes
 * after them.
 *
 * <p>Reimplemented from the documented wire format. The readers take the payload as it arrived
 * and allocate nothing, so they can run on the control callback thread.
 */
public final class TextInputNotice {
    public static final int REQUEST_BYTES = 4;
    public static final int HEADER_BYTES = 16;

    public static final int KIND_LOWER = 0;
    public static final int KIND_RAISE = 1;
    public static final int KIND_UPDATE = 2;

    private static final int FLAG_NOTICES = 1;
    private static final int FLAG_ELEMENT_IDS = 1 << 2;

    private TextInputNotice() {}

    /**
     * The request that turns notices on (or off).
     *
     * @param elementIds ask for the focused element's id too (a {@code TextInputVersion} 2 host)
     */
    public static byte[] encodeRequest(boolean enabled, boolean elementIds) {
        int flags = 0;
        if (enabled) {
            flags |= FLAG_NOTICES;
            if (elementIds) {
                flags |= FLAG_ELEMENT_IDS;
            }
        }
        // version 1, flags, max_text 0: no text around the cursor
        return new byte[] {1, (byte) flags, 0, 0};
    }

    /** Whether {@code payload} is a notice Clue can read: version 1 or 2, a known kind. */
    public static boolean valid(byte[] payload) {
        if (payload == null || payload.length < HEADER_BYTES) {
            return false;
        }
        int version = payload[0] & 0xFF;
        return (version == 1 || version == 2) && (payload[1] & 0xFF) <= KIND_UPDATE;
    }

    /** The kind of a {@link #valid} notice: lower, raise or update. */
    public static int kind(byte[] payload) {
        return payload[1] & 0xFF;
    }

    /** The serial of a {@link #valid} notice, as a signed int; compare with {@link #newer}. */
    public static int serial(byte[] payload) {
        return u32(payload, 4);
    }

    /**
     * The focused element's id of a {@link #valid} notice, or 0 when the notice names none
     * (version 1, a lower, or one cut short).
     */
    public static int element(byte[] payload) {
        if ((payload[0] & 0xFF) < 2) {
            return 0;
        }
        int textLength = (payload[12] & 0xFF) | (payload[13] & 0xFF) << 8;
        int at = HEADER_BYTES + textLength;
        if (payload.length < at + 4) {
            return 0;
        }
        return u32(payload, at);
    }

    /** Whether serial {@code next} comes after {@code last}, across the u32 wrap. */
    public static boolean newer(int next, int last) {
        return next - last > 0;
    }

    private static int u32(byte[] b, int off) {
        return (b[off] & 0xFF) | (b[off + 1] & 0xFF) << 8 | (b[off + 2] & 0xFF) << 16 | (b[off + 3] & 0xFF) << 24;
    }
}
