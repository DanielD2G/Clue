package com.clue.video;

import android.annotation.TargetApi;
import android.app.Activity;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowInsets;
import android.view.WindowManager;
import com.clue.trace.FrontBufferTrace;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Shell-only, single-session debug receiver. Does not touch paired hosts or settings. */
@TargetApi(33)
public final class Vbc2Activity extends Activity implements SurfaceHolder.Callback {
    private static final String TAG = "ClueVBC2";
    private static native void play(String shaders, String host, String ticket, int port,
                                    FrontBufferTrace trace, String vertex);
    private static native void stopNative();
    private volatile boolean stopping;
    private SurfaceView view;
    private Thread owner;
    private WifiManager.WifiLock wifi;

    private void holdLowLatencyWifi() {
        WifiManager manager = getApplicationContext().getSystemService(WifiManager.class);
        if (manager == null) return;
        try {
            wifi = manager.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "Clue VBC2");
            wifi.setReferenceCounted(false);
            wifi.acquire();
            Log.i(TAG, "lowLatencyWifi=" + wifi.isHeld());
        } catch (SecurityException e) {
            Log.w(TAG, "Wi-Fi lock unavailable", e);
        }
    }

    private final Runnable reportHz = new Runnable() {
        @Override public void run() {
            if (stopping || isFinishing()) return;
            Log.i(TAG, "activeHz=" + getDisplay().getRefreshRate());
            getWindow().getDecorView().postDelayed(this, 10000);
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (android.os.Build.VERSION.SDK_INT < 33) {
            finish();
            return;
        }
        System.loadLibrary("moonlight-core");
        System.loadLibrary("clue_vbc2");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams attrs = getWindow().getAttributes();
        attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        for (Display.Mode m : getDisplay().getSupportedModes()) {
            if (Math.abs(m.getRefreshRate() - 165f) < 1f) attrs.preferredDisplayModeId = m.getModeId();
        }
        attrs.preferredRefreshRate = 165;
        getWindow().setAttributes(attrs);
        view = new SurfaceView(this);
        view.getHolder().addCallback(this);
        setContentView(view);
        getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (stopping || owner != null) return;
        Surface output = holder.getSurface();
        output.setFrameRate(165, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS);
        String ip = getIntent().getStringExtra("peer");
        String ticket = getIntent().getStringExtra("ticket");
        int port = getIntent().getIntExtra("port", 0);
        if (ip == null || ticket == null || ticket.length() != 32 || port < 1024 || port > 65535) {
            finish();
            return;
        }
        if (!"127.0.0.1".equals(ip)) holdLowLatencyWifi();
        LinearFrontBuffer target = LinearFrontBuffer.snapshot(view, 165);
        owner = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
            FrontBufferTrace trace = new FrontBufferTrace(165 * 300);
            try {
                File dir = new File(getFilesDir(), "shaders");
                if (!dir.isDirectory() && !dir.mkdir()) throw new IllegalStateException("No shader directory");
                for (String name : new String[]{"restore", "restore16", "unpalette", "refresh", "nv12out"}) {
                    try (InputStream in = getAssets().open("shaders/" + name + ".spv");
                         FileOutputStream out = new FileOutputStream(new File(dir, name + ".spv"))) {
                        in.transferTo(out);
                    }
                }
                if (stopping) return;
                FrontBufferSink.runDirect(output, trace, target, () -> {
                    Log.i(TAG, "frontBufferState=" + trace.state + " layers=" + trace.layerSubmissions);
                    if (!stopping) play(dir.getAbsolutePath(), ip, ticket, port, trace, VibeRenderer.vertexShader(target));
                });
                Log.i(TAG, "complete layers=" + trace.layerSubmissions);
            } catch (Exception | LinkageError e) {
                Log.e(TAG, "Receiver stopped", e);
            } finally {
                runOnUiThread(this::finish);
            }
        }, "Clue VBC2 front");
        owner.start();
        getWindow().getDecorView().postDelayed(reportHz, 2000);
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        Log.i(TAG, "surface=" + width + "x" + height + " hz=" + getDisplay().getRefreshRate());
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        stopping = true;
        stopNative();
        if (owner != null) {
            try { owner.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    @Override protected void onStop() {
        stopping = true;
        getWindow().getDecorView().removeCallbacks(reportHz);
        stopNative();
        if (wifi != null && wifi.isHeld()) wifi.release();
        super.onStop();
        finish();
    }
}
