package com.limelight;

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

import com.clue.menu.CustomShortcuts;
import com.limelight.binding.input.GameInputDevice;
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
    private final Context dialogScreenContext;

    private android.app.Dialog currentDialog; // CLUE: the quick menu panel or a list dialog

    public GameMenu(Game game, Context dialogScreenContext) {
        this.game = game;
        this.dialogScreenContext = dialogScreenContext;
    }

    public GameMenu(Game game) {
        this.game = game;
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

    private void showSpecialKeysMenu() {
        List<MenuOption> options = buildSpecialKeyOptions();
        options.add(new MenuOption(getString(R.string.game_menu_cancel), null));

        showMenuDialog(getString(R.string.game_menu_send_keys), options.toArray(new MenuOption[options.size()]));
    }

    // CLUE: split out of showSpecialKeysMenu() so the quick menu panel can list them inline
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

    private void showAdvancedMenu(GameInputDevice device) {
        List<MenuOption> options = buildAdvancedOptions(device, true);
        options.add(new MenuOption(getString(R.string.game_menu_cancel), null));
        showMenuDialog(getString(R.string.game_menu_advanced), options.toArray(new MenuOption[options.size()]));
    }

    // CLUE: split out of showAdvancedMenu(); the panel lists "Send keys" as its own section
    private List<MenuOption> buildAdvancedOptions(GameInputDevice device, boolean withSendKeys) {
        List<MenuOption> options = new ArrayList<>();
        if (game.allowChangeMouseMode) {
            options.add(new MenuOption(getString(R.string.game_menu_select_mouse_mode), true, () -> game.selectMouseMode(dialogScreenContext)));
        }

        options.add(new MenuOption(getString(R.string.game_menu_toggle_hud), true, game::toggleHUD));
        options.add(new MenuOption(getString(R.string.game_menu_toggle_floating_button), true, game::toggleFloatingButtonVisibility));
        options.add(new MenuOption(getString(R.string.game_menu_toggle_keyboard_model), true, game::toggleKeyboardController));
        if (!game.isOnExternalDisplay()) {
            options.add(new MenuOption(getString(R.string.game_menu_toggle_virtual_model), true, game::toggleVirtualController));
        }
        options.add(new MenuOption(getString(R.string.game_menu_toggle_virtual_keyboard_model), true, game::toggleFullKeyboard));
        options.add(new MenuOption(getString(R.string.game_menu_task_manager), true, () -> sendKeys(new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_ESCAPE})));

        // This is a UI navigation action, so it should not use withGameFocus.
        if (withSendKeys) {
            options.add(new MenuOption(getString(R.string.game_menu_send_keys), () -> {
                hideMenu();
                showSpecialKeysMenu();
            }));
        }

        options.add(new MenuOption(getString(R.string.game_menu_switch_touch_sensitivity_model), true, game::switchTouchSensitivity));
        if (device != null) {
            options.addAll(device.getGameMenuOptions());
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

    public void showMenu(GameInputDevice device) {
        List<MenuOption> options = new ArrayList<>();

        options.add(new MenuOption(getString(R.string.game_menu_disconnect), game::disconnect));

        options.add(new MenuOption(getString(R.string.game_menu_quit_session), game::quit));

        options.add(new MenuOption(getString(R.string.game_menu_upload_clipboard), true,
                () -> game.sendClipboard(true)));

        options.add(new MenuOption(getString(R.string.game_menu_fetch_clipboard), true,
                () -> game.getClipboard(0)));

        options.add(new MenuOption(getString(R.string.game_menu_server_cmd), true,
                () -> {
                    ArrayList<String> serverCmds = game.getServerCmds();
                    // CLUE: null when the host sent no list (Sunshine/GFE, or details not polled)
                    if (serverCmds == null || serverCmds.isEmpty()) {
                        int themeResId = game.getApplicationInfo().theme;
                        Context themedContext = new ContextThemeWrapper(dialogScreenContext, themeResId);
                        new AlertDialog.Builder(themedContext)
                                .setTitle(R.string.game_dialog_title_server_cmd_empty)
                                .setMessage(R.string.game_dialog_message_server_cmd_empty)
                                .show();
                    } else {
                        hideMenu();
                        this.showServerCmd(serverCmds);
                    }
                }));

        options.add(new MenuOption(getString(R.string.game_menu_toggle_keyboard), true,
                game::toggleKeyboard));

        options.add(new MenuOption(getString(game.isZoomModeEnabled() ? R.string.game_menu_disable_zoom_mode : R.string.game_menu_enable_zoom_mode), true,
                game::toggleZoomMode));

        if (dialogScreenContext == game) {
            options.add(new MenuOption(getString(R.string.game_menu_rotate_screen), true,
                    game::rotateScreen));
        }

        // CLUE: DroidDeck-style side panel instead of Artemis' list dialog. Same entries,
        // grouped into tabs of collapsible cards (addPanelTabs): disconnect / quit go behind the
        // power button, the soft keyboard and the mouse mode are also the big bottom buttons.
        com.clue.ui.QuickMenuPanel panel = new com.clue.ui.QuickMenuPanel(dialogScreenContext,
                getString(R.string.quick_menu_title));
        panel.setOnCancel(this::hideMenu);
        panel.addHeaderButton(R.drawable.ic_clue_meter, getString(R.string.game_menu_toggle_hud),
                () -> panelRun(new MenuOption(null, true, game::toggleHUD)));
        panel.addHeaderButton(R.drawable.ic_clue_keyboard, getString(R.string.game_menu_toggle_keyboard),
                () -> panelRun(new MenuOption(null, true, game::toggleKeyboard)));
        int[] moreTab = {-1};
        panel.addHeaderButton(R.drawable.ic_clue_qm_more, getString(R.string.clue_qm_more),
                () -> panel.selectTab(moreTab[0]));
        panel.setPower(getString(R.string.clue_qm_end_session), getString(R.string.clue_qm_stop_title),
                getString(R.string.game_menu_cancel),
                new com.clue.ui.QuickMenuPanel.Item(getString(R.string.game_menu_disconnect),
                        () -> panelRun(options.get(0))),
                new com.clue.ui.QuickMenuPanel.Item(getString(R.string.game_menu_quit_session),
                        // CLUE: the popover is the confirmation, so no second "are you sure" dialog
                        () -> panelRun(new MenuOption(null, game::quitConfirmed))));
        moreTab[0] = addPanelTabs(panel, device, options);

        panel.addBottomButton(getString(R.string.clue_qm_pc_keyboard),
                () -> panelRun(new MenuOption(null, true, game::toggleKeyboard)));
        if (game.allowChangeMouseMode) {
            panel.addBottomButton(getString(R.string.clue_qm_mouse_mode),
                    () -> panelRun(new MenuOption(null, true, () -> game.selectMouseMode(dialogScreenContext))));
        } else {
            panel.addBottomButton(getString(R.string.clue_qm_card_overlay),
                    () -> panelRun(new MenuOption(null, true, game::toggleHUD)));
        }

        if (currentDialog != null) {
            currentDialog.dismiss();
        }
        currentDialog = panel.dialog();
        panel.show();
    }

    // CLUE: the quick menu tabs. Every entry of Artemis' menu and advanced menu has a place:
    // Input (touch, controller, on-screen controls), Performance, Display, Keyboard and keys,
    // Clipboard, More (server commands). Returns the index of the More tab.
    private int addPanelTabs(com.clue.ui.QuickMenuPanel panel, GameInputDevice device, List<MenuOption> menu) {
        // The menu entries built in showMenu(), found by label so the cards run the same options
        MenuOption upload = null, fetch = null, zoom = null, rotate = null;
        for (MenuOption o : menu) {
            if (o.label.equals(getString(R.string.game_menu_upload_clipboard))) upload = o;
            else if (o.label.equals(getString(R.string.game_menu_fetch_clipboard))) fetch = o;
            else if (o.label.equals(getString(R.string.game_menu_enable_zoom_mode))
                    || o.label.equals(getString(R.string.game_menu_disable_zoom_mode))) zoom = o;
            else if (o.label.equals(getString(R.string.game_menu_rotate_screen))) rotate = o;
        }

        // Input
        int input = panel.addTab(R.drawable.ic_clue_qm_gamepad, getString(R.string.clue_qm_tab_input));
        List<MenuOption> touch = new ArrayList<>();
        if (game.allowChangeMouseMode) {
            touch.add(new MenuOption(getString(R.string.game_menu_select_mouse_mode), true,
                    () -> game.selectMouseMode(dialogScreenContext)));
        }
        touch.add(new MenuOption(getString(R.string.game_menu_switch_touch_sensitivity_model), true,
                game::switchTouchSensitivity));
        String[] modes = game.getResources().getStringArray(R.array.mouse_mode_names);
        int mode = game.clueMouseMode();
        panel.addCard(input, getString(R.string.clue_qm_card_touch),
                game.getString(R.string.clue_qm_state, getString(R.string.clue_qm_mouse_mode),
                        mode >= 0 && mode < modes.length ? modes[mode] : "—"),
                null, () -> panelItems(touch));
        if (device != null) {
            List<MenuOption> pad = device.getGameMenuOptions();
            panel.addCard(input, getString(R.string.clue_qm_card_controller),
                    getString(R.string.clue_qm_controller_summary), null, () -> panelItems(pad));
        } else {
            panel.addCard(input, getString(R.string.clue_qm_card_controller),
                    getString(R.string.clue_qm_controller_none), getString(R.string.clue_qm_chip_no_controller), null);
        }
        List<MenuOption> onscreen = new ArrayList<>();
        if (!game.isOnExternalDisplay()) {
            onscreen.add(new MenuOption(getString(R.string.game_menu_toggle_virtual_model), true, game::toggleVirtualController));
        }
        onscreen.add(new MenuOption(getString(R.string.game_menu_toggle_keyboard_model), true, game::toggleKeyboardController));
        onscreen.add(new MenuOption(getString(R.string.game_menu_toggle_floating_button), true, game::toggleFloatingButtonVisibility));
        panel.addCard(input, getString(R.string.clue_qm_card_onscreen),
                game.getString(R.string.clue_qm_state, getString(R.string.clue_qm_onscreen_controller),
                        getString(game.clueOnscreenControllerShown() ? R.string.clue_qm_on : R.string.clue_qm_off)),
                null, () -> panelItems(onscreen));

        // Performance
        int perf = panel.addTab(R.drawable.ic_clue_meter, getString(R.string.clue_qm_tab_performance));
        int hud = game.clueHudLevel();
        List<MenuOption> overlay = new ArrayList<>();
        overlay.add(new MenuOption(getString(R.string.game_menu_toggle_hud), true, game::toggleHUD));
        panel.addCard(perf, getString(R.string.clue_qm_card_overlay),
                getString(hud == 0 ? R.string.clue_qm_overlay_off
                        : hud == 1 ? R.string.clue_qm_overlay_meter : R.string.clue_qm_overlay_stats),
                null, () -> panelItems(overlay), true);

        // Display
        int display = panel.addTab(R.drawable.ic_clue_qm_display, getString(R.string.clue_qm_tab_display));
        List<MenuOption> view = new ArrayList<>();
        if (zoom != null) view.add(zoom);
        if (rotate != null) view.add(rotate);
        panel.addCard(display, getString(R.string.clue_qm_card_view),
                game.getString(R.string.clue_qm_state, getString(R.string.clue_qm_pan_zoom),
                        getString(game.isZoomModeEnabled() ? R.string.clue_qm_on : R.string.clue_qm_off)),
                null, () -> panelItems(view), true);

        // Keyboard and keys
        int keysTab = panel.addTab(R.drawable.ic_clue_keyboard, getString(R.string.clue_qm_tab_keys));
        List<MenuOption> keyboard = new ArrayList<>();
        keyboard.add(new MenuOption(getString(R.string.game_menu_toggle_keyboard), true, game::toggleKeyboard));
        keyboard.add(new MenuOption(getString(R.string.game_menu_toggle_virtual_keyboard_model), true, game::toggleFullKeyboard));
        keyboard.add(new MenuOption(getString(R.string.game_menu_task_manager), true,
                () -> sendKeys(new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_ESCAPE})));
        panel.addCard(keysTab, getString(R.string.clue_qm_card_keyboard), getString(R.string.clue_qm_keyboard_summary),
                null, () -> panelItems(keyboard));
        List<MenuOption> keys = buildSpecialKeyOptions();
        panel.addCard(keysTab, getString(R.string.game_menu_send_keys), getString(R.string.clue_qm_keys_summary),
                game.getResources().getQuantityString(R.plurals.clue_qm_keys_count, keys.size(), keys.size()),
                () -> panelItems(keys));

        // Clipboard
        int clip = panel.addTab(R.drawable.ic_clue_qm_clipboard, getString(R.string.clue_qm_tab_clipboard));
        List<MenuOption> clipboard = new ArrayList<>();
        if (upload != null) clipboard.add(upload);
        if (fetch != null) clipboard.add(fetch);
        panel.addCard(clip, getString(R.string.clue_qm_card_clipboard), getString(R.string.clue_qm_clipboard_summary),
                null, () -> panelItems(clipboard), true);

        // More: server commands
        int more = panel.addTab(R.drawable.ic_clue_qm_more, getString(R.string.clue_qm_more));
        ArrayList<String> serverCmds = game.getServerCmds();
        if (serverCmds != null && !serverCmds.isEmpty()) {
            panel.addCard(more, getString(R.string.game_menu_server_cmd), getString(R.string.clue_qm_server_summary),
                    null, () -> {
                        List<MenuOption> cmds = new ArrayList<>();
                        for (int i = 0; i < serverCmds.size(); i++) {
                            final int index = i;
                            cmds.add(new MenuOption(serverCmds.get(i), true, () -> game.sendExecServerCmd(index)));
                        }
                        return panelItems(cmds);
                    }, true);
        } else {
            panel.addCard(more, getString(R.string.game_menu_server_cmd), getString(R.string.clue_qm_server_none),
                    null, null);
        }
        return more;
    }

    // CLUE: closes the panel, then runs the entry the way Artemis' list did (after the game
    // window has focus again when the entry asks for it)
    private void panelRun(MenuOption option) {
        hideMenu();
        run(option);
    }

    private List<com.clue.ui.QuickMenuPanel.Item> panelItems(List<MenuOption> options) {
        List<com.clue.ui.QuickMenuPanel.Item> items = new ArrayList<>();
        for (MenuOption o : options) {
            items.add(new com.clue.ui.QuickMenuPanel.Item(o.label, () -> panelRun(o)));
        }
        return items;
    }

    @Override
    public void hideMenu() {
        if (currentDialog != null && currentDialog.isShowing()) {
            currentDialog.dismiss();
        }
        currentDialog = null;
    }

    @Override
    public boolean isMenuOpen() {
        return currentDialog != null && currentDialog.isShowing();
    }
}
