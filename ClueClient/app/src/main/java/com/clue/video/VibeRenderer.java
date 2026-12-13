package com.clue.video;

import android.content.Context;
import android.os.Process;
import android.util.Log;
import android.view.Surface;

import com.clue.trace.FrontBufferTrace;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;
import com.limelight.nvstream.jni.MoonBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Paired GameStream receiver. One picture can wait behind the one on the GPU. */
public final class VibeRenderer extends VideoDecoderRenderer {
    private static final String TAG = "ClueVBC2";
    private static final int MAX_RECORD = 360016;

    // Serialized by NvConnection's MoonBridge lock. Lives in moonlight-core.
    public static native void request(boolean enabled);
    private static native long open(String shaders);
    private static native boolean decode(long state, byte[] record, int length);
    private static native void close(long state);

    private final Context context;
    private final Surface surface;
    private final Runnable received;
    private final CountDownLatch ready = new CountDownLatch(1);
    private final Object lock = new Object();
    private byte[] pending = new byte[MAX_RECORD];
    private int length;
    private volatile boolean running;
    private volatile boolean stopped;
    private volatile boolean needRefresh;
    private Thread thread;

    public VibeRenderer(Context context, Surface surface, Runnable received) {
        this.context = context;
        this.surface = surface;
        this.received = received;
    }

    @Override public int setup(int format, int width, int height, int fps) {
        if (format != MoonBridge.VIDEO_FORMAT_AV1_MAIN8 || width != 3040 ||
                height != 1904 || fps != 165 || !surface.isValid()) return -1;
        thread = new Thread(this::render, "Clue VBC2");
        thread.start();
        try {
            if (ready.await(5, TimeUnit.SECONDS) && running) return 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        stop();
        return -1;
    }

    private void render() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
            System.loadLibrary("clue_vbc2");
            File dir = new File(context.getFilesDir(), "vbc2-game");
            if (!dir.isDirectory() && !dir.mkdir()) throw new IllegalStateException("Shader directory");
            for (String name : new String[]{"restore", "restore16", "unpalette", "refresh", "nv12out"}) {
                try (InputStream in = context.getAssets().open("shaders/" + name + ".spv");
                     FileOutputStream out = new FileOutputStream(new File(dir, name + ".spv"))) {
                    byte[] buffer = new byte[16384];
                    for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
                }
            }
            if (!stopped) FrontBufferSink.runDirect(surface,
                    new FrontBufferTrace(FrontBufferFrames.PROBE, 1), () -> draw(dir));
        } catch (Exception | LinkageError e) {
            Log.e(TAG, "VBC2 receiver stopped", e);
        } finally {
            running = false;
            ready.countDown();
        }
    }

    private void draw(File dir) {
        long state = open(dir.getAbsolutePath());
        if (state == 0) throw new IllegalStateException("Vulkan initialization failed");
        try {
            byte[] active = new byte[MAX_RECORD];
            boolean first = true;
            running = true;
            ready.countDown();
            while (!stopped) {
                int bytes;
                synchronized (lock) {
                    while (!stopped && length == 0) lock.wait(100);
                    if (stopped) break;
                    byte[] temp = active;
                    active = pending;
                    pending = temp;
                    bytes = length;
                    length = 0;
                }
                if (!decode(state, active, bytes)) {
                    needRefresh = true;
                } else if (first) {
                    received.run();
                    first = false;
                    Log.i(TAG, "First paired VBC2 frame presented");
                    // One confirmation per stream, only after a real VBC2 record reaches the display.
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                        if (!stopped) android.widget.Toast.makeText(context, com.limelight.R.string.clue_vbc2_active,
                                android.widget.Toast.LENGTH_SHORT).show();
                    });
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            close(state);
        }
    }

    @Override public int submitDecodeUnit(byte[] data, int bytes, int type, int frame, int frameType,
            char latency, long receive, long enqueue, long presentation, long capture) {
        if (!running || stopped || bytes < 16 || bytes > MAX_RECORD || bytes > data.length) {
            return MoonBridge.DR_NEED_IDR;
        }
        synchronized (lock) {
            if (length != 0) return MoonBridge.DR_NEED_IDR;
            if (needRefresh) {
                needRefresh = false;
                if (data[8] != 4 && data[8] != 5) return MoonBridge.DR_NEED_IDR;
            }
            System.arraycopy(data, 0, pending, 0, bytes);
            length = bytes;
            lock.notifyAll();
        }
        return MoonBridge.DR_OK;
    }

    @Override public void start() {}
    @Override public void stop() {
        stopped = true;
        synchronized (lock) { lock.notifyAll(); }
    }
    @Override public void cleanup() {
        stop();
        if (thread != null) {
            try { thread.join(1000); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }
    @Override public int getCapabilities() { return MoonBridge.CAPABILITY_DIRECT_SUBMIT; }
    @Override public void setHdrMode(boolean enabled, byte[] metadata) {}
}
