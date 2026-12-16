package com.clue.launcher;

import android.app.Activity;
import com.clue.ui.ClueToast;

import com.clue.net.PcSleep;
import com.clue.net.PowerActions;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.utils.ServerHelper;

import java.io.IOException;

/**
 * CLUE: "Put PC to sleep" with the host's paired-client sleep protocol (power-actions v1), for the
 * PCs page and the Library's PC menu. {@link PcSleep} holds the flow; this class runs it on its own
 * thread and brings the result back on the UI thread.
 */
public final class PcPower {
    public interface Result {
        void done(boolean value);
    }

    /** The outcome as the toast text, and whether the host accepted. */
    public interface Done {
        void done(String message, boolean accepted);
    }

    private PcPower() {
    }

    private static NvHTTP connect(Activity a, ComputerManagerService.ComputerManagerBinder binder, ComputerDetails d) throws IOException {
        return new NvHTTP(ServerHelper.getCurrentAddressFromComputer(d), d.httpsPort, binder.getUniqueId(), d.serverCert,
                PlatformBinding.getCryptoProvider(a));
    }

    /** Asks whether the PC lets this device put it to sleep; {@code result} gets the answer. */
    public static void querySleep(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                                  final ComputerDetails d, final Result result) {
        if (binder == null) {
            return;
        }
        new Thread(() -> {
            boolean permitted = false;
            try {
                PowerActions actions = connect(a, binder, d).getPowerActions();
                permitted = actions != null && actions.permitted();
            } catch (Exception e) {
                LimeLog.info("Power actions unavailable: " + e.getMessage());
            }
            final boolean ok = permitted;
            a.runOnUiThread(() -> {
                if (!a.isFinishing()) {
                    result.done(ok);
                }
            });
        }, "Clue power query").start();
    }

    /** Sends the sleep request once and toasts the outcome; {@code result} gets whether it was accepted. */
    public static void sleep(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                             final ComputerDetails d, final Result result) {
        if (binder == null) {
            return;
        }
        sleep(a, binder, d, false, false, (message, accepted) -> {
            if (a.isFinishing()) {
                return;
            }
            if (accepted) {
                ClueToast.done(a, message);
            } else {
                ClueToast.note(a, message);
            }
            if (result != null) {
                result.done(accepted);
            }
        });
    }

    /**
     * Runs {@link PcSleep#run} on a worker thread and hands {@code done} the toast text on the UI
     * thread, even when the activity is finishing. A connection that fails (a null binder
     * included) comes back as a failure message.
     */
    public static void sleep(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                             final ComputerDetails d, final boolean quitRunningApp, final boolean waitWhileBusy,
                             final Done done) {
        final String pcName = d.name;
        new Thread(() -> {
            PcSleep.Result r = PcSleep.run(new PcSleep.Host() {
                private NvHTTP http;

                private NvHTTP http() throws IOException {
                    if (http == null) {
                        http = connect(a, binder, d);
                    }
                    return http;
                }

                @Override
                public void quitApp() throws Exception {
                    http().quitApp();
                }

                @Override
                public PowerActions powerActions() throws Exception {
                    return http().getPowerActions();
                }

                @Override
                public boolean requestSleep(String token) throws Exception {
                    return http().requestSleep(token);
                }

                @Override
                public void pause(long ms) throws InterruptedException {
                    Thread.sleep(ms);
                }
            }, quitRunningApp, waitWhileBusy);
            final String message = message(a, r, pcName);
            final boolean accepted = r.outcome == PcSleep.Outcome.ACCEPTED;
            a.runOnUiThread(() -> done.done(message, accepted));
        }, "Clue sleep").start();
    }

    private static String message(Activity a, PcSleep.Result r, String pcName) {
        switch (r.outcome) {
            case ACCEPTED:
                return a.getString(R.string.sleep_pc_accepted, pcName);
            case NOT_ALLOWED:
                return a.getString(R.string.sleep_pc_not_allowed);
            case BUSY:
                return a.getString(R.string.sleep_pc_busy);
            case UNSUPPORTED:
                return a.getString(R.string.sleep_pc_unsupported);
            default:
                return a.getString(R.string.sleep_pc_failed, r.error);
        }
    }
}
