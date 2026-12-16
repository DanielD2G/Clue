package com.clue.net;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads one host field out of a serverinfo answer ({@code <root><Field>value</Field>...}), so the
 * classes in com.clue.net can gate on what the host advertised without adding a getter to
 * {@code NvHTTP} for each field. Plain text fields only; entities are not decoded.
 */
public final class ServerInfoXml {
    private ServerInfoXml() {
    }

    /** The trimmed text of the first {@code <tag>} element, or null when it is missing or the answer is null. */
    public static String field(String serverInfo, String tag) {
        if (serverInfo == null || tag == null || tag.isEmpty()) {
            return null;
        }
        Matcher m = Pattern.compile("<" + Pattern.quote(tag) + "\\s*>([^<]*)</" + Pattern.quote(tag) + "\\s*>")
                .matcher(serverInfo);
        return m.find() ? m.group(1).trim() : null;
    }

    /** Whether the answer carries {@code <tag>} at all, empty or not. */
    public static boolean has(String serverInfo, String tag) {
        if (serverInfo == null || tag == null || tag.isEmpty()) {
            return false;
        }
        return field(serverInfo, tag) != null
                || Pattern.compile("<" + Pattern.quote(tag) + "\\s*/>").matcher(serverInfo).find();
    }

    /** A version field as a number: 0 when it is missing or not a number. */
    public static int version(String serverInfo, String tag) {
        return HostCapabilities.parseVersion(field(serverInfo, tag));
    }
}
