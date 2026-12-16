package com.clue.input.gyro;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.clue.input.Shortcut;

/**
 * CLUE: gyro aiming's settings, kept with the app's other preferences (Settings › Controller shows
 * them all; the game menu changes the switch, the mode and the button). Read once a stream starts
 * and again whenever the game menu changes one.
 */
public final class GyroSettings {
    public static final String KEY_ON = "clue_gyro";
    public static final String KEY_MODE = "clue_gyro_mode";
    public static final String KEY_BUTTON = "clue_gyro_button";
    public static final String KEY_BUTTON_TO_GAME = "clue_gyro_button_to_game";
    public static final String KEY_OUTPUT = "clue_gyro_output";
    public static final String KEY_SENSITIVITY = "clue_gyro_sensitivity";
    public static final String KEY_VERTICAL = "clue_gyro_vertical";
    public static final String KEY_INVERT_X = "clue_gyro_invert_x";
    public static final String KEY_INVERT_Y = "clue_gyro_invert_y";
    public static final String KEY_SPACE = "clue_gyro_space";
    public static final String KEY_SMOOTHING = "clue_gyro_smoothing";
    public static final String KEY_SOURCE = "clue_gyro_source";

    /** While the button is held. */
    public static final String MODE_HOLD = "hold";
    /** A press turns it on, the next one off. */
    public static final String MODE_TOGGLE = "toggle";
    /** Always on, off while the button is held (to re-center the hands). */
    public static final String MODE_PAUSE = "pause";
    public static final String MODE_ALWAYS = "always";
    public static final String[] MODES = {MODE_HOLD, MODE_TOGGLE, MODE_PAUSE, MODE_ALWAYS};

    public static final String OUTPUT_MOUSE = "mouse";
    public static final String OUTPUT_STICK = "stick";

    public static final String SPACE_PLAYER = "player";
    public static final String SPACE_STEERING = "steering";

    /** The pad's gyro when it has one, the tablet's otherwise. */
    public static final String SOURCE_AUTO = "auto";
    public static final String SOURCE_TABLET = "tablet";

    /** The buttons gyro aiming can be held on, in the order the menus list them. */
    public static final int[] BUTTONS = {
            Shortcut.LT, Shortcut.RT, com.limelight.nvstream.input.ControllerPacket.LB_FLAG,
            com.limelight.nvstream.input.ControllerPacket.RB_FLAG,
            com.limelight.nvstream.input.ControllerPacket.LS_CLK_FLAG,
            com.limelight.nvstream.input.ControllerPacket.RS_CLK_FLAG,
            com.limelight.nvstream.input.ControllerPacket.A_FLAG, com.limelight.nvstream.input.ControllerPacket.B_FLAG,
            com.limelight.nvstream.input.ControllerPacket.X_FLAG, com.limelight.nvstream.input.ControllerPacket.Y_FLAG,
            com.limelight.nvstream.input.ControllerPacket.BACK_FLAG,
            com.limelight.nvstream.input.ControllerPacket.PADDLE1_FLAG,
            com.limelight.nvstream.input.ControllerPacket.PADDLE2_FLAG,
            com.limelight.nvstream.input.ControllerPacket.PADDLE3_FLAG,
            com.limelight.nvstream.input.ControllerPacket.PADDLE4_FLAG,
    };

    /** Mouse counts per degree turned at sensitivity 1: about 1:1 in a game at a common mouse speed. */
    public static final float MOUSE_COUNTS_PER_DEGREE = 16f;

    public boolean on;
    public String mode = MODE_HOLD;
    public int button = Shortcut.LT;
    public boolean buttonToGame = true;
    public boolean mouse = false; // the right stick by default: every game takes it
    public float sensitivity = 1f;  // 0.1 .. 5
    public float vertical = 1f;     // 0.25 .. 2, of the horizontal
    public boolean invertX, invertY;
    public int space = GyroFilter.SPACE_PLAYER;
    public float smoothing = 4f;    // deg/s
    public String source = SOURCE_AUTO;

    public static GyroSettings load(Context c) {
        return from(PreferenceManager.getDefaultSharedPreferences(c));
    }

    public static GyroSettings from(SharedPreferences p) {
        GyroSettings s = new GyroSettings();
        s.on = p.getBoolean(KEY_ON, false);
        s.mode = p.getString(KEY_MODE, MODE_HOLD);
        s.button = parseButton(p.getString(KEY_BUTTON, String.valueOf(Shortcut.LT)));
        s.buttonToGame = p.getBoolean(KEY_BUTTON_TO_GAME, true);
        s.mouse = OUTPUT_MOUSE.equals(p.getString(KEY_OUTPUT, OUTPUT_STICK));
        s.sensitivity = p.getInt(KEY_SENSITIVITY, 10) / 10f;
        s.vertical = p.getInt(KEY_VERTICAL, 100) / 100f;
        s.invertX = p.getBoolean(KEY_INVERT_X, false);
        s.invertY = p.getBoolean(KEY_INVERT_Y, false);
        s.space = SPACE_STEERING.equals(p.getString(KEY_SPACE, SPACE_PLAYER)) ? GyroFilter.SPACE_STEERING : GyroFilter.SPACE_PLAYER;
        s.smoothing = p.getInt(KEY_SMOOTHING, 4);
        s.source = p.getString(KEY_SOURCE, SOURCE_AUTO);
        return s;
    }

    /** Whether every setting is the same as {@code o}'s (Settings applies only a change). */
    public boolean sameAs(GyroSettings o) {
        return o != null && on == o.on && mode.equals(o.mode) && button == o.button && buttonToGame == o.buttonToGame
                && mouse == o.mouse && sensitivity == o.sensitivity && vertical == o.vertical && invertX == o.invertX
                && invertY == o.invertY && space == o.space && smoothing == o.smoothing && source.equals(o.source);
    }

    static int parseButton(String v) {
        try {
            int b = Integer.parseInt(v);
            for (int known : BUTTONS) {
                if (known == b) {
                    return b;
                }
            }
        } catch (NumberFormatException ignored) {
            // falls to the default
        }
        return Shortcut.LT;
    }

    /** Writes what the game menu changes. */
    public static void save(Context c, boolean on, String mode, int button) {
        PreferenceManager.getDefaultSharedPreferences(c).edit()
                .putBoolean(KEY_ON, on)
                .putString(KEY_MODE, mode)
                .putString(KEY_BUTTON, String.valueOf(button))
                .apply();
    }

    /** The mode's position in {@link #MODES} (0 when unknown). */
    public static int modeIndex(String mode) {
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i].equals(mode)) {
                return i;
            }
        }
        return 0;
    }
}
