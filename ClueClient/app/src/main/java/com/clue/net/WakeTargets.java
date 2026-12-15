package com.clue.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Every adapter that can wake a PC, from Rubylight's native API {@code GET /api/native/v1/wake}
 * (feature {@code wake}, docs/native-api.md "Wake targets" in RamazanKara/Rubylight): each physical
 * adapter's MAC, connected or not, and each adapter's IPv4 subnet-directed broadcast address. The
 * host's documentation asks clients to send the magic packet to all of them, on top of the
 * serverinfo MAC. Clue reads them while the PC is online and keeps them per PC
 * ({@code com.clue.launcher.WakeTargetsStore}); the sender adds them to what it already sends.
 * Hosts without the feature (ClueHost, Sunshine) have none, and waking works as before.
 */
public final class WakeTargets {
    public static final WakeTargets NONE = new WakeTargets(Collections.emptyList(), Collections.emptyList());
    /** At most this many of each are kept, so a strange answer cannot make a wake send thousands of packets. */
    static final int MAX_ENTRIES = 16;

    private static final Pattern MAC = Pattern.compile("([0-9a-f]{2}[:-]){5}[0-9a-f]{2}");
    private static final Pattern IPV4 = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})");

    /** MACs in {@code aa:bb:cc:dd:ee:ff} form, without duplicates. */
    public final List<String> macs;
    /** IPv4 broadcast addresses, without duplicates. */
    public final List<String> broadcasts;

    WakeTargets(List<String> macs, List<String> broadcasts) {
        this.macs = Collections.unmodifiableList(macs);
        this.broadcasts = Collections.unmodifiableList(broadcasts);
    }

    public boolean isEmpty() {
        return macs.isEmpty() && broadcasts.isEmpty();
    }

    /** Parses a {@code GET /wake} answer; null when it is not one (no {@code targets} array). */
    public static WakeTargets parse(String json) {
        if (json == null) {
            return null;
        }
        JsonElement targets;
        try {
            JsonElement root = JsonParser.parseString(json);
            targets = root.isJsonObject() ? root.getAsJsonObject().get("targets") : null;
        } catch (RuntimeException e) {
            return null;
        }
        if (targets == null || !targets.isJsonArray()) {
            return null;
        }
        Set<String> macs = new LinkedHashSet<>();
        Set<String> broadcasts = new LinkedHashSet<>();
        for (JsonElement t : (JsonArray) targets) {
            if (!t.isJsonObject()) {
                continue;
            }
            JsonObject target = t.getAsJsonObject();
            String mac = mac(string(target.get("mac")));
            if (mac != null && macs.size() < MAX_ENTRIES) {
                macs.add(mac);
            }
            JsonElement list = target.get("broadcasts");
            if (list != null && list.isJsonArray()) {
                for (JsonElement b : (JsonArray) list) {
                    String address = broadcast(string(b));
                    if (address != null && broadcasts.size() < MAX_ENTRIES) {
                        broadcasts.add(address);
                    }
                }
            }
        }
        return new WakeTargets(new ArrayList<>(macs), new ArrayList<>(broadcasts));
    }

    /** Whether a native {@code /capabilities} answer lists {@code wake}. */
    public static boolean offered(String capabilitiesJson) {
        return NativeCapabilities.lists(capabilitiesJson, "wake");
    }

    /** A MAC in lower case with colons, or null when it is not a MAC or is all zeros or all ones. */
    static String mac(String raw) {
        if (raw == null) {
            return null;
        }
        String m = raw.trim().toLowerCase(Locale.ROOT);
        if (!MAC.matcher(m).matches()) {
            return null;
        }
        m = m.replace('-', ':');
        if (m.equals("00:00:00:00:00:00") || m.equals("ff:ff:ff:ff:ff:ff")) {
            return null;
        }
        return m;
    }

    /** A dotted IPv4 address, or null. 0.0.0.0 is not one. */
    static String broadcast(String raw) {
        if (raw == null) {
            return null;
        }
        java.util.regex.Matcher m = IPV4.matcher(raw.trim());
        if (!m.matches()) {
            return null;
        }
        for (int i = 1; i <= 4; i++) {
            if (Integer.parseInt(m.group(i)) > 255) {
                return null;
            }
        }
        String a = raw.trim();
        return a.equals("0.0.0.0") ? null : a;
    }

    // ---------- storage form ----------

    /** One line for a preference: the MACs, a '|', then the broadcasts, each list comma-separated. */
    public String encode() {
        return String.join(",", macs) + "|" + String.join(",", broadcasts);
    }

    /** Reads {@link #encode}'s line; {@link #NONE} for null or anything unreadable. */
    public static WakeTargets decode(String line) {
        if (line == null) {
            return NONE;
        }
        int bar = line.indexOf('|');
        if (bar < 0) {
            return NONE;
        }
        Set<String> macs = new LinkedHashSet<>();
        for (String s : line.substring(0, bar).split(",")) {
            String mac = mac(s);
            if (mac != null && macs.size() < MAX_ENTRIES) macs.add(mac);
        }
        Set<String> broadcasts = new LinkedHashSet<>();
        for (String s : line.substring(bar + 1).split(",")) {
            String b = broadcast(s);
            if (b != null && broadcasts.size() < MAX_ENTRIES) broadcasts.add(b);
        }
        return new WakeTargets(new ArrayList<>(macs), new ArrayList<>(broadcasts));
    }

    /** {@code primary} (the serverinfo MAC) first, then the other MACs, without duplicates. */
    public List<String> macsWith(String primary) {
        Set<String> all = new LinkedHashSet<>();
        String p = mac(primary);
        if (p != null) {
            all.add(p);
        }
        all.addAll(macs);
        return new ArrayList<>(all);
    }

    private static String string(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
