package com.clue.input;

import android.content.SharedPreferences;

import com.limelight.nvstream.input.ControllerPacket;

/**
 * The actions controller shortcuts run, their defaults and how they are stored. Each action has
 * one preference: absent means its default, an empty string means not set, anything else is
 * {@link Shortcut#encode}. The stream reads them once as it starts (PreferenceConfiguration).
 */
public final class Shortcuts {
    /** Open Clue's game menu. */
    public static final int MENU = 0;
    /** Toggle mouse emulation (the sticks and A / B drive the PC's mouse). */
    public static final int MOUSE = 1;
    /** Quit the stream, once the buttons are released. */
    public static final int QUIT = 2;
    public static final int COUNT = 3;

    public static final String[] KEYS = {"clue_shortcut_menu", "clue_shortcut_mouse", "clue_shortcut_quit"};

    /** Start, tap then hold 0.75 s: Artemis' game menu combo. */
    public static final Shortcut DEFAULT_MENU = new Shortcut(ControllerPacket.PLAY_FLAG, Shortcut.TAP_HOLD, 750);
    /** Start + Select + LB + RB together: Moonlight's quit combo. */
    public static final Shortcut DEFAULT_QUIT = new Shortcut(ControllerPacket.PLAY_FLAG | ControllerPacket.BACK_FLAG
            | ControllerPacket.LB_FLAG | ControllerPacket.RB_FLAG, Shortcut.TOGETHER, 0);

    private Shortcuts() {
    }

    /** The default of an action (null: not set). */
    public static Shortcut defaultFor(int action) {
        switch (action) {
            case MENU:
                return DEFAULT_MENU;
            case QUIT:
                return DEFAULT_QUIT;
            default:
                return null;
        }
    }

    /** An action's shortcut from its stored text (null: absent, so the default). */
    public static Shortcut fromStored(int action, String stored) {
        if (stored == null) {
            return defaultFor(action);
        }
        if (stored.isEmpty()) {
            return null;
        }
        Shortcut s = Shortcut.decode(stored);
        return s != null ? s : defaultFor(action); // unreadable: as if never set
    }

    /** What to store for {@code s} (null: not set). */
    public static String toStored(Shortcut s) {
        return s != null ? s.encode() : "";
    }

    /** Every action's shortcut, indexed by action. */
    public static Shortcut[] load(SharedPreferences prefs) {
        Shortcut[] out = new Shortcut[COUNT];
        for (int i = 0; i < COUNT; i++) {
            out[i] = fromStored(i, prefs.getString(KEYS[i], null));
        }
        return out;
    }

    public static Shortcut load(SharedPreferences prefs, int action) {
        return fromStored(action, prefs.getString(KEYS[action], null));
    }

    public static void save(SharedPreferences prefs, int action, Shortcut s) {
        prefs.edit().putString(KEYS[action], toStored(s)).apply();
    }

    /** Back to the defaults. */
    public static void reset(SharedPreferences prefs) {
        SharedPreferences.Editor e = prefs.edit();
        for (String k : KEYS) {
            e.remove(k);
        }
        e.apply();
    }

    /**
     * The action, other than {@code action}, whose shortcut has the same buttons and gesture as
     * {@code s}, or -1. Such a shortcut can't be saved.
     */
    public static int clash(Shortcut[] all, int action, Shortcut s) {
        if (s == null) {
            return -1;
        }
        for (int i = 0; i < all.length; i++) {
            if (i != action && s.clashesWith(all[i])) {
                return i;
            }
        }
        return -1;
    }
}
