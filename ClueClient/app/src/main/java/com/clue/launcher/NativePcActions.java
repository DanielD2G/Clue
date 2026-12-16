package com.clue.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import com.clue.ui.ClueToast;

import com.clue.net.HostUpdateFollower;
import com.clue.net.NativePower;
import com.clue.net.WakeTargets;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.utils.ServerHelper;

import java.io.IOException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * CLUE: what Rubylight's native API adds to a PC's menu on the PCs page and the Library: Restart,
 * Shut down and Hibernate PC ({@link NativePower}), and the PC's other wake targets
 * ({@link WakeTargets}), kept per PC for {@link HostPicker#wake}. Both come from one
 * {@code /capabilities} answer, asked off the UI thread while the PC is online. Hosts without the
 * native API (ClueHost, Sunshine) answer 404: no actions, and no extra wake targets.
 */
public final class NativePcActions {
    /** UI thread: the actions the PC offers this device now. */
    public interface Offered {
        void offered(EnumSet<NativePower.Action> actions);
    }

    /** UI thread: the host accepted the action (it may still not happen). */
    public interface Accepted {
        void accepted(NativePower.Action action);
    }

    private static final String WAKE_PREFS = "ClueWakeTargets";
    private static final Map<String, EnumSet<NativePower.Action>> OFFERED = new HashMap<>();

    private NativePcActions() {
    }

    private static NvHTTP connect(Context a, ComputerManagerService.ComputerManagerBinder binder, ComputerDetails d) throws IOException {
        return new NvHTTP(ServerHelper.getCurrentAddressFromComputer(d), d.httpsPort, binder.getUniqueId(), d.serverCert,
                PlatformBinding.getCryptoProvider(a));
    }

    private static String key(String uuid) {
        return uuid.toLowerCase(Locale.ROOT);
    }

    /** The actions the PC offered at its last answer in this process; empty when none or never asked. */
    public static synchronized EnumSet<NativePower.Action> offered(String uuid) {
        EnumSet<NativePower.Action> a = uuid != null ? OFFERED.get(key(uuid)) : null;
        return a != null ? EnumSet.copyOf(a) : EnumSet.noneOf(NativePower.Action.class);
    }

    private static synchronized void rememberOffered(String uuid, EnumSet<NativePower.Action> actions) {
        OFFERED.put(key(uuid), EnumSet.copyOf(actions));
    }

    /** The PC's other wake targets as last stored; {@link WakeTargets#NONE} when none. */
    public static WakeTargets wakeTargets(Context c, String uuid) {
        if (uuid == null) {
            return WakeTargets.NONE;
        }
        return WakeTargets.decode(c.getSharedPreferences(WAKE_PREFS, Context.MODE_PRIVATE).getString(key(uuid), null));
    }

    private static void storeWakeTargets(Context c, String uuid, WakeTargets targets) {
        SharedPreferences.Editor e = c.getSharedPreferences(WAKE_PREFS, Context.MODE_PRIVATE).edit();
        if (targets == null || targets.isEmpty()) {
            e.remove(key(uuid));
        } else {
            e.putString(key(uuid), targets.encode());
        }
        e.apply();
    }

    /**
     * Asks an online, paired PC on a worker thread: its native capabilities, then, where it lists
     * {@code wake}, its wake targets, which are stored. {@code done} gets the power actions it
     * offers. A host that answers without the native API, or without {@code wake}, forgets the
     * stored targets; a host that could not be asked keeps them.
     */
    public static void refresh(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                               final ComputerDetails d, final Offered done) {
        if (binder == null || d == null || d.uuid == null || d.state != ComputerDetails.State.ONLINE
                || d.pairState != com.limelight.nvstream.http.PairingManager.PairState.PAIRED || d.serverCert == null) {
            return;
        }
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            EnumSet<NativePower.Action> actions = EnumSet.noneOf(NativePower.Action.class);
            try {
                NvHTTP http = connect(app, binder, d);
                HostUpdateFollower.Answer caps = http.nativeApi(false, "capabilities");
                String body = caps.code == 200 ? caps.body : null;
                actions = NativePower.offered(body);
                if (WakeTargets.offered(body)) {
                    HostUpdateFollower.Answer wake = http.nativeApi(false, "wake");
                    WakeTargets targets = wake.code == 200 ? WakeTargets.parse(wake.body) : null;
                    if (targets != null) {
                        storeWakeTargets(app, d.uuid, targets);
                        LimeLog.info("Wake targets of " + d.name + ": " + targets.macs.size() + " MACs, "
                                + targets.broadcasts.size() + " broadcasts");
                    }
                } else if (caps.code == 200 || caps.code == 404) {
                    storeWakeTargets(app, d.uuid, null);
                }
            } catch (IOException | RuntimeException e) {
                LimeLog.info("Native capabilities of " + d.name + " unavailable: " + e.getMessage());
            }
            rememberOffered(d.uuid, actions);
            final EnumSet<NativePower.Action> result = actions;
            a.runOnUiThread(() -> {
                if (!a.isFinishing() && !a.isDestroyed() && done != null) {
                    done.offered(result);
                }
            });
        }, "Clue native capabilities").start();
    }

    /** The menu label of an action. */
    public static String label(Context c, NativePower.Action action) {
        switch (action) {
            case RESTART:
                return c.getString(R.string.clue_power_restart);
            case SHUTDOWN:
                return c.getString(R.string.clue_power_shutdown);
            default:
                return c.getString(R.string.clue_power_hibernate);
        }
    }

    /** The menu icon of an action. */
    public static int icon(NativePower.Action action) {
        return action == NativePower.Action.HIBERNATE ? R.drawable.clue_ic_sleep : R.drawable.clue_ic_power;
    }

    // Whether a power action is being asked about (its status round trip); UI thread only
    private static boolean asking;

    /**
     * Runs one action: reads {@code GET /power} off the UI thread, says why when the action can't
     * run now, else asks the user to confirm (warning before Shut down and Hibernate when no wired
     * adapter is set up to wake the PC), and then sends one POST with the token. Never retried:
     * an expired token asks the user to try again. The outcome is a toast.
     */
    public static void run(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                           final ComputerDetails d, final NativePower.Action action, final Accepted accepted) {
        if (binder == null || d == null || asking) {
            return; // asking: picked again during the round trip below, which stacked two confirms
        }
        asking = true;
        final String pc = d.name;
        new Thread(() -> {
            NativePower.Status status = null;
            String error = null;
            try {
                HostUpdateFollower.Answer answer = connect(a, binder, d).nativeApi(false, "power");
                status = answer.code == 200 ? NativePower.parseStatus(answer.body) : null;
                if (status == null) {
                    error = "HTTP " + answer.code;
                }
            } catch (IOException | RuntimeException e) {
                error = e.getMessage();
            }
            final NativePower.Status s = status;
            final String failure = error;
            a.runOnUiThread(() -> {
                asking = false;
                if (a.isFinishing() || a.isDestroyed()) {
                    return;
                }
                if (s == null) {
                    toast(a, a.getString(R.string.clue_power_failed, String.valueOf(failure)));
                } else if (!s.available(action)) {
                    String reason = s.reason(action);
                    toast(a, reason != null ? reason : a.getString(R.string.clue_power_unavailable));
                } else {
                    confirm(a, binder, d, action, s, pc, accepted);
                }
            });
        }, "Clue power read").start();
    }

    private static void confirm(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                                final ComputerDetails d, final NativePower.Action action,
                                final NativePower.Status status, final String pc, final Accepted accepted) {
        int title, text, button;
        switch (action) {
            case RESTART:
                title = R.string.clue_power_restart_title;
                text = R.string.clue_power_restart_text;
                button = R.string.clue_power_restart_confirm;
                break;
            case SHUTDOWN:
                title = R.string.clue_power_shutdown_title;
                text = R.string.clue_power_shutdown_text;
                button = R.string.clue_power_shutdown_confirm;
                break;
            default:
                title = R.string.clue_power_hibernate_title;
                text = R.string.clue_power_hibernate_text;
                button = R.string.clue_power_hibernate_confirm;
                break;
        }
        String message = a.getString(text);
        if (action != NativePower.Action.RESTART && !status.wakeFromOff) {
            message += "\n\n" + a.getString(R.string.clue_power_no_wake_warning);
        }
        PageKit.dialog(a, a.getString(title, pc), message, null,
                new CharSequence[]{a.getString(R.string.clue_gp_cancel), a.getString(button)},
                new Runnable[]{null, () -> send(a, binder, d, action, status.token, pc, accepted)});
    }

    private static void send(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                             final ComputerDetails d, final NativePower.Action action, final String token,
                             final String pc, final Accepted accepted) {
        new Thread(() -> {
            NativePower.Result r;
            try {
                r = NativePower.result(connect(a, binder, d).hostRequest("api/native/v1/" + action.path(),
                        NativePower.requestBody(token)));
            } catch (IOException | RuntimeException e) {
                r = null;
                LimeLog.info("Power " + action.key + " failed: " + e.getMessage());
            }
            final NativePower.Result result = r;
            LimeLog.info("Power " + action.key + " for " + pc + ": " + (r != null ? r.outcome : "no answer"));
            a.runOnUiThread(() -> {
                String m;
                if (result == null) {
                    m = a.getString(R.string.clue_power_failed, a.getString(R.string.clue_power_no_answer));
                } else {
                    switch (result.outcome) {
                        case ACCEPTED:
                            m = a.getString(action == NativePower.Action.RESTART ? R.string.clue_power_restart_accepted
                                    : action == NativePower.Action.SHUTDOWN ? R.string.clue_power_shutdown_accepted
                                    : R.string.clue_power_hibernate_accepted, pc);
                            break;
                        case TOKEN_EXPIRED:
                            m = a.getString(R.string.clue_power_token_expired);
                            break;
                        case NOT_ALLOWED:
                        case BUSY:
                            m = result.message != null ? result.message : a.getString(result.outcome == NativePower.Outcome.BUSY
                                    ? R.string.clue_power_unavailable : R.string.clue_power_not_allowed);
                            break;
                        default:
                            m = a.getString(R.string.clue_power_failed, result.message != null ? result.message
                                    : a.getString(R.string.clue_power_no_answer));
                            break;
                    }
                }
                if (result != null && result.outcome == NativePower.Outcome.ACCEPTED) {
                    ClueToast.done(a, m);
                } else {
                    toast(a, m);
                }
                if (result != null && result.outcome == NativePower.Outcome.ACCEPTED && accepted != null
                        && !a.isFinishing() && !a.isDestroyed()) {
                    accepted.accepted(action);
                }
            });
        }, "Clue power").start();
    }

    private static void toast(Activity a, String message) {
        ClueToast.note(a, message); // something that did not happen
    }
}
