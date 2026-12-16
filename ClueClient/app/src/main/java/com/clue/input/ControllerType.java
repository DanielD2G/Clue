package com.clue.input;

import com.limelight.nvstream.jni.MoonBridge;

/**
 * CLUE: the kind of controller the PC is told each pad is (Settings › Controller, "The PC sees").
 * The host makes a virtual pad of that kind (Sunshine and its forks: an Xbox 360 pad, a DualShock 4
 * or DualSense, or on Linux a Switch Pro), so it decides the button prompts games show and whether
 * the PC gets motion and a touchpad.
 *
 * Automatic keeps Moonlight's rule: the pad's own brand, except that a pad with motion sensors that
 * isn't a PlayStation one goes as "unknown", so the host makes a DualShock 4 for its motion (and a
 * Switch Pro Controller shows PlayStation prompts). Choosing Xbox gives Xbox prompts and the widest
 * game support; the PC then gets no motion from the pad, but gyro aiming, which runs here, still works.
 */
public final class ControllerType {
    public static final String PREF = "clue_controller_type";
    public static final String AUTO = "auto";
    public static final String XBOX = "xbox";
    public static final String PLAYSTATION = "playstation";
    public static final String NINTENDO = "nintendo";
    public static final String[] VALUES = {AUTO, XBOX, PLAYSTATION, NINTENDO};

    private ControllerType() {
    }

    /**
     * What the PC is told: {@code choice} ({@link #VALUES}, anything else is {@link #AUTO}), for a pad
     * detected as {@code detected} (a {@code MoonBridge.LI_CTYPE_*}) that does or doesn't report
     * motion to the PC.
     */
    public static byte reported(String choice, byte detected, boolean motion) {
        if (XBOX.equals(choice)) {
            return MoonBridge.LI_CTYPE_XBOX;
        }
        if (PLAYSTATION.equals(choice)) {
            return MoonBridge.LI_CTYPE_PS;
        }
        if (NINTENDO.equals(choice)) {
            return MoonBridge.LI_CTYPE_NINTENDO;
        }
        return motion && detected != MoonBridge.LI_CTYPE_PS ? MoonBridge.LI_CTYPE_UNKNOWN : detected;
    }

    /**
     * The capabilities ({@code MoonBridge.LI_CCAP_*}) the PC is told for {@code choice}. An Xbox pad
     * has no motion sensors or touchpad, and a host that sees either makes a DualSense whatever the
     * kind (Rubylight, Vibepollo), so Xbox leaves them out.
     */
    public static short capabilities(String choice, short capabilities) {
        if (XBOX.equals(choice)) {
            return (short) (capabilities & ~(MoonBridge.LI_CCAP_ACCEL | MoonBridge.LI_CCAP_GYRO | MoonBridge.LI_CCAP_TOUCHPAD));
        }
        return capabilities;
    }

    /**
     * Whether the PC makes a PlayStation pad from one that isn't (it does for "unknown" only when the
     * pad reports motion; otherwise it makes an Xbox pad): Select + LB then clicks its
     * touchpad (Moonlight's clickpad emulation).
     */
    public static boolean emulatesClickpad(byte reported, byte detected, boolean motion) {
        return detected != MoonBridge.LI_CTYPE_PS
                && (reported == MoonBridge.LI_CTYPE_PS || (reported == MoonBridge.LI_CTYPE_UNKNOWN && motion));
    }
}
