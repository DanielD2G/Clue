package com.clue.menu;

// CLUE: ported from Artemis' GameMenu (ClassicOldSong/moonlight-android, GPL-3.0). Menu entries,
// order and actions are Artemis'; the changes for Clue are marked CLUE.

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.limelight.Game;
import com.limelight.R;
import com.clue.menu.GameInputDevice;
import com.clue.input.gyro.GyroSettings;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.preferences.PreferenceConfiguration;

import java.util.ArrayList;
import java.util.List;

/**
 * Provide options for ongoing Game Stream.
 * <p>
 * Shown on back action in game activity.
 */
public class GameMenu implements Game.GameMenuCallbacks, PadMenu.Host {

    public static final long KEY_UP_DELAY = 25;
    private static final long TEST_GAME_FOCUS_DELAY = 10;

    public static final String PREF_NAME = "specialPrefs"; // SharedPreferences name

    public static final String KEY_NAME = "special_key"; // key that holds the imported shortcuts

    public static class MenuOption {
        private final String label;
        private final boolean withGameFocus;
        private final Runnable runnable;

        public MenuOption(String label, boolean withGameFocus, Runnable runnable) {
            this.label = label;
            this.withGameFocus = withGameFocus;
            this.runnable = runnable;
        }

        public MenuOption(String label, Runnable runnable) {
            this(label, false, runnable);
        }
    }

    private final Game game;
    private final QuickMenuBridge bridge; // the stream state the quick menu shows and changes
    private final Context dialogScreenContext;

    private android.app.Dialog currentDialog; // CLUE: the quick menu panel or a list dialog
    private android.app.Dialog confirmDialog; // CLUE: a Quit / Disconnect / End session confirmation
    private com.clue.ui.QuickMenuPanel currentPanel; // CLUE: its pending action goes with hideMenu
    // CLUE: runs the menu's actions that wait for the game window's focus; hideMenu drops them
    private final Handler handler = new Handler(Looper.getMainLooper());
    // CLUE: the pads on Clue's USB driver, which drive the menu while it is open
    private PadMenu padMenu;

    public GameMenu(Game game, QuickMenuBridge bridge) {
        this.game = game;
        this.bridge = bridge;
        this.dialogScreenContext = game;
    }

    /** Links the USB-driver pads (ControllerHandler) to the menu. */
    public void attachPadMenu(PadMenu padMenu) {
        this.padMenu = padMenu;
        padMenu.setHost(this);
    }

    // The pads follow the menu: they drive it while it is open and go back to the stream after
    private void syncPadMenu() {
        if (padMenu != null) {
            padMenu.syncOpen();
        }
    }

    // ---------- gyro aiming ----------

    // The sensitivities the menu offers, in tenths (Settings has the whole range)
    private static final int[] GYRO_SPEEDS = {5, 8, 10, 12, 15, 20, 25, 30, 40};

    private static String speedLabel(int tenths) {
        return (tenths % 10 == 0 ? String.valueOf(tenths / 10)
                : String.format(java.util.Locale.getDefault(), "%.1f", tenths / 10f)) + "×";
    }

    private static int speedIndex(int tenths) {
        int best = 0;
        for (int i = 1; i < GYRO_SPEEDS.length; i++) {
            if (Math.abs(GYRO_SPEEDS[i] - tenths) < Math.abs(GYRO_SPEEDS[best] - tenths)) {
                best = i;
            }
        }
        return best;
    }

    private static int buttonIndex(int button) {
        for (int i = 0; i < GyroSettings.BUTTONS.length; i++) {
            if (GyroSettings.BUTTONS[i] == button) {
                return i;
            }
        }
        return 0;
    }

    // The tile's line: off, or how it turns on
    private String gyroState(GyroSettings g, String off) {
        if (!g.on) {
            return off;
        }
        String b = com.clue.input.Shortcut.name(g.button);
        switch (g.mode) {
            case GyroSettings.MODE_TOGGLE:
                return game.getString(R.string.clue_gyro_state_toggle, b);
            case GyroSettings.MODE_PAUSE:
                return game.getString(R.string.clue_gyro_state_pause, b);
            case GyroSettings.MODE_ALWAYS:
                return getString(R.string.clue_gyro_state_always);
            default:
                return game.getString(R.string.clue_gyro_state_hold, b);
        }
    }

    private String getString(int id) {
        return game.getResources().getString(id);
    }


    private void sendKeys(short[] keys) {
        game.sendKeys(keys);
    }

    private void runWithGameFocus(Runnable runnable) {
        // Ensure that the Game activity is still active (not finished)
        if (game.isFinishing()) {
            return;
        }
        // Check if the game window has focus again, if not try again after delay
        if (!game.hasWindowFocus() && dialogScreenContext instanceof Game) {
            handler.postDelayed(() -> runWithGameFocus(runnable), TEST_GAME_FOCUS_DELAY);
            return;
        }
        // Game Activity has focus, run runnable
        runnable.run();
    }

    private void run(MenuOption option) {
        if (option.runnable == null) {
            return;
        }

        if (option.withGameFocus) {
            runWithGameFocus(option.runnable);
        } else {
            option.runnable.run();
        }
    }

    // CLUE: the redesigned quick menu (design/mockups/stream.html): a floating card with Quick,
    // Input, Keys and PC tabs and Return / Disconnect / Quit at the bottom. Same actions as
    // Artemis' list (disconnect, quit, clipboard, server commands, soft keyboard, mouse mode,
    // HUD, on-screen controls, special and custom keys); entries that change the stream in place
    // (overlay, on-screen controls, keys, commands) keep the menu open and update it.
    public void showMenu(GameInputDevice device) {
        if (currentDialog != null) {
            currentDialog.dismiss();
        }
        com.clue.ui.QuickMenuPanel panel = new com.clue.ui.QuickMenuPanel(game);
        // CLUE: opened by touch or Back there is no device; the Controller section still names a
        // connected pad (device only decides whether the menu opens focused)
        final GameInputDevice pad = device != null ? device : game.connectedController();
        final String pc = bridge.pcName() != null ? bridge.pcName() : getString(R.string.clue_qm_the_pc);
        final String app = bridge.appName();

        // Header: what is streaming
        int launchMode = bridge.modeId();
        if (launchMode == com.clue.net.LaunchModes.XBOX_ID) {
            panel.setHeader(panel.artGradient(0xFF1D9A1D, 0xFF0B4F0B), R.drawable.clue_home_ic_xbox, app, bridge::sessionLine);
        } else if (launchMode == com.clue.net.LaunchModes.BIG_PICTURE_ID) {
            // Steam's own blues, as Xbox mode has its green
            panel.setHeader(panel.artGradient(0xFF2A475E, 0xFF171D25), R.drawable.clue_ic_steam, app, bridge::sessionLine);
        } else if (launchMode == com.clue.net.LaunchModes.DESKTOP_ID) {
            // Desktop's turquoise, as on its Home card
            panel.setHeader(panel.artGradient(com.clue.ui.ClueUi.DESKTOP, 0xFF0A7A8A), R.drawable.clue_ic_desktop, app, bridge::sessionLine);
        } else if (launchMode != 0) {
            panel.setHeader(panel.artGradient(0xFF1A9FFF, 0xFF1060B0), R.drawable.clue_ic_desktop, app, bridge::sessionLine);
        } else {
            panel.setHeader(panel.artGradient(0xFF2A3038, 0xFF15181D), R.drawable.clue_ic_play, app, bridge::sessionLine);
        }

        int quick = panel.addTab(getString(R.string.clue_qm_tab_quick));
        int input = panel.addTab(getString(R.string.clue_qm_tab_input));
        int keys = panel.addTab(getString(R.string.clue_qm_tab_keys_short));
        int pcTab = panel.addTab(getString(R.string.clue_qm_tab_pc));

        final String[] meterNames = {getString(R.string.clue_meter_off), getString(R.string.clue_meter_compact),
                getString(R.string.clue_meter_full)};
        final String[] positions = {getString(R.string.clue_meter_top_left), getString(R.string.clue_meter_top_right),
                getString(R.string.clue_meter_bottom_left)};
        final String[] modes = game.getResources().getStringArray(R.array.mouse_mode_names);
        final String[] modeShort = game.getResources().getStringArray(R.array.clue_touch_mode_short);
        final String on = getString(R.string.clue_qm_on), off = getString(R.string.clue_qm_off);

        // ---- Quick ----
        boolean keyboardUp = bridge.keyboardShown();
        panel.addTile(quick, R.drawable.clue_ic_keyboard, getString(R.string.clue_qm_keyboard),
                keyboardUp ? on : off, keyboardUp, false,
                v -> panel.close(() -> run(new MenuOption(null, true, game::toggleKeyboard))));
        panel.addTile(quick, R.drawable.clue_ic_command, getString(R.string.clue_qm_send_keys), "", false, true,
                v -> {
                    panel.selectTab(keys, true);
                    panel.focusFirst();
                });
        final com.clue.ui.QuickMenuPanel.Tile[] overlayTile = new com.clue.ui.QuickMenuPanel.Tile[1];
        final com.clue.ui.QuickMenuPanel.Row[] meterRow = new com.clue.ui.QuickMenuPanel.Row[1];
        int hud = bridge.hudLevel();
        overlayTile[0] = panel.addTile(quick, R.drawable.clue_ic_speed, getString(R.string.clue_qm_overlay),
                meterNames[hud], hud > 0, false, v -> {
                    // CLUE: compact, full, off, as in the mockup
                    int level = bridge.hudLevel();
                    int next = com.clue.ui.FrameMeterHud.next(level);
                    bridge.setHudLevel(next);
                    overlayTile[0].set(meterNames[next], next > 0);
                    if (meterRow[0] != null) meterRow[0].setValue(meterNames[next]);
                });
        final com.clue.ui.QuickMenuPanel.Tile[] mouseTile = new com.clue.ui.QuickMenuPanel.Tile[1];
        if (game.allowChangeMouseMode) {
            int mode = bridge.mouseMode();
            mouseTile[0] = panel.addTile(quick, R.drawable.clue_ic_mouse, getString(R.string.clue_qm_mouse_mode),
                    mode >= 0 && mode < modeShort.length ? modeShort[mode] : "", false, true, v -> {
                        panel.selectTab(input, true);
                        panel.focusFirst();
                    });
        }
        final com.clue.ui.QuickMenuPanel.Row[] oscRow = new com.clue.ui.QuickMenuPanel.Row[1];
        final com.clue.ui.QuickMenuPanel.Tile[] oscTile = new com.clue.ui.QuickMenuPanel.Tile[1];
        if (!game.isOnExternalDisplay()) {
            boolean osc = bridge.onscreenControllerShown();
            oscTile[0] = panel.addTile(quick, R.drawable.clue_ic_dpad, getString(R.string.clue_qm_onscreen_controls),
                    osc ? on : off, osc, false, v -> {
                        game.toggleVirtualController();
                        boolean now = bridge.onscreenControllerShown();
                        oscTile[0].set(now ? on : off, now);
                        if (oscRow[0] != null) oscRow[0].setSwitch(now);
                    });
        }
        // Gyro aiming: the tile turns it on and off, the Input tab says how
        final com.clue.ui.QuickMenuPanel.Tile[] gyroTile = new com.clue.ui.QuickMenuPanel.Tile[1];
        final com.clue.ui.QuickMenuPanel.Row[] gyroRow = new com.clue.ui.QuickMenuPanel.Row[1];
        final Runnable gyroShow = () -> {
            GyroSettings g = bridge.gyroSettings();
            gyroTile[0].set(gyroState(g, off), g.on);
            if (gyroRow[0] != null) gyroRow[0].setSwitch(g.on);
        };
        GyroSettings gs = bridge.gyroSettings();
        gyroTile[0] = panel.addTile(quick, R.drawable.clue_ic_gyro, getString(R.string.clue_qm_gyro),
                gyroState(gs, off), gs.on, false, v -> {
                    bridge.setGyroSetting(GyroSettings.KEY_ON, !bridge.gyroSettings().on);
                    gyroShow.run();
                });
        // Shown only while the tablet's microphone goes to the PC: mute stops the recording
        if (bridge.microphoneActive()) {
            final com.clue.ui.QuickMenuPanel.Tile[] micTile = new com.clue.ui.QuickMenuPanel.Tile[1];
            final String mutedLabel = getString(R.string.clue_qm_microphone_muted);
            boolean live = !bridge.microphoneMuted();
            micTile[0] = panel.addTile(quick, R.drawable.clue_ic_mic, getString(R.string.clue_qm_microphone),
                    live ? on : mutedLabel, live, false, v -> {
                        bridge.setMicrophoneMuted(!bridge.microphoneMuted());
                        boolean now = !bridge.microphoneMuted();
                        micTile[0].set(now ? on : mutedLabel, now);
                    });
        }
        panel.addTile(quick, R.drawable.clue_ic_task, getString(R.string.clue_qm_task_manager), "", false, false,
                v -> sendAndTell(panel, new String[]{"Ctrl", "Shift", "Esc"},
                        new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_ESCAPE}, pc));
        // The clipboard is read and written by the game window, so these close the menu first
        panel.addTile(quick, R.drawable.clue_ic_upload, getString(R.string.clue_qm_send_clipboard), "", false, false,
                v -> panel.close(() -> run(new MenuOption(null, true, game::sendClipboardFromMenu))));
        panel.addTile(quick, R.drawable.clue_ic_download, getString(R.string.clue_qm_get_clipboard), "", false, false,
                v -> panel.close(() -> run(new MenuOption(null, true, game::getClipboardFromMenu))));

        // ---- Input ----
        panel.addSection(input, getString(R.string.clue_qm_sec_touch));
        if (game.allowChangeMouseMode) {
            final com.clue.ui.QuickMenuPanel.Row[] touch = new com.clue.ui.QuickMenuPanel.Row[1];
            int mode = bridge.mouseMode();
            touch[0] = panel.addValueRow(input, getString(R.string.clue_qm_touchscreen), null,
                    mode >= 0 && mode < modeShort.length ? modeShort[mode] : "—",
                    v -> panel.choose(touch[0].anchor(), modeShort, bridge.mouseMode(), i -> {
                        bridge.setMouseMode(i);
                        touch[0].setValue(i < modeShort.length ? modeShort[i] : modes[i]);
                        if (mouseTile[0] != null) mouseTile[0].set(i < modeShort.length ? modeShort[i] : modes[i], false);
                    }));
        }
        final com.clue.ui.QuickMenuPanel.Row[] cursor = new com.clue.ui.QuickMenuPanel.Row[1];
        cursor[0] = panel.addSwitchRow(input, getString(R.string.clue_qm_pc_cursor), getString(R.string.clue_qm_pc_cursor_sub),
                bridge.localCursorShown(), v -> {
                    bridge.toggleLocalCursor();
                    cursor[0].setSwitch(bridge.localCursorShown());
                });
        if (!game.isOnExternalDisplay()) {
            oscRow[0] = panel.addSwitchRow(input, getString(R.string.clue_qm_onscreen_controls), getString(R.string.clue_qm_osc_sub),
                    bridge.onscreenControllerShown(), v -> {
                        game.toggleVirtualController();
                        boolean now = bridge.onscreenControllerShown();
                        oscRow[0].setSwitch(now);
                        if (oscTile[0] != null) oscTile[0].set(now ? on : off, now);
                    });
        }
        panel.addSection(input, getString(R.string.clue_qm_sec_controller));
        if (pad != null) {
            String name = pad.getClueName();
            panel.addChipRow(input, name != null ? name : getString(R.string.clue_qm_controller_here),
                    name != null ? null : getString(R.string.clue_qm_controller_here_sub),
                    getString(R.string.clue_qm_controller_connected), null);
        } else {
            panel.addChipRow(input, getString(R.string.clue_qm_no_controller), null, getString(R.string.clue_qm_off), null);
        }
        final com.clue.ui.QuickMenuPanel.Row[] swap = new com.clue.ui.QuickMenuPanel.Row[1];
        swap[0] = panel.addSwitchRow(input, getString(R.string.clue_qm_swap_face), null,
                bridge.faceButtonsSwapped(), v -> {
                    bridge.setFaceButtonsSwapped(!bridge.faceButtonsSwapped());
                    swap[0].setSwitch(bridge.faceButtonsSwapped());
                });
        if (pad != null) {
            for (MenuOption o : pad.getGameMenuOptions()) {
                panel.addActionRow(input, R.drawable.clue_ic_chevron_right, o.label, null,
                        v -> panel.close(() -> run(o)));
            }
        }

        panel.addSection(input, getString(R.string.clue_qm_sec_gyro));
        gyroRow[0] = panel.addSwitchRow(input, getString(R.string.clue_qm_gyro), getString(R.string.clue_qm_gyro_sub), gs.on, v -> {
            bridge.setGyroSetting(GyroSettings.KEY_ON, !bridge.gyroSettings().on);
            gyroShow.run();
        });
        final String[] gyroModes = {getString(R.string.clue_gyro_mode_hold), getString(R.string.clue_gyro_mode_toggle),
                getString(R.string.clue_gyro_mode_pause), getString(R.string.clue_gyro_mode_always)};
        final com.clue.ui.QuickMenuPanel.Row[] gyroMode = new com.clue.ui.QuickMenuPanel.Row[1];
        gyroMode[0] = panel.addValueRow(input, getString(R.string.clue_qm_gyro_mode), null, gyroModes[GyroSettings.modeIndex(gs.mode)],
                v -> panel.choose(gyroMode[0].anchor(), gyroModes, GyroSettings.modeIndex(bridge.gyroSettings().mode), i -> {
                    bridge.setGyroSetting(GyroSettings.KEY_MODE, GyroSettings.MODES[i]);
                    gyroMode[0].setValue(gyroModes[i]);
                    gyroShow.run();
                }));
        final String[] gyroButtons = new String[GyroSettings.BUTTONS.length];
        for (int i = 0; i < gyroButtons.length; i++) {
            gyroButtons[i] = com.clue.input.Shortcut.name(GyroSettings.BUTTONS[i]);
        }
        final com.clue.ui.QuickMenuPanel.Row[] gyroButton = new com.clue.ui.QuickMenuPanel.Row[1];
        gyroButton[0] = panel.addValueRow(input, getString(R.string.clue_qm_gyro_button), null, com.clue.input.Shortcut.name(gs.button),
                v -> panel.choose(gyroButton[0].anchor(), gyroButtons, buttonIndex(bridge.gyroSettings().button), i -> {
                    bridge.setGyroSetting(GyroSettings.KEY_BUTTON, String.valueOf(GyroSettings.BUTTONS[i]));
                    gyroButton[0].setValue(gyroButtons[i]);
                    gyroShow.run();
                }));
        final String[] gyroSpeeds = new String[GYRO_SPEEDS.length];
        for (int i = 0; i < gyroSpeeds.length; i++) {
            gyroSpeeds[i] = speedLabel(GYRO_SPEEDS[i]);
        }
        final com.clue.ui.QuickMenuPanel.Row[] gyroSpeed = new com.clue.ui.QuickMenuPanel.Row[1];
        gyroSpeed[0] = panel.addValueRow(input, getString(R.string.clue_qm_gyro_sensitivity), null, speedLabel(Math.round(gs.sensitivity * 10)),
                v -> panel.choose(gyroSpeed[0].anchor(), gyroSpeeds, speedIndex(Math.round(bridge.gyroSettings().sensitivity * 10)), i -> {
                    bridge.setGyroSetting(GyroSettings.KEY_SENSITIVITY, GYRO_SPEEDS[i]);
                    gyroSpeed[0].setValue(gyroSpeeds[i]);
                }));

        // ---- Keys ----
        List<com.clue.ui.QuickMenuPanel.Key> chips = new ArrayList<>();
        if (!PreferenceConfiguration.readPreferences(game).disableDefaultExtraKeys) {
            addKey(chips, panel, pc, new String[]{"Esc"}, KeyboardTranslator.VK_ESCAPE);
            addKey(chips, panel, pc, new String[]{"F11"}, KeyboardTranslator.VK_F11);
            addKey(chips, panel, pc, new String[]{"Alt", "F4"}, KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_F4);
            addKey(chips, panel, pc, new String[]{"Alt", "Enter"}, KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_RETURN);
            addKey(chips, panel, pc, new String[]{"Ctrl", "V"}, KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_V);
            addKey(chips, panel, pc, new String[]{"Win"}, KeyboardTranslator.VK_LWIN);
            addKey(chips, panel, pc, new String[]{"Ctrl", "Alt", "Tab"}, KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_TAB);
            addKey(chips, panel, pc, new String[]{"Win", "D"}, KeyboardTranslator.VK_LWIN, KeyboardTranslator.VK_D);
            addKey(chips, panel, pc, new String[]{"Win", "Shift", "←"}, KeyboardTranslator.VK_LWIN, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_LEFT);
            addKey(chips, panel, pc, new String[]{"Win", "G"}, KeyboardTranslator.VK_LWIN, KeyboardTranslator.VK_G);
            addKey(chips, panel, pc, new String[]{"Ctrl", "Shift", "Esc"}, KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_ESCAPE);
            addKey(chips, panel, pc, new String[]{"Shift", "Tab"}, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_TAB);
        }
        // Shortcuts imported from a file in Settings (Artemis' format)
        boolean importFailed = false;
        String imported = game.getSharedPreferences(PREF_NAME, Activity.MODE_PRIVATE).getString(KEY_NAME, "");
        if (!TextUtils.isEmpty(imported)) {
            List<CustomShortcuts.Entry> shortcuts = new ArrayList<>();
            try {
                CustomShortcuts.parse(imported, shortcuts);
            } catch (Exception e) {
                e.printStackTrace();
                importFailed = true; // said over the menu once it shows
            }
            for (CustomShortcuts.Entry sc : shortcuts) {
                addKeyCodes(chips, panel, pc, new String[]{sc.name}, sc.keys);
            }
        }
        panel.addKeys(keys, chips);

        // ---- PC ----
        // Where the host advertised file transfer: fetch a file into Downloads/Clue
        if (game.canGetFileInStream()) {
            panel.addActionRow(pcTab, R.drawable.clue_ic_download, getString(R.string.clue_files_get),
                    getString(R.string.clue_files_get_stream_sub),
                    v -> panel.close(() -> run(new MenuOption(null, true, game::getFileFromMenu))));
        }
        // Where the host shares folders with this device: browse them, saving to Downloads/Clue
        if (game.canBrowseFoldersInStream()) {
            panel.addActionRow(pcTab, R.drawable.clue_ic_grid, getString(R.string.clue_folders),
                    getString(R.string.clue_files_get_stream_sub),
                    v -> panel.close(() -> run(new MenuOption(null, true, game::browseFoldersFromMenu))));
        }
        panel.addSection(pcTab, game.getString(R.string.clue_qm_sec_commands, pc));
        ArrayList<String> serverCmds = game.getServerCmds();
        if (serverCmds != null && !serverCmds.isEmpty()) {
            for (int i = 0; i < serverCmds.size(); i++) {
                final int index = i;
                final String cmd = serverCmds.get(i);
                panel.addActionRow(pcTab, R.drawable.clue_ic_terminal, cmd, null, v -> {
                    // CLUE: one toast, over the menu: what ran, or that the PC could not take it
                    if (game.sendExecServerCmd(index)) {
                        panel.toast(game.getString(R.string.clue_qm_ran, cmd));
                    } else {
                        panel.note(getString(R.string.game_menu_server_cmd_failed));
                    }
                });
            }
        } else {
            panel.addActionRow(pcTab, 0, getString(R.string.clue_qm_no_commands), null, null);
        }
        // Rubylight's End session: leave the game running on the PC and release the stream's screen
        if (game.endSessionOffered()) {
            panel.addSection(pcTab, getString(R.string.clue_qm_sec_session));
            panel.addActionRow(pcTab, R.drawable.clue_ic_stop, getString(R.string.clue_qm_end_session),
                    game.getString(R.string.clue_qm_end_session_sub, app, pc), v -> confirm(
                            getString(R.string.clue_qm_end_session_title),
                            game.getString(R.string.clue_qm_end_session_text, app, pc),
                            getString(R.string.clue_qm_end_session), false,
                            () -> panel.closeThenRun(game::endSessionConfirmed)));
        }
        addBitrateRow(panel, pcTab);
        panel.addSection(pcTab, getString(R.string.clue_qm_sec_overlay));
        meterRow[0] = panel.addValueRow(pcTab, getString(R.string.clue_qm_frame_meter), null, meterNames[hud],
                v -> panel.choose(meterRow[0].anchor(), meterNames, bridge.hudLevel(), i -> {
                    bridge.setHudLevel(i);
                    meterRow[0].setValue(meterNames[i]);
                    overlayTile[0].set(meterNames[i], i > 0);
                }));
        final com.clue.ui.QuickMenuPanel.Row[] posRow = new com.clue.ui.QuickMenuPanel.Row[1];
        posRow[0] = panel.addValueRow(pcTab, getString(R.string.clue_qm_position), null, positions[bridge.meterPosition()],
                v -> panel.choose(posRow[0].anchor(), positions, bridge.meterPosition(), i -> {
                    bridge.setMeterPosition(i);
                    posRow[0].setValue(positions[i]);
                }));

        // ---- Footer ----
        panel.setFooter(getString(R.string.clue_qm_return), null,
                getString(R.string.game_menu_disconnect), () -> confirm(
                        getString(R.string.clue_qm_disconnect_title),
                        game.getString(R.string.clue_qm_disconnect_text, app, pc),
                        getString(R.string.game_menu_disconnect), false,
                        () -> panel.closeThenRun(game::disconnect)),
                getString(R.string.clue_qm_quit), () -> confirm(
                        game.getString(R.string.clue_qm_quit_title, app),
                        game.getString(R.string.clue_qm_quit_text, pc),
                        getString(R.string.clue_qm_quit), true,
                        () -> panel.closeThenRun(game::quitConfirmed)));

        panel.setOnClosed(() -> {
            if (currentDialog == panel.dialog()) currentDialog = null;
            syncPadMenu();
        });
        currentDialog = panel.dialog();
        currentPanel = panel;
        panel.show(device != null); // opened with a controller: start focused
        syncPadMenu();
        if (importFailed) {
            panel.note(getString(R.string.wrong_import_format));
        }
    }

    // The Stream section's live bitrate, only on hosts that let the client change it (StreamBitrate).
    // The request runs off the UI thread; the row shows the rate the host applied.
    private void addBitrateRow(com.clue.ui.QuickMenuPanel panel, int tab) {
        final StreamBitrate bitrate = bridge.liveBitrate();
        if (bitrate == null) {
            return;
        }
        panel.addSection(tab, getString(R.string.clue_qm_sec_stream));
        final com.clue.ui.QuickMenuPanel.Row[] row = new com.clue.ui.QuickMenuPanel.Row[1];
        row[0] = panel.addValueRow(tab, getString(R.string.clue_qm_bitrate), getString(R.string.clue_qm_bitrate_sub),
                com.clue.net.LiveBitrate.label(bitrate.currentKbps()), v -> {
                    final int[] kbps = com.clue.net.LiveBitrate.choices(bitrate.currentKbps());
                    String[] labels = new String[kbps.length];
                    for (int i = 0; i < kbps.length; i++) {
                        labels[i] = com.clue.net.LiveBitrate.label(kbps[i]);
                    }
                    panel.choose(row[0].anchor(), labels, com.clue.net.LiveBitrate.indexOf(kbps, bitrate.currentKbps()), i -> {
                        if (kbps[i] == bitrate.currentKbps()) {
                            return;
                        }
                        boolean sent = bitrate.set(kbps[i], r -> {
                            row[0].setValue(com.clue.net.LiveBitrate.label(bitrate.currentKbps()));
                            panel.toast(r.ok()
                                    ? game.getString(R.string.clue_qm_bitrate_set, com.clue.net.LiveBitrate.label(r.appliedKbps))
                                    : game.getString(R.string.clue_qm_bitrate_failed, r.error));
                        });
                        if (sent) {
                            row[0].setValue(getString(R.string.clue_qm_bitrate_sending));
                        }
                    });
                });
    }

    // A key chip that sends its keys and says so, keeping the menu open
    private void addKey(List<com.clue.ui.QuickMenuPanel.Key> chips, com.clue.ui.QuickMenuPanel panel, String pc,
                        String[] parts, int... codes) {
        short[] keys = new short[codes.length];
        for (int i = 0; i < codes.length; i++) keys[i] = (short) codes[i];
        addKeyCodes(chips, panel, pc, parts, keys);
    }

    private void addKeyCodes(List<com.clue.ui.QuickMenuPanel.Key> chips, com.clue.ui.QuickMenuPanel panel, String pc,
                             String[] parts, short[] codes) {
        chips.add(new com.clue.ui.QuickMenuPanel.Key(parts, v -> sendAndTell(panel, parts, codes, pc)));
    }

    private void sendAndTell(com.clue.ui.QuickMenuPanel panel, String[] parts, short[] codes, String pc) {
        sendKeys(codes);
        panel.toast(game.getString(R.string.clue_qm_sent_keys, TextUtils.join("+", parts), pc));
    }

    // The mockups' confirm dialog: title, text, Cancel and the action, the action focused; a
    // danger action (Quit, which loses what is unsaved) in the danger colour
    private void confirm(String title, String text, String action, boolean danger, Runnable onAction) {
        // CLUE: one at a time: a double tap on Quit or Disconnect stacked two
        if (confirmDialog != null && confirmDialog.isShowing()) {
            return;
        }
        // CLUE: the action runs once, even for a second tap on the button before the dialog is gone
        final boolean[] done = {false};
        // CLUE: hideMenu closes it with the menu
        confirmDialog = com.clue.ui.ClueDialog.confirm(game, title, text, action, danger, () -> {
            if (!done[0]) {
                done[0] = true;
                onAction.run();
            }
        }, null);
    }

    @Override
    public void hideMenu() {
        // CLUE: what the menu was about to do goes with it (picture-in-picture, stop, a reconnect):
        // the action a closing card would run, and the ones waiting for the game window's focus
        if (currentPanel != null) {
            currentPanel.dropPending();
            currentPanel = null;
        }
        handler.removeCallbacksAndMessages(null);
        if (currentDialog != null && currentDialog.isShowing()) {
            currentDialog.dismiss();
        }
        currentDialog = null;
        if (confirmDialog != null && confirmDialog.isShowing()) {
            confirmDialog.dismiss();
        }
        confirmDialog = null;
        syncPadMenu();
    }

    @Override
    public boolean isMenuOpen() {
        return currentDialog != null && currentDialog.isShowing();
    }

    // The window the USB-driver pads' keys go to: a confirmation over the menu, else the menu
    @Override
    public android.app.Dialog padKeyTarget() {
        if (confirmDialog != null && confirmDialog.isShowing()) {
            return confirmDialog;
        }
        return isMenuOpen() ? currentDialog : null;
    }
}
