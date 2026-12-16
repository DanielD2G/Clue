package com.clue.menu;

// CLUE: ported from Artemis' GameMenu (ClassicOldSong/moonlight-android, GPL-3.0). Menu entries,
// order and actions are Artemis'; the changes for Clue are marked CLUE.

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import com.limelight.Game;
import com.limelight.R;
import com.clue.menu.GameInputDevice;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.preferences.PreferenceConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Provide options for ongoing Game Stream.
 * <p>
 * Shown on back action in game activity.
 */
public class GameMenu implements Game.GameMenuCallbacks {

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

    public GameMenu(Game game, QuickMenuBridge bridge) {
        this.game = game;
        this.bridge = bridge;
        this.dialogScreenContext = game;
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
            new Handler(Looper.getMainLooper()).postDelayed(() -> runWithGameFocus(runnable), TEST_GAME_FOCUS_DELAY);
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

    private void showMenuDialog(String title, MenuOption[] options) {
        int themeResId = game.getApplicationInfo().theme;

        Context themedContext = new ContextThemeWrapper(dialogScreenContext, themeResId);
        AlertDialog.Builder builder = new AlertDialog.Builder(themedContext);
        builder.setTitle(title);

        final ArrayAdapter<String> actions = new ArrayAdapter<>(themedContext, android.R.layout.simple_list_item_1);

        builder.setAdapter(actions, (dialog, which) -> {
            String label = actions.getItem(which);
            for (MenuOption option : options) {
                if (label != null && label.equals(option.label)) {
                    run(option);
                    break;
                }
            }
        });

        builder.setOnCancelListener(dialog -> hideMenu());

        if (currentDialog != null) {
            currentDialog.dismiss();
        }
        currentDialog = builder.show();

        Window window = currentDialog.getWindow();

        if (window != null) {
            View decorView = window.getDecorView();
            decorView.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {

                    decorView.getViewTreeObserver().removeOnGlobalLayoutListener(this);

                    new Handler(Looper.getMainLooper()).post(() -> {
                        for (MenuOption option : options) {
                            actions.add(option.label);
                        }
                        actions.notifyDataSetChanged();
                    });
                }
            });
        }
    }

    // CLUE: the special keys, which the quick menu panel lists inline
    private List<MenuOption> buildSpecialKeyOptions() {
        List<MenuOption> options = new ArrayList<>();

        if(!PreferenceConfiguration.readPreferences(game).disableDefaultExtraKeys){
            options.add(new MenuOption(getString(R.string.game_menu_send_keys_esc),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_ESCAPE})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_f11),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_F11})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_alt_f4),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_F4})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_alt_enter),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_RETURN})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_ctrl_v),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_V})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_win),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LWIN})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_win_d),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LWIN, KeyboardTranslator.VK_D})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_win_g),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LWIN, KeyboardTranslator.VK_G})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_ctrl_alt_tab),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_TAB})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_shift_tab),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_TAB})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_win_shift_left),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LWIN, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_LEFT})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_ctrl_alt_shift_f1),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LCONTROL,KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_F1})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_ctrl_alt_shift_f12),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LCONTROL,KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_F12})));

            options.add(new MenuOption(getString(R.string.game_menu_send_keys_alt_b),
                    () -> sendKeys(new short[]{KeyboardTranslator.VK_LWIN, KeyboardTranslator.VK_LMENU, KeyboardTranslator.VK_B})));
        }

        // Import custom shortcuts
        SharedPreferences preferences = game.getSharedPreferences(PREF_NAME, Activity.MODE_PRIVATE);
        String value = preferences.getString(KEY_NAME,"");

        if(!TextUtils.isEmpty(value)){
            // CLUE: Artemis' parsing loop lives in CustomShortcuts (unit tested); same behavior,
            // shortcuts read before a bad one are kept
            List<CustomShortcuts.Entry> shortcuts = new ArrayList<>();
            try {
                CustomShortcuts.parse(value, shortcuts);
            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(game,getString(R.string.wrong_import_format),Toast.LENGTH_SHORT).show();
            }
            for (CustomShortcuts.Entry sc : shortcuts) {
                final short[] keyCodes = sc.keys;
                options.add(new MenuOption(sc.name, () -> sendKeys(keyCodes)));
            }
        }
        return options;
    }

    private void showServerCmd(ArrayList<String> serverCmds) {
        List<MenuOption> options = new ArrayList<>();

        AtomicInteger index = new AtomicInteger(0);
        for (String str : serverCmds) {
            final int finalI = index.getAndIncrement();
            options.add(new MenuOption("> " + str, true, () -> game.sendExecServerCmd(finalI)));
        }

        options.add(new MenuOption(getString(R.string.game_menu_cancel), null));

        showMenuDialog(getString(R.string.game_menu_server_cmd), options.toArray(new MenuOption[options.size()]));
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
        final String pc = bridge.pcName() != null ? bridge.pcName() : getString(R.string.clue_qm_the_pc);
        final String app = bridge.appName();

        // Header: what is streaming
        int launchMode = bridge.modeId();
        if (launchMode == com.clue.net.LaunchModes.XBOX_ID) {
            panel.setHeader(panel.artGradient(0xFF1D9A1D, 0xFF0B4F0B), R.drawable.clue_home_ic_xbox, app, bridge::sessionLine);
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
        if (device != null) {
            String name = device.getClueName();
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
        if (device != null) {
            for (MenuOption o : device.getGameMenuOptions()) {
                panel.addActionRow(input, R.drawable.clue_ic_chevron_right, o.label, null,
                        v -> panel.close(() -> run(o)));
            }
        }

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
        String imported = game.getSharedPreferences(PREF_NAME, Activity.MODE_PRIVATE).getString(KEY_NAME, "");
        if (!TextUtils.isEmpty(imported)) {
            List<CustomShortcuts.Entry> shortcuts = new ArrayList<>();
            try {
                CustomShortcuts.parse(imported, shortcuts);
            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(game, getString(R.string.wrong_import_format), Toast.LENGTH_SHORT).show();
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
                    game.sendExecServerCmd(index);
                    panel.toast(game.getString(R.string.clue_qm_ran, cmd));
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
                            getString(R.string.clue_qm_end_session),
                            () -> panel.close(game::endSessionConfirmed)));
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
                        getString(R.string.game_menu_disconnect),
                        () -> panel.close(game::disconnect)),
                getString(R.string.clue_qm_quit), () -> confirm(
                        game.getString(R.string.clue_qm_quit_title, app),
                        game.getString(R.string.clue_qm_quit_text, pc),
                        getString(R.string.clue_qm_quit),
                        () -> panel.close(game::quitConfirmed)));

        panel.setOnClosed(() -> {
            if (currentDialog == panel.dialog()) currentDialog = null;
        });
        currentDialog = panel.dialog();
        panel.show(device != null); // opened with a controller: start focused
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

    // The mockups' confirm dialog: title, text, Cancel and the action, the action focused
    private void confirm(String title, String text, String action, Runnable onAction) {
        AlertDialog d = new AlertDialog.Builder(game, R.style.ClueDialog)
                .setTitle(title)
                .setMessage(text)
                .setNegativeButton(R.string.clue_qm_cancel, null)
                .setPositiveButton(action, (dialog, which) -> onAction.run())
                .create();
        confirmDialog = d; // CLUE: hideMenu closes it with the menu
        d.show();
        android.widget.Button b = d.getButton(AlertDialog.BUTTON_POSITIVE);
        if (b != null) b.requestFocus();
    }

    @Override
    public void hideMenu() {
        if (currentDialog != null && currentDialog.isShowing()) {
            currentDialog.dismiss();
        }
        currentDialog = null;
        if (confirmDialog != null && confirmDialog.isShowing()) {
            confirmDialog.dismiss();
        }
        confirmDialog = null;
    }

    @Override
    public boolean isMenuOpen() {
        return currentDialog != null && currentDialog.isShowing();
    }
}
