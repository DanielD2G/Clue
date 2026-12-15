package com.clue.menu;

import com.clue.net.HostUpdateFollower;
import com.clue.net.LiveBitrate;

import java.io.IOException;

/**
 * The quick menu's live bitrate for one Game activity: whether the host of the current stream
 * lets the client change it ({@link LiveBitrate#supported}), the rate in force, and one change
 * at a time on a background thread of its own, never a stream thread. A new stream (a reconnect
 * included) starts again from the launch rate, as the host does.
 */
public final class StreamBitrate {
    /** What the requests need from the activity. */
    public interface Host {
        /** Blocking: the host's GET /bitrate for {@code kbps}; throws when it could not be asked. */
        HostUpdateFollower.Answer request(int kbps) throws IOException;

        void runOnUiThread(Runnable task);
    }

    /** UI thread: the outcome of {@link #set}. */
    public interface Done {
        void done(LiveBitrate.Result result);
    }

    private final Host host;
    private volatile boolean supported;
    private volatile int currentKbps;
    private boolean busy; // UI thread

    public StreamBitrate(Host host) {
        this.host = host;
    }

    /** Any thread, when a stream (re)starts: what its host advertised and the rate it launched with. */
    public void onStreamStarted(String serverInfo, int launchKbps) {
        currentKbps = launchKbps;
        supported = LiveBitrate.supported(serverInfo);
    }

    /** Any thread, when the stream stops: nothing to change until the next one starts. */
    public void onStreamStopped() {
        supported = false;
    }

    public boolean supported() {
        return supported;
    }

    /** The rate in force: the launch rate until a change is applied. */
    public int currentKbps() {
        return currentKbps;
    }

    /**
     * UI thread: asks the host for {@code kbps}. Returns false, sending nothing, while an earlier
     * change is still on its way or the host does not support it. {@code done} runs on the UI thread.
     */
    public boolean set(final int kbps, final Done done) {
        if (busy || !supported) {
            return false;
        }
        busy = true;
        Thread t = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            final LiveBitrate.Result r = LiveBitrate.set(host::request, kbps);
            host.runOnUiThread(() -> {
                busy = false;
                if (r.ok()) {
                    currentKbps = r.appliedKbps;
                }
                done.done(r);
            });
        }, "Clue bitrate");
        t.start();
        return true;
    }
}
