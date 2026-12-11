package com.limelight.ui;

import android.app.Activity;
import android.widget.Toast;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.utils.ServerHelper;

import java.io.IOException;

/**
 * CLUE: "Put PC to sleep" for any known PC (the PCs page), with the host's paired-client sleep
 * protocol (power-actions v1). Network work runs on its own thread; results come back on the UI
 * thread. The Library's own sleep button keeps its code in AppView.
 */
public final class PcPower {
    public interface Result {
        void done(boolean value);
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
                NvHTTP.PowerActions actions = connect(a, binder, d).getPowerActions();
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
        new Thread(() -> {
            String message;
            boolean accepted = false;
            try {
                NvHTTP http = connect(a, binder, d);
                NvHTTP.PowerActions actions = http.getPowerActions();
                if (actions == null || !actions.permitted()) {
                    message = a.getString(R.string.sleep_pc_not_allowed);
                } else if (!actions.available || actions.sleepToken == null) {
                    message = a.getString(R.string.sleep_pc_busy);
                } else if (http.requestSleep(actions.sleepToken)) {
                    accepted = true;
                    message = a.getString(R.string.sleep_pc_accepted, d.name);
                } else {
                    message = a.getString(R.string.sleep_pc_failed, "not accepted");
                }
            } catch (HostHttpResponseException e) {
                switch (e.getErrorCode()) {
                    case 409:
                    case 503:
                        message = a.getString(R.string.sleep_pc_busy);
                        break;
                    case 401:
                    case 403:
                        message = a.getString(R.string.sleep_pc_not_allowed);
                        break;
                    case 501:
                        message = a.getString(R.string.sleep_pc_unsupported);
                        break;
                    default:
                        message = a.getString(R.string.sleep_pc_failed, e.getMessage());
                        break;
                }
            } catch (Exception e) {
                message = a.getString(R.string.sleep_pc_failed, e.getMessage());
            }
            final String toast = message;
            final boolean ok = accepted;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) {
                    return;
                }
                Toast.makeText(a, toast, Toast.LENGTH_LONG).show();
                if (result != null) {
                    result.done(ok);
                }
            });
        }, "Clue sleep").start();
    }
}
