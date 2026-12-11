package com.clue.net;

import android.content.Intent;

import com.limelight.BuildConfig;

/**
 * A debug-build-only knob that shows the host-update UI without a host that offers an update:
 * {@code am start ... --es clue_simulate_host_update <version>} on PcView makes every online,
 * paired PC look like it lets this device install {@code <version>}. It is held in memory only
 * (never stored), so it ends with the process. While it is on, Install cannot reach any host
 * ({@link HostUpdateFollower} refuses to run) and every dialog says "Simulated". The reads sit
 * behind {@code BuildConfig.DEBUG}, a compile-time constant, so a release build carries none of it.
 */
public final class HostUpdateSimulation {
    /** --es clue_simulate_host_update &lt;version&gt;; an empty value or "off" turns it off. */
    public static final String EXTRA = "clue_simulate_host_update";

    private static volatile String version;

    private HostUpdateSimulation() {
    }

    /** Reads the extra from PcView's launch intent (debug builds only). */
    public static void readFrom(Intent intent) {
        if (BuildConfig.DEBUG && intent != null && intent.hasExtra(EXTRA)) {
            set(intent.getStringExtra(EXTRA));
        }
    }

    /** Debug builds only: turns it on with {@code value} as the offered version, or off. */
    static void set(String value) {
        if (!BuildConfig.DEBUG) {
            return;
        }
        String v = value == null || "off".equals(value.trim()) ? null : HostUpdate.version(value);
        version = v;
        com.limelight.LimeLog.info(v != null ? "Host update: simulating " + v : "Host update: simulation off");
    }

    /** Whether the simulation is on. Always false in a release build. */
    public static boolean active() {
        return BuildConfig.DEBUG && version != null;
    }

    /**
     * The simulated answer for a PC on {@code currentVersion}: an idle host offering the simulated
     * version. Null when the simulation is off.
     */
    public static HostUpdate answer(String currentVersion) {
        if (!BuildConfig.DEBUG) {
            return null;
        }
        String v = version;
        return v == null ? null
                : new HostUpdate(currentVersion != null ? currentVersion : "", v, "idle", true, null, null, false);
    }
}
