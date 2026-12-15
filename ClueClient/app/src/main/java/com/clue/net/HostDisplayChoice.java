package com.clue.net;

import java.util.Locale;

/**
 * CLUE: what the PC's displays do for one launch, and the Windows scale of the stream's virtual
 * display, on a host that takes them (Rubylight's {@code hostDisplay} and {@code rlDisplayScale}
 * launch parameters, docs/configuration.md "Display choice from the client" and
 * docs/control-messages.md in RamazanKara/Rubylight). Implemented from that documented wire format.
 *
 * <p>Gated on what the host advertised in /serverinfo, never on its name: {@code VirtualDisplayCapable}
 * true, {@code VirtualDisplayDriverReady} not false, and {@code DisplayScaleVersion} at least 1.
 * {@code DisplayScaleVersion} is the field that says the host reads {@code rlDisplayScale}; every
 * host that lists it also reads {@code hostDisplay}, which came earlier. ClueHost (Vibepollo)
 * lists {@code VirtualDisplayCapable} but not {@code DisplayScaleVersion}, so it gets neither
 * parameter, and Sunshine and GFE list neither.
 *
 * <p>The default is {@link #HOST}: nothing is sent and the host's own settings decide, as before.
 */
public final class HostDisplayChoice {
    /** The host decides (no parameter). */
    public static final String HOST = null;
    /** A virtual display, and the PC's other displays switch off for the stream. */
    public static final String EXCLUSIVE = "exclusive";
    /** A virtual display beside the PC's displays, made the primary display. */
    public static final String EXTENDED_PRIMARY = "extended_primary";
    /** A virtual display beside the PC's displays; the primary display stays. */
    public static final String EXTENDED = "extended";
    /** No virtual display: the stream shows the PC's own monitor. */
    public static final String PHYSICAL = "physical";

    /** The arrangements Clue offers, in menu order after "the PC's setting". */
    public static final String[] ARRANGEMENTS = {EXCLUSIVE, EXTENDED_PRIMARY, EXTENDED, PHYSICAL};

    /** The Windows scales the host accepts, in percent. Anything else makes it refuse the launch. */
    public static final int[] SCALES = {100, 125, 150, 175, 200, 225, 250, 300, 350, 400, 450, 500};

    private HostDisplayChoice() {
    }

    /**
     * Whether the host takes a display choice and scale, from its serverinfo fields (null when
     * absent).
     */
    public static boolean advertised(String virtualDisplayCapable, String driverReady, String displayScaleVersion) {
        return isTrue(virtualDisplayCapable) && !isFalse(driverReady)
                && HostCapabilities.parseVersion(displayScaleVersion) >= 1;
    }

    /** A stored arrangement: one of {@link #ARRANGEMENTS}, or {@link #HOST} for anything else. */
    public static String arrangement(String stored) {
        if (stored == null) {
            return HOST;
        }
        for (String a : ARRANGEMENTS) {
            if (a.equals(stored)) {
                return a;
            }
        }
        return HOST;
    }

    /** A stored scale: one of {@link #SCALES}, or 0 (the host decides) for anything else. */
    public static int scale(int stored) {
        for (int s : SCALES) {
            if (s == stored) {
                return s;
            }
        }
        return 0;
    }

    /**
     * The launch and resume query parameters for this choice, or "" when the host did not
     * advertise them or nothing was chosen. The scale is left out for {@link #PHYSICAL}, since
     * the host ignores it on a physical display and the PC's monitor is never rescaled.
     */
    public static String launchParameters(boolean advertised, String arrangement, int scale) {
        if (!advertised) {
            return "";
        }
        String a = arrangement(arrangement);
        int s = scale(scale);
        StringBuilder sb = new StringBuilder();
        if (a != null) {
            sb.append("&hostDisplay=").append(a);
        }
        if (s != 0 && !PHYSICAL.equals(a)) {
            sb.append("&rlDisplayScale=").append(s);
        }
        return sb.toString();
    }

    private static boolean isTrue(String v) {
        if (v == null) {
            return false;
        }
        String t = v.trim().toLowerCase(Locale.ROOT);
        return t.equals("true") || t.equals("1");
    }

    private static boolean isFalse(String v) {
        if (v == null) {
            return false;
        }
        String t = v.trim().toLowerCase(Locale.ROOT);
        return t.equals("false") || t.equals("0");
    }
}
