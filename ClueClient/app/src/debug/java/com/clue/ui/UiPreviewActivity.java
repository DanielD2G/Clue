package com.clue.ui;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

import com.clue.launcher.GamePage;
import com.clue.trace.FrameTrace;
import com.clue.trace.TraceSession;
import com.limelight.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Debug builds only: shows the in-stream screens without a host, for screenshots and design
 * review (DroidDeck calls this its "UI zoo"). The frame meter is fed a synthetic 120 fps trace
 * with jitter and an occasional repeated frame, through the real TraceSession/FrameMeterStats path.
 *
 * adb shell am start -n com.clue.client.debug/com.clue.ui.UiPreviewActivity --es screen meter
 * screens: meter (default, compact), detail (full meter), menu, connecting, game, pcs, dialog
 * dialog extras: --es dialog busy (default)|wait|pair|confirm|action|help|add, --ef fraction 0.45 (busy; -1 sweeps)
 * game extras: --es kind game|app|mode (default game), --ez asleep true, --ez library false (no
 * store, installed, play time or hero art), --es mode desktop|xbox|second|mirror
 */
public class UiPreviewActivity extends Activity {
    private static final long VSYNC_NS = 8_333_333L;

    private HandlerThread feeder;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private android.widget.FrameLayout pageRoot; // game / pcs screens

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN);
        String first = getIntent().getStringExtra("screen");
        if ("dialog".equals(first)) {
            showDialog(getIntent().getStringExtra("dialog"));
            return;
        }
        if ("game".equals(first) || "pcs".equals(first)) {
            PagePreviews.show(this, first, ui, root -> pageRoot = root);
            return;
        }
        setContentView(R.layout.activity_game);

        // A stand-in for game video behind the overlays
        GradientDrawable scene = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF3A2A4A, 0xFF1D3B52, 0xFF5A3A22});
        findViewById(R.id.backgroundTouchView).setBackground(scene);
        findViewById(R.id.surfaceView).setVisibility(View.GONE);

        String screen = getIntent().getStringExtra("screen");
        if (screen == null) screen = "meter";
        switch (screen) {
            case "connecting":
                showConnecting();
                break;
            case "menu":
                findViewById(R.id.connectingOverlay).setVisibility(View.GONE);
                startMeter(false);
                ui.postDelayed(this::showMenu, 400);
                break;
            case "detail":
                findViewById(R.id.connectingOverlay).setVisibility(View.GONE);
                startMeter(true);
                break;
            default:
                findViewById(R.id.connectingOverlay).setVisibility(View.GONE);
                startMeter(false);
        }
    }

    // Clue's dialogs over the launcher's background, as the launcher shows them
    private void showDialog(String which) {
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundResource(R.drawable.launcher_bg_default);
        setContentView(root);
        ui.postDelayed(() -> {
            switch (which == null ? "busy" : which) {
                case "pair":
                    com.clue.launcher.PcsPage.showPairing(this, "DanielsPC", "2002");
                    break;
                case "confirm":
                    ClueDialog.confirm(this, "Quit Desktop?", "Anything not saved on DanielsPC is lost.", "Quit",
                            true, null, null);
                    break;
                case "action":
                    ClueDialog.show(this, "Clue 0.2.2 is available", "You have 0.2.1. Download it now?", null,
                            new CharSequence[]{"Later", "Download"}, null);
                    break;
                case "help":
                    ClueDialog.show(this, getString(R.string.clue_tab_help), getText(R.string.clue_help_text), null, null, null);
                    break;
                case "add": {
                    android.widget.EditText field = ClueDialog.field(this, "192.168.0.",
                            android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
                    ClueDialog.show(this, getString(R.string.clue_pcs_add), getString(R.string.clue_pcs_add_text),
                            ClueDialog.fieldBox(this, field), new CharSequence[]{"Cancel", getString(R.string.clue_pcs_add_button)}, null);
                    field.requestFocus();
                    break;
                }
                case "wait":
                    ClueDialog.busy(this, "Connecting to DanielsPC", "Starting the stream…", null);
                    break;
                default: {
                    android.app.Dialog d = ClueDialog.busy(this, "Downloading Clue 0.2.1", "clue-0.2.1-game.apk", () -> {
                    });
                    float f = getIntent().getFloatExtra("fraction", 0.45f);
                    if (f >= 0f) {
                        ui.postDelayed(() -> ClueDialog.setBusyProgress(d, f), 600);
                    }
                }
            }
        }, 300);
    }

    private void showConnecting() {
        ConnectingScreen cs = new ConnectingScreen(this, this::finish);
        cs.setPcName("DanielsPC");
        String[] stages = {"platform initialization", "name resolution", "audio stream initialization",
                "RTSP handshake", "control stream initialization", "video stream initialization"};
        for (int i = 0; i < stages.length; i++) {
            final String s = stages[i];
            ui.postDelayed(() -> cs.onStage(getString(R.string.conn_starting) + " " + s), 600L * (i + 1));
        }
    }

    private void startMeter(boolean detail) {
        FrameMeterView meter = findViewById(R.id.frameMeter);
        meter.setStreamInfo(2560, 1600, 120, "HEVC 10");
        // The glass 16dp from the corner, as Game places it
        View box = (View) meter.getParent();
        android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) box.getLayoutParams();
        int edge = Math.round(16 * getResources().getDisplayMetrics().density);
        lp.leftMargin = edge - meter.shadowPadLeft();
        lp.topMargin = edge - meter.shadowPadTop();
        box.setLayoutParams(lp);
        meter.setDecoderNumbers(0.1f, 119.8f, 2.1f, 3.4f);
        meter.setHdr(false);
        meter.setStyle(detail ? FrameMeterView.FULL : FrameMeterView.COMPACT);
        meter.show();

        // Synthetic per-frame trace through the real TraceSession path
        TraceSession session = TraceSession.start(this, new java.util.HashMap<>());
        FrameTrace ft = session.frames();
        feeder = new HandlerThread("preview frames");
        feeder.start();
        Handler h = new Handler(feeder.getLooper());
        Random rnd = new Random(7);
        long[] t = {System.nanoTime()};
        int[] n = {0};
        h.post(new Runnable() {
            @Override
            public void run() {
                int frame = ++n[0];
                boolean repeat = rnd.nextInt(45) == 0;
                t[0] += repeat ? 2 * VSYNC_NS : VSYNC_NS;
                long present = t[0];
                long completeUs = (present - 9_000_000L - rnd.nextInt(2_000_000)) / 1000;
                ft.onReceived(frame, completeUs - 1200 - rnd.nextInt(600), completeUs, 30 + rnd.nextInt(10));
                ft.onDecodeInput(frame, frame, completeUs * 1000 + 300_000);
                ft.onDecodeOutput(frame, completeUs * 1000 + 2_000_000 + rnd.nextInt(400_000));
                ft.onPresented(frame, present);
                h.postDelayed(this, repeat ? 16 : 8);
            }
        });
    }

    // The quick menu with stream.html's sample content; actions only update the menu itself
    private void showMenu() {
        QuickMenuPanel p = new QuickMenuPanel(this);
        long start = System.currentTimeMillis() - 5047_000L;
        p.setHeader(p.artGradient(ClueUi.DESKTOP, 0xFF0A7A8A), R.drawable.clue_ic_desktop, "Desktop", () -> {
            long s = (System.currentTimeMillis() - start) / 1000;
            return String.format(java.util.Locale.ROOT, "DanielsPC · 1904p · 165 FPS · AV1 · %d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
        });
        int quick = p.addTab("Quick"), input = p.addTab("Input"), keys = p.addTab("Keys"), pc = p.addTab("PC");
        String[] meter = {"Off", "Compact", "Full"};
        int[] level = {1};
        QuickMenuPanel.Tile[] overlay = new QuickMenuPanel.Tile[1];
        QuickMenuPanel.Row[] meterRow = new QuickMenuPanel.Row[1];
        boolean[] kb = {false}, osc = {false};
        QuickMenuPanel.Tile[] kbTile = new QuickMenuPanel.Tile[1], oscTile = new QuickMenuPanel.Tile[1];
        kbTile[0] = p.addTile(quick, R.drawable.clue_ic_keyboard, "Keyboard", "Off", false, false, v -> {
            kb[0] = !kb[0];
            kbTile[0].set(kb[0] ? "On" : "Off", kb[0]);
        });
        p.addTile(quick, R.drawable.clue_ic_command, "Send keys", "", false, true, v -> {
            p.selectTab(keys, true);
            p.focusFirst();
        });
        overlay[0] = p.addTile(quick, R.drawable.clue_ic_speed, "Overlay", "Compact", true, false, v -> {
            level[0] = level[0] == 1 ? 2 : level[0] == 2 ? 0 : 1;
            overlay[0].set(meter[level[0]], level[0] > 0);
            meterRow[0].setValue(meter[level[0]]);
            FrameMeterView m = findViewById(R.id.frameMeter);
            if (level[0] == 0) m.hide();
            else {
                m.setStyle(level[0] == 2 ? FrameMeterView.FULL : FrameMeterView.COMPACT);
                m.show();
            }
        });
        p.addTile(quick, R.drawable.clue_ic_mouse, "Mouse mode", "Trackpad", false, true, v -> {
            p.selectTab(input, true);
            p.focusFirst();
        });
        oscTile[0] = p.addTile(quick, R.drawable.clue_ic_dpad, "On-screen controls", "Off", false, false, v -> {
            osc[0] = !osc[0];
            oscTile[0].set(osc[0] ? "On" : "Off", osc[0]);
        });
        p.addTile(quick, R.drawable.clue_ic_task, "Task Manager", "", false, false, v -> p.toast("Sent Ctrl+Shift+Esc to DanielsPC"));
        p.addTile(quick, R.drawable.clue_ic_upload, "Send clipboard", "", false, false, v -> p.toast("Clipboard sent to DanielsPC"));
        p.addTile(quick, R.drawable.clue_ic_download, "Get clipboard", "", false, false, v -> p.toast("Copied DanielsPC's clipboard"));

        p.addSection(input, "Touch and mouse");
        String[] modes = getResources().getStringArray(R.array.mouse_mode_names);
        String[] modeShort = getResources().getStringArray(R.array.clue_touch_mode_short);
        int[] mode = {2};
        QuickMenuPanel.Row[] touch = new QuickMenuPanel.Row[1];
        touch[0] = p.addValueRow(input, "Touchscreen", null, modeShort[2], v -> p.choose(touch[0].anchor(), modeShort, mode[0], i -> {
            mode[0] = i;
            touch[0].setValue(modeShort[i]);
        }));
        QuickMenuPanel.Row[] cursor = new QuickMenuPanel.Row[1];
        boolean[] cur = {false};
        cursor[0] = p.addSwitchRow(input, "Show the PC's cursor", "Needs a physical mouse", false, v -> {
            cur[0] = !cur[0];
            cursor[0].setSwitch(cur[0]);
        });
        p.addSection(input, "Controller");
        p.addChipRow(input, "Xbox Wireless Controller", null, "Connected", null);
        QuickMenuPanel.Row[] swap = new QuickMenuPanel.Row[1];
        boolean[] sw = {false};
        swap[0] = p.addSwitchRow(input, "Swap A/B and X/Y", null, false, v -> {
            sw[0] = !sw[0];
            swap[0].setSwitch(sw[0]);
        });

        List<QuickMenuPanel.Key> chips = new ArrayList<>();
        String[][] k = {{"Esc"}, {"F11"}, {"Alt", "F4"}, {"Alt", "Enter"}, {"Ctrl", "V"}, {"Win"}, {"Ctrl", "Alt", "Tab"},
                {"Win", "D"}, {"Win", "Shift", "←"}, {"Win", "G"}, {"Ctrl", "Shift", "Esc"}, {"Shift", "Tab"}};
        for (String[] parts : k) {
            chips.add(new QuickMenuPanel.Key(parts, v -> p.toast("Sent " + android.text.TextUtils.join("+", parts) + " to DanielsPC")));
        }
        p.addKeys(keys, chips);

        p.addSection(pc, "Commands on DanielsPC");
        p.addActionRow(pc, R.drawable.clue_ic_terminal, "Restart Steam Big Picture", null, v -> p.toast("Ran “Restart Steam Big Picture”"));
        p.addSection(pc, "Overlay");
        meterRow[0] = p.addValueRow(pc, "Frame meter", null, "Compact", v -> p.choose(meterRow[0].anchor(), meter, level[0], i -> {
            level[0] = i;
            meterRow[0].setValue(meter[i]);
            overlay[0].set(meter[i], i > 0);
        }));
        String[] pos = {"Top left", "Top right", "Bottom left"};
        int[] at = {0};
        QuickMenuPanel.Row[] posRow = new QuickMenuPanel.Row[1];
        posRow[0] = p.addValueRow(pc, "Position", null, pos[0], v -> p.choose(posRow[0].anchor(), pos, at[0], i -> {
            at[0] = i;
            posRow[0].setValue(pos[i]);
        }));

        p.setFooter("Return to stream", null, "Disconnect", () -> p.toast("Disconnect"), "Quit", () -> p.toast("Quit"));
        p.setOnClosed(() -> ui.postDelayed(this::showMenu, 1500));
        p.show(true);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        // The game / PCs pages, as the launcher routes keys to them
        if (pageRoot != null && (StepOut.dispatchKey(pageRoot, event) || GamePage.dispatchKey(pageRoot, event))) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onDestroy() {
        if (feeder != null) feeder.quitSafely();
        super.onDestroy();
    }
}
