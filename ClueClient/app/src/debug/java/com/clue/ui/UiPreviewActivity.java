package com.clue.ui;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import com.clue.trace.FrameTrace;
import com.clue.trace.TraceSession;
import com.limelight.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Debug builds only: shows the in-stream screens without a host, for screenshots and design
 * review (DroidDeck calls this its "UI zoo"). The frame meter is fed a synthetic 120 fps trace
 * with jitter and an occasional repeated frame, through the real TraceSession/FrameMeterStats path.
 *
 * adb shell am start -n com.clue.client.debug/com.clue.ui.UiPreviewActivity --es screen meter
 * screens: meter (default), detail, menu, connecting
 */
public class UiPreviewActivity extends Activity {
    private static final long VSYNC_NS = 8_333_333L;

    private HandlerThread feeder;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN);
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
        meter.setDecoderNumbers(0.1f, 119.8f, 2.1f, 3.4f);
        meter.setHdr(false);
        meter.show();
        if (detail) {
            TextView t = findViewById(R.id.performanceOverlay);
            t.setText("Video stream: 2560x1600 119.80 FPS\nDecoder: c2.qti.hevc.decoder.low_latency\n"
                    + "Incoming frame rate from network: 119.90 FPS\nRendering frame rate: 119.80 FPS\n"
                    + "Frames dropped by your network connection: 0.10%\nAverage network latency: 3 ms (variance: 1 ms)\n"
                    + "Host processing latency min/max/average: 2.9/4.1/3.4 ms\nAverage decoding time: 2.10 ms");
            t.setVisibility(View.VISIBLE);
        }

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

    private void showMenu() {
        QuickMenuPanel p = new QuickMenuPanel(this, getString(R.string.quick_menu_title));
        p.addHeaderButton(R.drawable.ic_clue_meter, getString(R.string.game_menu_toggle_hud), () -> { });
        p.addHeaderButton(R.drawable.ic_clue_keyboard, getString(R.string.game_menu_toggle_keyboard), () -> { });
        int[] more = {-1};
        p.addHeaderButton(R.drawable.ic_clue_qm_more, getString(R.string.clue_qm_more), () -> p.selectTab(more[0]));
        p.setPower(getString(R.string.clue_qm_end_session), getString(R.string.clue_qm_stop_title),
                getString(R.string.game_menu_cancel),
                new QuickMenuPanel.Item(getString(R.string.game_menu_disconnect), this::finish),
                new QuickMenuPanel.Item(getString(R.string.game_menu_quit_session), this::finish));

        int input = p.addTab(R.drawable.ic_clue_qm_gamepad, getString(R.string.clue_qm_tab_input));
        p.addCard(input, getString(R.string.clue_qm_card_touch),
                getString(R.string.clue_qm_state, getString(R.string.clue_qm_mouse_mode), getString(R.string.mouse_mode_multi_touch)),
                null, () -> list(getString(R.string.game_menu_select_mouse_mode),
                        getString(R.string.game_menu_switch_touch_sensitivity_model)));
        p.addCard(input, getString(R.string.clue_qm_card_controller), getString(R.string.clue_qm_controller_none),
                getString(R.string.clue_qm_chip_no_controller), null);
        p.addCard(input, getString(R.string.clue_qm_card_onscreen),
                getString(R.string.clue_qm_state, getString(R.string.clue_qm_onscreen_controller), getString(R.string.clue_qm_off)),
                null, () -> list(getString(R.string.game_menu_toggle_virtual_model),
                        getString(R.string.game_menu_toggle_keyboard_model), getString(R.string.game_menu_toggle_floating_button)));
        int perf = p.addTab(R.drawable.ic_clue_meter, getString(R.string.clue_qm_tab_performance));
        p.addCard(perf, getString(R.string.clue_qm_card_overlay), getString(R.string.clue_qm_overlay_meter), null,
                () -> list(getString(R.string.game_menu_toggle_hud)), true);
        int display = p.addTab(R.drawable.ic_clue_qm_display, getString(R.string.clue_qm_tab_display));
        p.addCard(display, getString(R.string.clue_qm_card_view),
                getString(R.string.clue_qm_state, getString(R.string.clue_qm_pan_zoom), getString(R.string.clue_qm_off)),
                null, () -> list(getString(R.string.game_menu_enable_zoom_mode), getString(R.string.game_menu_rotate_screen)), true);
        int keys = p.addTab(R.drawable.ic_clue_keyboard, getString(R.string.clue_qm_tab_keys));
        p.addCard(keys, getString(R.string.clue_qm_card_keyboard), getString(R.string.clue_qm_keyboard_summary), null,
                () -> list(getString(R.string.game_menu_toggle_keyboard),
                        getString(R.string.game_menu_toggle_virtual_keyboard_model), getString(R.string.game_menu_task_manager)));
        p.addCard(keys, getString(R.string.game_menu_send_keys), getString(R.string.clue_qm_keys_summary),
                getResources().getQuantityString(R.plurals.clue_qm_keys_count, 14, 14),
                () -> list("ESC", "F11", "ALT + F4", "WIN + D"));
        int clip = p.addTab(R.drawable.ic_clue_qm_clipboard, getString(R.string.clue_qm_tab_clipboard));
        p.addCard(clip, getString(R.string.clue_qm_card_clipboard), getString(R.string.clue_qm_clipboard_summary), null,
                () -> list(getString(R.string.game_menu_upload_clipboard), getString(R.string.game_menu_fetch_clipboard)), true);
        more[0] = p.addTab(R.drawable.ic_clue_qm_more, getString(R.string.clue_qm_more));
        p.addCard(more[0], getString(R.string.game_menu_server_cmd), getString(R.string.clue_qm_server_summary), null,
                () -> list("Restart Steam Big Picture"), true);
        p.addBottomButton(getString(R.string.clue_qm_pc_keyboard), () -> { });
        p.addBottomButton(getString(R.string.clue_qm_mouse_mode), () -> { });
        p.setOnCancel(this::finish);
        p.show();
    }

    private List<QuickMenuPanel.Item> list(String... labels) {
        List<QuickMenuPanel.Item> items = new ArrayList<>();
        for (String l : labels) items.add(new QuickMenuPanel.Item(l, () -> { }));
        return items;
    }

    @Override
    protected void onDestroy() {
        if (feeder != null) feeder.quitSafely();
        super.onDestroy();
    }
}
