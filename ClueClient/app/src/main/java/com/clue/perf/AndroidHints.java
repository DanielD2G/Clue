package com.clue.perf;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build;
import android.os.PerformanceHintManager;
import android.os.Process;

import com.limelight.LimeLog;

/**
 * CLUE: opens {@link DecoderHints} on Android's PerformanceHintManager. Kept apart from
 * DecoderHints so the owner thread and the rules run in JVM tests.
 */
public final class AndroidHints {
    private AndroidHints() {
    }

    /**
     * Hints for the calling thread (the one that releases decoded frames), or null when the setting
     * is off, the device is below Android 12, there is no hint service or anything fails. Never
     * throws. Call it on the thread the session is for.
     */
    public static DecoderHints start(Context context, boolean enabled, int frameRate) {
        if (!DecoderHints.shouldStart(enabled, Build.VERSION.SDK_INT, frameRate)) {
            if (enabled) {
                LimeLog.info("ADPF hints: unsupported (API " + Build.VERSION.SDK_INT + ", " + frameRate + " fps)");
            }
            return null;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return null; // shouldStart() already said no; this guard is for lint
        }
        try {
            return open(context, frameRate);
        } catch (RuntimeException | LinkageError e) {
            LimeLog.warning("ADPF hints: not started: " + e);
            return null;
        }
    }

    @SuppressLint("NewApi") // only called on API 31+, see start()
    private static DecoderHints open(Context context, int frameRate) {
        final PerformanceHintManager manager = context != null
                ? context.getSystemService(PerformanceHintManager.class) : null;
        if (manager == null) {
            LimeLog.info("ADPF hints: no PerformanceHintManager");
            return null;
        }
        if (manager.getPreferredUpdateRateNanos() < 0) {
            LimeLog.info("ADPF hints: not supported by this device");
            return null;
        }
        return new DecoderHints((tids, targetNs) -> wrap(manager.createHintSession(tids, targetNs)),
                Process.myTid(), frameRate, Build.VERSION.SDK_INT);
    }

    @SuppressLint("NewApi") // sessions exist only on API 31+
    private static DecoderHints.Session wrap(final PerformanceHintManager.Session s) {
        if (s == null) {
            return null;
        }
        return new DecoderHints.Session() {
            @Override
            public void reportActualWorkDuration(long ns) {
                s.reportActualWorkDuration(ns);
            }

            @Override
            public void setThreads(int[] tids) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    s.setThreads(tids);
                }
            }

            @Override
            public void close() {
                s.close();
            }
        };
    }
}
