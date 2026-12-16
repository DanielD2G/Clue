package com.clue.settings;

import com.limelight.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * CLUE: what the Settings screen shows (option-1-v2-topbar.html, {@code SETTINGS}): sections, their
 * groups and rows, each row bound to the real preference it stands for (res/xml/preferences.xml).
 * A row whose preference the screen removed (no HDR10 panel, no USB host, no touchscreen...) is
 * left out, and so is a group or section that ends up empty.
 */
final class ClueSettingsSpec {
    static final int SWITCH = 0, CHOICE = 1, SLIDER = 2, ACTION = 3, INFO = 4, HIDDEN = 5, SHORTCUT = 6;

    // Rows that are not a preference of their own
    static final String KEY_HIDDEN = "clue:hidden";
    static final String KEY_OSC_RESET = "clue:osc_reset";
    static final String KEY_VERSION = "clue:version";
    static final String KEY_HELP = "clue:help";
    static final String KEY_SHORTCUTS_RESET = "clue:shortcuts_reset";
    /** A shortcut row's key: this, then the action (com.clue.input.Shortcuts). */
    static final String KEY_SHORTCUT = "clue:shortcut:";

    static final class Row {
        final String key;
        final int type;
        final int title;
        final int sub;
        boolean inverted;   // the switch shows the opposite of the stored checkbox
        boolean danger;     // coral title
        int[] labels;       // choice labels (null: the preference's own entries)
        String[] values;    // the values the labels stand for
        int step;           // slider step, in the preference's own unit
        int subText;        // a summary taken from the preference (0: none)
        int action;         // a shortcut row's action (com.clue.input.Shortcuts)

        Row(String key, int type, int title, int sub) {
            this.key = key;
            this.type = type;
            this.title = title;
            this.sub = sub;
        }
    }

    static final class Group {
        final int label;
        final List<Row> rows;

        Group(int label, Row... rows) {
            this.label = label;
            this.rows = new ArrayList<>(Arrays.asList(rows));
        }
    }

    static final class Section {
        final String id;
        final int label;
        final int icon;
        final int line;
        final boolean summary;
        final List<Group> groups;

        Section(String id, int label, int icon, int line, boolean summary, Group... groups) {
            this.id = id;
            this.label = label;
            this.icon = icon;
            this.line = line;
            this.summary = summary;
            this.groups = new ArrayList<>(Arrays.asList(groups));
        }
    }

    private ClueSettingsSpec() {
    }

    private static Row sw(String key, int title, int sub) {
        return new Row(key, SWITCH, title, sub);
    }

    private static Row inverted(String key, int title, int sub) {
        Row r = sw(key, title, sub);
        r.inverted = true;
        return r;
    }

    private static Row choice(String key, int title, int sub, int[] labels, String[] values) {
        Row r = new Row(key, CHOICE, title, sub);
        r.labels = labels;
        r.values = values;
        return r;
    }

    private static Row slider(String key, int title, int sub, int step) {
        Row r = new Row(key, SLIDER, title, sub);
        r.step = step;
        return r;
    }

    private static Row action(String key, int title, int sub) {
        return new Row(key, ACTION, title, sub);
    }

    private static Row shortcut(int action, int title, int sub) {
        Row r = new Row(KEY_SHORTCUT + action, SHORTCUT, title, sub);
        r.action = action;
        return r;
    }

    static final String KEY_RESOLUTION = "list_resolution";
    static final String KEY_FPS = "list_fps";
    static final String KEY_BITRATE = "seekbar_bitrate_kbps";
    static final String KEY_CODEC = "video_format";
    static final String KEY_LANGUAGE = "list_languages";

    static final int[] CODEC_LABELS = {R.string.clue_settings_codec_auto, R.string.clue_settings_codec_h264,
            R.string.clue_settings_codec_hevc, R.string.clue_settings_codec_av1};
    static final String[] CODEC_VALUES = {"auto", "neverh265", "forceh265", "forceav1"};

    static List<Section> build() {
        List<Section> s = new ArrayList<>();
        s.add(new Section("stream", R.string.clue_settings_stream, R.drawable.clue_ic_tune, R.string.clue_settings_stream_line, true,
                new Group(R.string.clue_settings_group_picture,
                        choice(KEY_RESOLUTION, R.string.clue_settings_resolution, 0, null, null),
                        choice(KEY_FPS, R.string.clue_settings_fps, 0, null, null),
                        // 5 Mbps per press, as the mockup's slider
                        slider(KEY_BITRATE, R.string.clue_settings_bitrate, R.string.clue_settings_bitrate_sub, 5000),
                        choice(KEY_CODEC, R.string.clue_settings_codec, 0, CODEC_LABELS, CODEC_VALUES),
                        sw("checkbox_stretch_video", R.string.clue_settings_stretch, R.string.clue_settings_stretch_sub)),
                new Group(R.string.clue_settings_group_colour,
                        sw("checkbox_enable_hdr", R.string.clue_settings_hdr, R.string.clue_settings_hdr_sub),
                        sw("checkbox_full_range", R.string.clue_settings_full_range, R.string.clue_settings_full_range_sub),
                        sw("checkbox_clue_dolby_vision", R.string.clue_settings_dolby_vision, R.string.clue_settings_dolby_vision_sub),
                        sw("checkbox_clue_hlg", R.string.clue_settings_hlg, R.string.clue_settings_hlg_sub),
                        sw("checkbox_clue_yuv444", R.string.clue_settings_yuv444, R.string.clue_settings_yuv444_sub)),
                new Group(R.string.clue_settings_group_performance,
                        sw(com.clue.perf.DecoderHints.PREF, R.string.clue_settings_adpf_hints, R.string.clue_settings_adpf_hints_sub))));
        s.add(new Section("audio", R.string.clue_settings_audio, R.drawable.clue_ic_set_audio, R.string.clue_settings_audio_line, false,
                new Group(R.string.clue_settings_group_sound,
                        choice("list_audio_config", R.string.clue_settings_speakers, 0,
                                new int[]{R.string.clue_settings_speakers_stereo, R.string.clue_settings_speakers_51, R.string.clue_settings_speakers_71},
                                new String[]{"2", "51", "71"}),
                        sw("checkbox_host_audio", R.string.clue_settings_host_audio, 0),
                        sw(com.limelight.preferences.PreferenceConfiguration.MICROPHONE_PREF_STRING, R.string.clue_settings_microphone,
                                R.string.clue_settings_microphone_sub))));
        s.add(new Section("controller", R.string.clue_settings_controller, R.drawable.clue_ic_gamepad, R.string.clue_settings_controller_line, false,
                new Group(R.string.clue_settings_group_sticks,
                        slider(com.limelight.preferences.PreferenceConfiguration.LEFT_DEADZONE_PREF_STRING,
                                R.string.clue_settings_deadzone_left, R.string.clue_settings_deadzone_sub, 1),
                        slider(com.limelight.preferences.PreferenceConfiguration.RIGHT_DEADZONE_PREF_STRING,
                                R.string.clue_settings_deadzone_right, R.string.clue_settings_deadzone_sub, 1),
                        sw("checkbox_flip_face_buttons", R.string.clue_settings_flip, R.string.clue_settings_flip_sub),
                        choice(com.clue.input.ControllerType.PREF, R.string.clue_controller_type, R.string.clue_controller_type_sub,
                                new int[]{R.string.clue_controller_type_auto, R.string.clue_controller_type_xbox,
                                        R.string.clue_controller_type_playstation, R.string.clue_controller_type_nintendo},
                                com.clue.input.ControllerType.VALUES),
                        // The mockup's "Scroll with the right stick" switch: the preference picks a stick
                        choice("analog_scrolling", R.string.clue_settings_scroll, R.string.clue_settings_scroll_sub,
                                new int[]{R.string.clue_settings_scroll_right, R.string.clue_settings_scroll_left, R.string.clue_settings_scroll_none},
                                new String[]{"right", "left", "none"})),
                new Group(R.string.clue_settings_group_gyro,
                        sw(com.clue.input.gyro.GyroSettings.KEY_ON, R.string.clue_gyro, R.string.clue_gyro_sub),
                        choice(com.clue.input.gyro.GyroSettings.KEY_MODE, R.string.clue_gyro_mode, 0,
                                new int[]{R.string.clue_gyro_mode_hold, R.string.clue_gyro_mode_toggle,
                                        R.string.clue_gyro_mode_pause, R.string.clue_gyro_mode_always},
                                com.clue.input.gyro.GyroSettings.MODES),
                        choice(com.clue.input.gyro.GyroSettings.KEY_BUTTON, R.string.clue_gyro_button, R.string.clue_gyro_button_sub, null, null),
                        sw(com.clue.input.gyro.GyroSettings.KEY_BUTTON_TO_GAME, R.string.clue_gyro_button_to_game, R.string.clue_gyro_button_to_game_sub),
                        choice(com.clue.input.gyro.GyroSettings.KEY_OUTPUT, R.string.clue_gyro_output, R.string.clue_gyro_output_sub,
                                new int[]{R.string.clue_gyro_output_mouse, R.string.clue_gyro_output_stick},
                                new String[]{com.clue.input.gyro.GyroSettings.OUTPUT_MOUSE, com.clue.input.gyro.GyroSettings.OUTPUT_STICK}),
                        slider(com.clue.input.gyro.GyroSettings.KEY_SENSITIVITY, R.string.clue_gyro_sensitivity, 0, 1),
                        slider(com.clue.input.gyro.GyroSettings.KEY_VERTICAL, R.string.clue_gyro_vertical, R.string.clue_gyro_vertical_sub, 5),
                        sw(com.clue.input.gyro.GyroSettings.KEY_INVERT_X, R.string.clue_gyro_invert_x, 0),
                        sw(com.clue.input.gyro.GyroSettings.KEY_INVERT_Y, R.string.clue_gyro_invert_y, 0),
                        choice(com.clue.input.gyro.GyroSettings.KEY_SPACE, R.string.clue_gyro_space, R.string.clue_gyro_space_sub,
                                new int[]{R.string.clue_gyro_space_player, R.string.clue_gyro_space_steering},
                                new String[]{com.clue.input.gyro.GyroSettings.SPACE_PLAYER, com.clue.input.gyro.GyroSettings.SPACE_STEERING}),
                        slider(com.clue.input.gyro.GyroSettings.KEY_SMOOTHING, R.string.clue_gyro_smoothing, R.string.clue_gyro_smoothing_sub, 1),
                        choice(com.clue.input.gyro.GyroSettings.KEY_SOURCE, R.string.clue_gyro_source, 0,
                                new int[]{R.string.clue_gyro_source_auto, R.string.clue_gyro_source_tablet},
                                new String[]{com.clue.input.gyro.GyroSettings.SOURCE_AUTO, com.clue.input.gyro.GyroSettings.SOURCE_TABLET})),
                new Group(R.string.clue_settings_group_shortcuts,
                        shortcut(com.clue.input.Shortcuts.MENU, R.string.clue_shortcut_menu, R.string.clue_shortcut_menu_sub),
                        shortcut(com.clue.input.Shortcuts.MOUSE, R.string.clue_shortcut_mouse, R.string.clue_shortcut_mouse_sub),
                        shortcut(com.clue.input.Shortcuts.QUIT, R.string.clue_shortcut_quit, R.string.clue_shortcut_quit_sub),
                        action(KEY_SHORTCUTS_RESET, R.string.clue_shortcuts_reset, R.string.clue_shortcuts_reset_sub)),
                new Group(R.string.clue_settings_group_rumble,
                        sw("checkbox_vibrate_fallback", R.string.clue_settings_rumble, R.string.clue_settings_rumble_sub),
                        slider("seekbar_vibrate_fallback_strength", R.string.clue_settings_rumble_strength, 0, 10),
                        sw("checkbox_gamepad_motion_sensors", R.string.clue_settings_motion, R.string.clue_settings_motion_sub),
                        sw("checkbox_gamepad_motion_fallback", R.string.clue_settings_motion_fallback, 0)),
                new Group(R.string.clue_settings_group_detection,
                        sw("checkbox_multi_controller", R.string.clue_settings_autodetect, 0),
                        sw("checkbox_usb_driver", R.string.clue_settings_usb_driver, R.string.clue_settings_usb_driver_sub),
                        sw("checkbox_usb_bind_all", R.string.clue_settings_xbox_override, R.string.clue_settings_xbox_override_sub),
                        sw(com.clue.input.dualsense.DualSenseUsb.PREF, R.string.clue_settings_usb_dualsense, R.string.clue_settings_usb_dualsense_sub),
                        sw("checkbox_gamepad_touchpad_as_mouse", R.string.clue_settings_touchpad, 0))));
        s.add(new Section("touch", R.string.clue_settings_touch, R.drawable.clue_ic_set_touch, R.string.clue_settings_touch_line, false,
                new Group(R.string.clue_settings_group_touch,
                        choice("mouse_mode_list", R.string.clue_settings_touchscreen, 0,
                                new int[]{R.string.clue_settings_touch_multi, R.string.clue_settings_touch_direct,
                                        R.string.clue_settings_touch_trackpad, R.string.clue_settings_touch_trackpad_gaming,
                                        R.string.clue_settings_touch_off, R.string.clue_settings_touch_direct_swapped},
                                new String[]{"0", "1", "2", "3", "4", "5"}),
                        sw("checkbox_multi_touch_gestures", R.string.clue_settings_gestures, 0)),
                new Group(R.string.clue_settings_group_mouse,
                        sw("checkbox_remember_mouse_mode", R.string.clue_settings_remember_mouse, 0),
                        sw("checkbox_mouse_nav_buttons", R.string.clue_settings_mouse_buttons, 0),
                        sw("checkbox_absolute_mouse_mode", R.string.clue_settings_rdp_mouse, R.string.clue_settings_rdp_mouse_sub))));
        Row reset = action(KEY_OSC_RESET, R.string.clue_settings_osc_reset, R.string.clue_settings_osc_reset_sub);
        reset.danger = true;
        s.add(new Section("osc", R.string.clue_settings_osc, R.drawable.clue_ic_set_dpad, R.string.clue_settings_osc_line, false,
                new Group(R.string.clue_settings_group_controls,
                        sw("checkbox_show_onscreen_controls", R.string.clue_settings_osc_show, 0),
                        sw("checkbox_vibrate_osc", R.string.clue_settings_osc_vibrate, 0),
                        sw("checkbox_only_show_L3R3", R.string.clue_settings_osc_l3r3, R.string.clue_settings_osc_l3r3_sub),
                        sw("checkbox_show_guide_button", R.string.clue_settings_osc_guide, 0),
                        slider("seekbar_osc_opacity", R.string.clue_settings_osc_opacity, 0, 10),
                        reset)));
        s.add(new Section("connection", R.string.clue_settings_connection, R.drawable.clue_ic_wifi, R.string.clue_settings_connection_line, false,
                new Group(R.string.clue_settings_group_streaming,
                        sw("checkbox_enable_perf_overlay", R.string.clue_settings_stats, 0),
                        inverted("checkbox_disable_warnings", R.string.clue_settings_warnings, R.string.clue_settings_warnings_sub))));
        s.add(new Section("interface", R.string.clue_settings_interface, R.drawable.clue_ic_set_view, R.string.clue_settings_interface_line, false,
                new Group(R.string.clue_settings_group_clue,
                        choice(KEY_LANGUAGE, R.string.clue_settings_language, 0, null, null),
                        new Row(KEY_HIDDEN, HIDDEN, R.string.clue_settings_hidden, 0),
                        sw("checkbox_enable_pip", R.string.clue_settings_pip, R.string.clue_settings_pip_sub),
                        sw("checkbox_enable_quit_dialog", R.string.clue_settings_back_menu, 0),
                        sw(com.clue.appupdate.AppUpdateCheck.PREF_ENABLED, R.string.clue_settings_update_check, R.string.clue_settings_update_check_sub))));
        s.add(new Section("keys", R.string.clue_settings_keys, R.drawable.clue_ic_set_keys, R.string.clue_settings_keys_line, false,
                new Group(R.string.clue_settings_group_onscreen_keyboard,
                        sw("checkbox_clue_host_keyboard", R.string.clue_settings_host_keyboard, R.string.clue_settings_host_keyboard_sub)),
                new Group(R.string.clue_settings_group_clipboard,
                        sw("checkbox_smart_clipboard_sync", R.string.clue_settings_clipboard, R.string.clue_settings_clipboard_sub),
                        sw("checkbox_smart_clipboard_sync_toast", R.string.clue_settings_clipboard_toast, 0),
                        sw("checkbox_hide_clipboard_content", R.string.clue_settings_clipboard_hide, 0)),
                new Group(R.string.clue_settings_group_special_keys,
                        inverted("checkbox_enable_clear_default_special_button", R.string.clue_settings_default_keys, R.string.clue_settings_default_keys_sub),
                        action("import_special_button_file", R.string.clue_settings_import_keys, R.string.clue_settings_import_keys_sub),
                        action("option_help_custom_keys", R.string.clue_settings_keys_help, R.string.clue_settings_keys_help_sub)),
                new Group(R.string.clue_settings_group_hardware_keyboard,
                        sw("checkbox_clue_keyboard_layout", R.string.clue_settings_keyboard_layout, R.string.clue_settings_keyboard_layout_sub))));
        Row about = action("clue_about", R.string.clue_settings_about_clue, 0);
        about.subText = R.string.clue_about_summary; // the GPL attribution, with the version
        s.add(new Section("about", R.string.clue_settings_about, R.drawable.clue_ic_info, R.string.clue_settings_about_line, false,
                new Group(R.string.clue_settings_group_clue,
                        new Row(KEY_VERSION, INFO, R.string.clue_settings_version, 0),
                        about,
                        sw("clue_trace_enabled", R.string.clue_settings_traces, R.string.clue_settings_traces_sub),
                        action(KEY_HELP, R.string.clue_settings_help, 0),
                        action("clue_privacy", R.string.clue_settings_privacy, 0))));
        return s;
    }
}
