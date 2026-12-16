/*
 * The tag rules (normalize, pick) are translated from Rubylight's Nightjar client,
 * client/app/src/main/java/com/limelight/binding/input/KeyboardLayoutTag.java,
 * https://github.com/RamazanKara/Rubylight
 * Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
 * Modified for Clue: merged with the 0x553E report's encoder, written from Rubylight's
 * docs/control-messages.md, and "und-" tags are refused as well as "und".
 */
package com.clue.input;

import java.nio.charset.StandardCharsets;

/**
 * Rubylight's keyboard layout report, control message 0x553E (docs/control-messages.md in
 * RamazanKara/Rubylight, "0x553E keyboard layout"): 8 bytes and the tag. Version 1, the tag's
 * source (2 for BCP 47), the tag's length (0-64), a reserved byte, a u32 Windows layout id (0 when
 * unknown), then the tag in ASCII.
 *
 * <p>The host maps the keys a client sends without normalizing them with the reported layout,
 * so they land where they are on the device's keyboard. Clue reports a BCP 47 tag such as
 * {@code de-DE}; the host turns it into a Windows layout.
 *
 * <p>The encoder is written from the documented wire format; the tag rules are Nightjar's (see
 * the notice above and {@code ClueClient/NOTICE}).
 */
public final class KeyboardLayoutReport {
    public static final int HEADER_BYTES = 8;
    public static final int MAX_TAG_LENGTH = 64;
    public static final int SOURCE_BCP47 = 2;

    private KeyboardLayoutReport() {}

    /** The report for a tag that {@link #normalize} accepted. */
    public static byte[] encode(String tag) {
        byte[] ascii = tag.getBytes(StandardCharsets.US_ASCII);
        byte[] b = new byte[HEADER_BYTES + ascii.length];
        b[0] = 1;
        b[1] = SOURCE_BCP47;
        b[2] = (byte) ascii.length;
        // b[3] reserved, b[4..7] klid 0: the host reads the layout from the tag
        System.arraycopy(ascii, 0, b, HEADER_BYTES, ascii.length);
        return b;
    }

    /** The report that names no layout: the host goes back to its own. */
    public static byte[] encodeUnknown() {
        return new byte[] {1, 0, 0, 0, 0, 0, 0, 0};
    }

    /** The first candidate that is a usable tag, normalized, or null when none is. */
    public static String pick(String... candidates) {
        for (String candidate : candidates) {
            String tag = normalize(candidate);
            if (tag != null) {
                return tag;
            }
        }
        return null;
    }

    /**
     * A BCP 47 tag the wire can carry, or null. Locale strings such as "de_DE" become "de-DE";
     * "und" (Android's "no language") and anything past 64 ASCII letters, digits and hyphens is
     * no layout.
     */
    public static String normalize(String candidate) {
        if (candidate == null) {
            return null;
        }
        String tag = candidate.trim().replace('_', '-');
        if (tag.isEmpty() || tag.length() > MAX_TAG_LENGTH || tag.equalsIgnoreCase("und")
                || tag.regionMatches(true, 0, "und-", 0, 4)) {
            return null;
        }
        for (int i = 0; i < tag.length(); i++) {
            char c = tag.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-')) {
                return null;
            }
        }
        return tag;
    }
}
