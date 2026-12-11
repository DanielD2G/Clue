package com.clue.ui;

/**
 * App titles as shown to the user. Some hosts pad titles so that clients which sort by name list
 * them first: Rubylight prefixes its session entries ("     Desktop", "  Resume") with spaces and
 * can prefix titles with zero-width characters. The raw title stays in NvApp for sorting and for
 * matching apps by name; only what is displayed is cleaned.
 */
public final class AppNames {
    private AppNames() {
    }

    /** {@code raw} without leading or trailing whitespace and zero-width characters; raw if nothing is left. */
    public static String display(String raw) {
        if (raw == null) {
            return null;
        }
        int start = 0, end = raw.length();
        while (start < end && isPadding(raw.charAt(start))) {
            start++;
        }
        while (end > start && isPadding(raw.charAt(end - 1))) {
            end--;
        }
        if (start == end) {
            return raw;
        }
        return start == 0 && end == raw.length() ? raw : raw.substring(start, end);
    }

    private static boolean isPadding(char ch) {
        switch (ch) {
            case '\u200B': // zero-width space
            case '\u200C': // zero-width non-joiner
            case '\u200D': // zero-width joiner
            case '\u2060': // word joiner
            case '\uFEFF': // zero-width no-break space
                return true;
            default:
                return Character.isWhitespace(ch) || Character.isSpaceChar(ch);
        }
    }
}
