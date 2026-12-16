package com.clue.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.widget.Button;
import com.clue.ui.ClueToast;

import com.clue.net.HostUpdate;
import com.clue.net.HostUpdateFollower;
import com.clue.net.HostUpdateSimulation;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.utils.ServerHelper;

import java.io.IOException;

/**
 * CLUE: the launcher side of updating the PC's streaming app ({@link HostUpdate}): asking a PC off
 * the UI thread, the line the PC card and Home show, the confirm (Cancel focused, naming a running
 * game), and following the install to its outcome. A missing or failed answer shows nothing.
 */
public final class HostUpdateDialogs {
    /** Something changed for a PC (an answer arrived, an install started or ended). */
    public interface Changed {
        void changed(String uuid);
    }

    private HostUpdateDialogs() {
    }

    private static NvHTTP connect(Context a, ComputerManagerService.ComputerManagerBinder binder, ComputerDetails d) throws IOException {
        return new NvHTTP(ServerHelper.getCurrentAddressFromComputer(d), d.httpsPort, binder.getUniqueId(), d.serverCert,
                PlatformBinding.getCryptoProvider(a));
    }

    /**
     * Asks an online, paired PC on a worker thread, at most once per launch unless {@code again}
     * (the PCs page opening); {@code changed} runs on the UI thread when what it shows changed.
     */
    public static void check(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                             final ComputerDetails d, boolean again, final Changed changed) {
        if (binder == null || d == null || d.uuid == null || d.state != ComputerDetails.State.ONLINE
                || d.pairState != com.limelight.nvstream.http.PairingManager.PairState.PAIRED || d.serverCert == null) {
            return;
        }
        if (!HostUpdate.shouldCheck(d.uuid, again)) {
            return;
        }
        final Context app = a.getApplicationContext();
        final HostUpdate before = HostUpdate.known(d.uuid);
        new Thread(() -> {
            HostUpdate now;
            try {
                NvHTTP http = connect(app, binder, d);
                now = HostUpdate.check(path -> {
                    HostUpdateFollower.Answer answer = http.nativeApi(false, path);
                    LimeLog.info("Host update: GET " + path + " -> HTTP " + answer.code);
                    return answer;
                }, d.uuid);
            } catch (IOException | RuntimeException e) {
                HostUpdate.remember(d.uuid, null);
                now = null;
            }
            LimeLog.info("Host update for " + d.name + ": " + (now == null ? "nothing to show"
                    : now.offered() != null ? "offers " + now.offered() : "phase " + now.phase));
            if (!same(before, now)) {
                a.runOnUiThread(() -> {
                    if (!a.isFinishing() && !a.isDestroyed()) {
                        changed.changed(d.uuid);
                    }
                });
            }
        }, "Clue host update check").start();
    }

    private static boolean same(HostUpdate x, HostUpdate y) {
        return x == null ? y == null : y != null && x.phase.equals(y.phase)
                && java.util.Objects.equals(x.offered(), y.offered()) && java.util.Objects.equals(x.waitingFor, y.waitingFor);
    }

    /** The short line for a PC's update (the card, a Home chip), or null when there is nothing to show. */
    public static String line(Context c, HostUpdate u) {
        if (u == null) {
            return null;
        }
        String version = u.offered() != null ? u.offered() : u.latestVersion;
        String s;
        if (u.inProgress()) {
            s = version != null ? c.getString(R.string.clue_update_line_progress, version) : null;
        } else if (u.failed()) {
            s = c.getString(R.string.clue_update_line_failed);
        } else {
            s = u.offered() != null ? c.getString(R.string.clue_update_line_available, u.offered()) : null;
        }
        // The marker leads, so the card's one-line ellipsis never cuts it.
        return s != null ? title(c, s) : null;
    }

    /** The Home button's label when Install is offered, or null. */
    public static String button(Context c, HostUpdate u) {
        return u != null && u.installable() ? c.getString(R.string.clue_update_button, u.offered()) : null;
    }

    /** The PC menu entry's sub-line: the version, who the install waits for, or the host's error. */
    public static String menuSub(Context c, HostUpdate u) {
        if (u.inProgress() && u.waitingFor != null) {
            return u.waitingFor;
        }
        if (u.failed() && u.error != null) {
            return u.error;
        }
        String l = u.inProgress() ? line(c, u) : null;
        return l != null ? l : u.offered() != null ? c.getString(R.string.clue_update_menu_version, u.offered()) : null;
    }

    /**
     * The name of the game or mode running on the PC, from its last app list; null when nothing
     * runs or the name is not known.
     */
    public static String runningName(Context c, ComputerDetails d) {
        if (d == null || d.runningGameId == 0 || d.rawAppList == null) {
            return null;
        }
        try {
            for (com.limelight.nvstream.http.NvApp app
                    : NvHTTP.getAppListByReader(new java.io.StringReader(d.rawAppList))) {
                if (app.getAppId() == d.runningGameId) {
                    int mode = com.clue.net.LaunchModes.isMode(app) ? com.clue.net.LaunchModes.modeOf(app) : 0;
                    return mode == com.clue.net.LaunchModes.DESKTOP_ID ? c.getString(R.string.clue_mode_desktop)
                            : mode == com.clue.net.LaunchModes.SECOND_SCREEN_ID ? c.getString(R.string.clue_mode_second_screen)
                            : mode == com.clue.net.LaunchModes.XBOX_ID ? c.getString(R.string.clue_mode_xbox)
                            : mode == com.clue.net.LaunchModes.MIRROR_ID ? c.getString(R.string.clue_mode_mirror)
                            : mode == com.clue.net.LaunchModes.BIG_PICTURE_ID ? c.getString(R.string.clue_mode_big_picture)
                            : com.clue.ui.AppNames.display(app.getAppName());
                }
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    private static String title(Context c, String t) {
        return HostUpdateSimulation.active() ? c.getString(R.string.clue_update_simulated_title, t) : t;
    }

    /**
     * What choosing the PC's update does: the confirm when Install is offered, otherwise the
     * state in a dialog. {@code runningGame} names the game running on the PC, null when none is
     * known by name; {@code gameRunning} says whether one runs at all.
     */
    public static void open(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                            final ComputerDetails d, boolean gameRunning, String runningGame, final Changed changed) {
        HostUpdate u = d != null ? HostUpdate.known(d.uuid) : null;
        if (u == null) {
            return;
        }
        if (!u.installable()) {
            StringBuilder text = new StringBuilder();
            String l = line(a, u);
            if (l != null) {
                text.append(l);
            }
            String sub = menuSub(a, u);
            if (sub != null && !sub.equals(l)) {
                text.append(text.length() > 0 ? "\n" : "").append(sub);
            }
            PageKit.dialog(a, title(a, a.getString(R.string.clue_update_menu)), text, null, null, null);
            return;
        }
        final String version = u.offered();
        String body = a.getString(R.string.clue_update_text);
        if (gameRunning) {
            body = (runningGame != null ? a.getString(R.string.clue_update_text_game, runningGame, d.name)
                    : a.getString(R.string.clue_update_text_game_unknown, d.name)) + "\n\n" + body;
        }
        AlertDialog dialog = PageKit.dialog(a, title(a, a.getString(R.string.clue_update_title, d.name, version)), body, null,
                new CharSequence[]{a.getString(R.string.clue_gp_cancel), a.getString(R.string.clue_update_action)},
                new Runnable[]{null, () -> install(a, binder, d, version, changed)});
        // Cancel takes focus, after PageKit focused the last button
        dialog.getWindow().getDecorView().post(() -> {
            Button cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (cancel != null) {
                cancel.requestFocus();
            }
        });
    }

    private static void install(final Activity a, final ComputerManagerService.ComputerManagerBinder binder,
                                final ComputerDetails d, final String version, final Changed changed) {
        if (HostUpdateSimulation.active()) {
            // Never a request to the host
            PageKit.dialog(a, title(a, a.getString(R.string.clue_update_menu)),
                    a.getString(R.string.clue_update_simulated_done), null, null, null);
            return;
        }
        if (binder == null) {
            return;
        }
        final String name = d.name;
        final Context app = a.getApplicationContext();
        final AlertDialog[] progress = {PageKit.dialog(a, a.getString(R.string.clue_update_started_title, name),
                a.getString(R.string.clue_update_asking), null,
                new CharSequence[]{a.getString(R.string.clue_update_hide)}, new Runnable[]{null})};
        final HostUpdateFollower.Ui ui = new HostUpdateFollower.Ui() {
            @Override
            public void started(String v) {
                HostUpdate known = HostUpdate.known(d.uuid);
                HostUpdate.remember(d.uuid, HostUpdate.installing(known, v));
                say(null, app.getString(R.string.clue_update_started, v), false);
            }

            @Override
            public void waiting(String reason) {
                say(null, app.getString(R.string.clue_update_waiting, reason), false);
            }

            @Override
            public void back(String v) {
                end(app.getString(R.string.clue_update_back_title, name), app.getString(R.string.clue_update_back, v));
            }

            @Override
            public void timedOut(String v) {
                end(app.getString(R.string.clue_update_failed_title, name), app.getString(R.string.clue_update_timeout, v));
            }

            @Override
            public void nothingToInstall() {
                end(app.getString(R.string.clue_update_failed_title, name), app.getString(R.string.clue_update_nothing));
            }

            @Override
            public void updateFailed(String error) {
                end(app.getString(R.string.clue_update_failed_title, name),
                        error != null ? error : app.getString(R.string.clue_update_failed));
            }

            @Override
            public void cameBackOn(String v, String error) {
                String t = app.getString(R.string.clue_update_old, v);
                end(app.getString(R.string.clue_update_failed_title, name), error != null ? t + "\n" + error : t);
            }

            @Override
            public void refused(String message, String code) {
                end(app.getString(R.string.clue_update_failed_title, name),
                        message != null ? message : app.getString(R.string.clue_update_refused));
            }

            @Override
            public void failed() {
                end(app.getString(R.string.clue_update_failed_title, name), app.getString(R.string.clue_update_unreachable));
            }

            private void end(String t, String text) {
                HostUpdate.remember(d.uuid, null);
                HostUpdate.shouldCheck(d.uuid, true); // the next look asks again
                say(t, text, true);
            }

            // On the UI thread: into the progress dialog while it shows, else a toast
            private void say(String t, String text, boolean last) {
                a.runOnUiThread(() -> {
                    if (a.isFinishing() || a.isDestroyed()) {
                        return;
                    }
                    AlertDialog p = progress[0];
                    if (p != null && p.isShowing()) {
                        if (t != null) {
                            p.setTitle(t);
                        }
                        p.setMessage(text);
                    } else if (last) {
                        ClueToast.note(a, t != null ? t + ": " + text : text);
                    }
                    changed.changed(d.uuid);
                });
            }
        };
        new Thread(() -> {
            NvHTTP http;
            try {
                http = connect(app, binder, d);
            } catch (IOException | RuntimeException e) {
                ui.failed();
                return;
            }
            new HostUpdateFollower(new HostUpdateFollower.Host() {
                @Override
                public HostUpdateFollower.Answer install() throws IOException {
                    return http.nativeApi(true, "update/install");
                }

                @Override
                public String update() {
                    try {
                        HostUpdateFollower.Answer answer = http.nativeApi(false, "update");
                        return answer.code >= 200 && answer.code < 300 ? answer.body : null;
                    } catch (IOException | RuntimeException e) {
                        return null;
                    }
                }
            }, ui, ms -> {
                try {
                    Thread.sleep(ms);
                    return true;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }).run();
        }, "Clue host update").start();
    }
}
