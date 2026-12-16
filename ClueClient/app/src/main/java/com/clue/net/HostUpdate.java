/*
 * Translated from Rubylight's Nightjar client, client/protocol/native-api/src/power.rs (Update:
 * in_progress, gave_up, failure, offered, update_arrived) and
 * client/protocol/policy/src/http/capabilities.rs (update_offered),
 * https://github.com/RamazanKara/Rubylight
 * Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
 * Modified for Clue: translated from Rust to Java; an unknown phase counts as in progress; Install
 * is offered only while nothing is in progress; the host's strings are cleaned and cut to a length
 * limit; a per-PC cache of the last answer is added.
 */
package com.clue.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The host's own updater as Rubylight's native API reports it ({@code GET /api/native/v1/update}),
 * and whether this device may install from Clue. Clue offers an update only where the host lists
 * {@code "update"} in {@code /capabilities} (it installs its own updates) and grants this device Host
 * control. Hosts without the native API, and ClueHost, list no {@code "update"}, so nothing shows
 * there. Any missing or unreadable answer means "nothing to show".
 */
public final class HostUpdate {
    /** Longest host sentence shown (an error, a reason, who the install waits for). */
    public static final int MAX_TEXT = 200;
    /** Longest version string accepted; a longer one is no version at all. */
    public static final int MAX_VERSION = 40;

    // A version is shown as plain text, so only the characters a version uses are accepted
    private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z.+_-]{1,40}");

    /** The running host's version, cleaned; empty when unknown. */
    public final String currentVersion;
    /** The newest release the host's last check found, without a leading "v"; null when none. */
    public final String latestVersion;
    /** idle, waiting, downloading, ready, installing, failed, or a phase from a newer host. */
    public final String phase;
    public final boolean installSupported;
    /** Why the last check or install failed, cleaned; null when it did not. */
    public final String error;
    /** The stream that holds the install back, in the host's words; null when none. */
    public final String waitingFor;
    public final boolean installNow;

    HostUpdate(String currentVersion, String latestVersion, String phase, boolean installSupported,
               String error, String waitingFor, boolean installNow) {
        this.currentVersion = currentVersion;
        this.latestVersion = latestVersion;
        this.phase = phase;
        this.installSupported = installSupported;
        this.error = error;
        this.waitingFor = waitingFor;
        this.installNow = installNow;
    }

    /**
     * Whether a {@code /capabilities} answer lets this device install the host's updates: the
     * {@code "update"} feature is listed and {@code permissions.host_control} is true. False for
     * anything else, including null or an unreadable body.
     */
    public static boolean allowsInstall(String capabilitiesJson) {
        JsonObject root = object(capabilitiesJson);
        if (root == null) {
            return false;
        }
        JsonElement features = root.get("features");
        boolean listed = false;
        if (features != null && features.isJsonArray()) {
            for (JsonElement f : (JsonArray) features) {
                if (f.isJsonPrimitive() && f.getAsJsonPrimitive().isString() && "update".equals(f.getAsString())) {
                    listed = true;
                    break;
                }
            }
        }
        JsonElement perms = root.get("permissions");
        return listed && perms != null && perms.isJsonObject()
                && isTrue(perms.getAsJsonObject().get("host_control"));
    }

    /** Parses a {@code GET /update} answer (also the 202 of an install). Null when it is not one. */
    public static HostUpdate parse(String json) {
        JsonObject o = object(json);
        if (o == null || !o.has("current_version") || !o.has("phase")) {
            return null;
        }
        String current = version(string(o, "current_version"));
        String latest = version(string(o, "latest_version"));
        String phase = string(o, "phase");
        return new HostUpdate(current != null ? current : "", latest,
                phase != null ? phase.trim().toLowerCase(Locale.ROOT) : "",
                isTrue(o.get("install_supported")),
                text(string(o, "error")), text(string(o, "waiting_for")), isTrue(o.get("install_now")));
    }

    /** An update is queued, downloading or installing; an unknown phase from a newer host counts. */
    public boolean inProgress() {
        return !phase.isEmpty() && !"idle".equals(phase) && !"failed".equals(phase);
    }

    /** The version there is to install, or null: the host can install it and it is not the running one. */
    public String offered() {
        return installSupported && latestVersion != null && !arrived(currentVersion, latestVersion)
                ? latestVersion : null;
    }

    /** Whether Clue offers Install: there is a version to install and nothing is under way. */
    public boolean installable() {
        return offered() != null && !inProgress();
    }

    /** Whether the updater failed (its words are {@link #error}, possibly null). */
    public boolean failed() {
        return "failed".equals(phase);
    }

    /** Following an install to {@code target}, after the PC went away: back with nothing under way, not on it. */
    public boolean gaveUp(String target) {
        return !inProgress() && !arrived(currentVersion, target);
    }

    /** Whether {@code running} is {@code target}: both trimmed, each without one leading "v". */
    public static boolean arrived(String running, String target) {
        return running != null && target != null && bare(running).equals(bare(target)) && !bare(target).isEmpty();
    }

    private static String bare(String v) {
        String t = v.trim();
        return t.startsWith("v") || t.startsWith("V") ? t.substring(1) : t;
    }

    /** A version from the host, or null when it is missing or not shaped like one. */
    static String version(String raw) {
        if (raw == null) {
            return null;
        }
        String v = bare(raw);
        return VERSION.matcher(v).matches() ? v : null;
    }

    /**
     * A sentence from the host as plain text: control characters become spaces, runs of spaces
     * collapse, and it is cut to {@link #MAX_TEXT} with an ellipsis. Null when empty.
     */
    public static String text(String raw) {
        if (raw == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), MAX_TEXT + 1));
        boolean space = false;
        for (int i = 0; i < raw.length() && sb.length() <= MAX_TEXT; i++) {
            char ch = raw.charAt(i);
            if (Character.isWhitespace(ch) || Character.isISOControl(ch)
                    || Character.getType(ch) == Character.FORMAT) {
                space = sb.length() > 0;
                continue;
            }
            if (space) {
                sb.append(' ');
                space = false;
            }
            sb.append(ch);
        }
        if (sb.length() == 0) {
            return null;
        }
        if (sb.length() > MAX_TEXT) {
            sb.setLength(MAX_TEXT - 1);
            sb.append('…');
        }
        return sb.toString();
    }

    /**
     * The host's words from an error answer ({@code {"error": {"code", "message"}}}): its message,
     * cleaned, or null when the body has none.
     */
    public static String errorMessage(String json) {
        JsonObject o = object(json);
        JsonElement e = o != null ? o.get("error") : null;
        return e != null && e.isJsonObject() ? text(string(e.getAsJsonObject(), "message")) : null;
    }

    /** The code of an error answer, or null. */
    public static String errorCode(String json) {
        JsonObject o = object(json);
        JsonElement e = o != null ? o.get("error") : null;
        return e != null && e.isJsonObject() ? string(e.getAsJsonObject(), "code") : null;
    }

    private static JsonObject object(String json) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement root = JsonParser.parseString(json);
            return root.isJsonObject() ? root.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static boolean isTrue(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    // ---------- asking a PC ----------

    /** GETs a native API path ({@code capabilities}, {@code update}); throws when the host could not be asked. */
    public interface Requester {
        HostUpdateFollower.Answer get(String path) throws java.io.IOException;
    }

    /**
     * Asks a PC, blocking (never on the UI thread): its capabilities and, only when they let this
     * device install, its updater. Remembers and returns the answer, or null (also remembered) when
     * there is nothing to show: no native API, no {@code "update"}, no Host control, an unreadable
     * answer, or the host not answering. Under the debug simulation the capabilities are not asked.
     */
    public static HostUpdate check(Requester host, String uuid) {
        HostUpdate result = null;
        try {
            if (HostUpdateSimulation.active()) {
                HostUpdate real = parse(body(host.get("update")));
                result = HostUpdateSimulation.answer(real != null ? real.currentVersion : null);
            } else {
                HostUpdateFollower.Answer caps = host.get("capabilities");
                // The same answer gates the image clipboard and file transfer in a stream
                if (caps != null) {
                    NativeFeatures.remember(uuid, NativeFeatures.fromAnswer(caps.code, caps.body));
                }
                if (allowsInstall(body(caps))) {
                    result = parse(body(host.get("update")));
                }
            }
        } catch (java.io.IOException | RuntimeException e) {
            result = null;
        }
        if (result != null && !result.worthShowing()) {
            result = null;
        }
        remember(uuid, result);
        return result;
    }

    private static String body(HostUpdateFollower.Answer a) {
        return a != null && a.code >= 200 && a.code < 300 ? a.body : null;
    }

    // ---------- what each PC last said, for this process ----------

    private static final Map<String, HostUpdate> KNOWN = new HashMap<>();
    private static final Map<String, Boolean> CHECKED = new HashMap<>();

    /**
     * Whether to ask this PC now: once per PC per launch, or again when {@code again} (the PCs page
     * opening). Marks it asked.
     */
    public static synchronized boolean shouldCheck(String uuid, boolean again) {
        if (uuid == null) {
            return false;
        }
        String key = uuid.toLowerCase(Locale.ROOT);
        if (!again && CHECKED.containsKey(key)) {
            return false;
        }
        CHECKED.put(key, Boolean.TRUE);
        return true;
    }

    /** Records what the PC said; null forgets it (nothing to show). */
    public static synchronized void remember(String uuid, HostUpdate update) {
        if (uuid == null) {
            return;
        }
        String key = uuid.toLowerCase(Locale.ROOT);
        if (update == null) {
            KNOWN.remove(key);
        } else {
            KNOWN.put(key, update);
        }
    }

    /** What the PC last said in this process, or null (nothing to show). */
    public static synchronized HostUpdate known(String uuid) {
        return uuid == null ? null : KNOWN.get(uuid.toLowerCase(Locale.ROOT));
    }

    /** What an accepted install to {@code version} looks like until the host says more: installing now. */
    public static HostUpdate installing(HostUpdate known, String version) {
        String current = known != null ? known.currentVersion : "";
        return new HostUpdate(current, version(version), "installing", true, null, null, true);
    }

    /** Whether the PC's entry shows at all: something to install, or an update under way or failed. */
    public boolean worthShowing() {
        return offered() != null || inProgress();
    }

    /** For tests. */
    static synchronized void forgetAll() {
        KNOWN.clear();
        CHECKED.clear();
    }
}
