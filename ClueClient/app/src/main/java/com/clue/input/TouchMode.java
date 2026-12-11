package com.clue.input;

import android.view.View;

import com.limelight.binding.input.touch.AbsoluteTouchContext;
import com.limelight.binding.input.touch.RelativeTouchContext;
import com.limelight.binding.input.touch.TouchContext;
import com.limelight.nvstream.NvConnection;
import com.limelight.preferences.PreferenceConfiguration;

/**
 * Touchscreen modes ported from Artemis ("mouse_mode_list"). The values, the default and the
 * mapping to the two upstream flags follow Artemis's PreferenceConfiguration.readPreferences()
 * and Game.applyMouseMode().
 */
public final class TouchMode {
    public static final String PREF = "mouse_mode_list";
    public static final String REMEMBER_PREF = "checkbox_remember_mouse_mode";
    public static final String GESTURES_PREF = "checkbox_multi_touch_gestures";

    // One-shot migration away from upstream's "checkbox_touchscreen_trackpad"
    public static final String MIGRATION_PREF = "clue_touch_mode_v1";
    public static final String LEGACY_TRACKPAD_PREF = "checkbox_touchscreen_trackpad";

    public static final int MULTI_TOUCH = 0;
    public static final int ABSOLUTE = 1;          // "Normal mouse"
    public static final int TRACKPAD_NATURAL = 2;  // TrackpadContext
    public static final int TRACKPAD_GAMING = 3;   // RelativeTouchContext
    public static final int DISABLED = 4;
    public static final int ABSOLUTE_SWAPPED = 5;  // "Normal mouse with swapped buttons"

    public static final String DEFAULT = "0";

    private TouchMode() {}

    /** Artemis's Game.initMouseMode(): unparsable values fall back to Multi-touch. */
    public static int parse(String value) {
        if (value == null) {
            return MULTI_TOUCH;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return MULTI_TOUCH;
        }
    }

    /** PreferenceConfiguration.enableMultiTouchScreen for this mode. */
    public static boolean enableMultiTouchScreen(int mode) {
        return mode == MULTI_TOUCH;
    }

    /** PreferenceConfiguration.touchscreenTrackpad for this mode. */
    public static boolean touchscreenTrackpad(int mode) {
        return mode == TRACKPAD_NATURAL || mode == TRACKPAD_GAMING;
    }

    /**
     * Whether choosing this mode sets the two flags. Off and unknown values keep the flags of
     * the previous mode, as in Artemis's Game.applyMouseMode().
     */
    public static boolean setsFlags(int mode) {
        return mode == MULTI_TOUCH || mode == ABSOLUTE || mode == ABSOLUTE_SWAPPED
                || mode == TRACKPAD_NATURAL || mode == TRACKPAD_GAMING;
    }

    /**
     * The touch context for one pointer index, or null when touch input is off. Like Artemis,
     * the choice reads the current trackpad flag, so after Off or an unknown value it follows
     * the previous mode.
     *
     * @param trackpadFlag PreferenceConfiguration.touchscreenTrackpad after {@link #setsFlags} applied
     * @param refWidth     reference width of RelativeTouchContext
     * @param refHeight    reference height of RelativeTouchContext
     */
    public static TouchContext newContext(int mode, boolean trackpadFlag, NvConnection conn, int index,
                                          View streamView, int refWidth, int refHeight,
                                          PreferenceConfiguration config) {
        if (mode == DISABLED) {
            return null;
        } else if (!trackpadFlag) {
            return new AbsoluteTouchContext(conn, index, streamView, mode == ABSOLUTE_SWAPPED);
        } else if (mode == TRACKPAD_GAMING) {
            return new RelativeTouchContext(conn, index, refWidth, refHeight, streamView, config);
        } else {
            return new TrackpadContext(conn, index);
        }
    }

    /**
     * The mode value to write for the one-shot migration, or null when the install was already
     * migrated. The old checkbox default cannot be told apart from an explicit choice, so
     * everyone moves to the Artemis default once.
     */
    public static String migrationValue(boolean alreadyMigrated) {
        return alreadyMigrated ? null : DEFAULT;
    }
}
