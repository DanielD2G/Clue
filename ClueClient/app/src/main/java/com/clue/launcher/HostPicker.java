package com.clue.launcher;

import android.app.Activity;
import android.content.Context;
import android.preference.PreferenceManager;

import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.PairingManager;

// CLUE: the current host (the last one whose library was opened), remembered so the app's start goes
// straight to it, and the Wake-on-LAN that the Library and the PCs page share.
public final class HostPicker {
    private static final String PREF_LAST_HOST = "clue_last_host_uuid";

    private HostPicker() {
    }

    public static String getLastHost(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_LAST_HOST, null);
    }

    public static void setLastHost(Context context, String uuid) {
        if (uuid != null && !uuid.equals(getLastHost(context))) {
            PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_LAST_HOST, uuid).apply();
        }
    }

    // PCs this device sent a Wake-on-LAN packet to, and when. Shown as "Waking…" until they answer,
    // so one tap is enough and nothing wakes a PC without the user asking. Shared by the home and
    // the Library, UI thread only.
    private static final long WAKE_TIMEOUT_MS = 90_000;
    private static final java.util.HashMap<String, Long> wakingSince = new java.util.HashMap<>();

    public static void markWaking(String uuid) {
        wakingSince.put(uuid, android.os.SystemClock.elapsedRealtime());
    }

    /** The wake failed, or the PC was just put to sleep or off: it is not waking. */
    public static void clearWaking(String uuid) {
        if (uuid != null) {
            wakingSince.remove(uuid);
        }
    }

    // True while a Wake-on-LAN sent from here is still waiting for the PC to answer
    public static boolean isWaking(ComputerDetails details) {
        Long since = wakingSince.get(details.uuid);
        if (since == null) {
            return false;
        }
        if (details.state == ComputerDetails.State.ONLINE
                || android.os.SystemClock.elapsedRealtime() - since > WAKE_TIMEOUT_MS) {
            wakingSince.remove(details.uuid);
            return false;
        }
        return true;
    }

    // Sends one Wake-on-LAN packet off the UI thread and toasts the result. The PC shows "Waking…" from
    // the tap, so a poll that lands before the packet is out doesn't show it asleep again; a failed
    // send clears it. Once sent, runs {@code onSent} on the UI thread (to poll it again right away).
    public static void wake(final Activity activity, final ComputerDetails details, final Runnable onSent) {
        if (details.macAddress == null) {
            com.clue.ui.ClueToast.note(activity, R.string.wol_no_mac);
            return;
        }
        markWaking(details.uuid);
        new Thread(() -> {
            boolean sent;
            try {
                // CLUE: also to the PC's other adapters, when its host listed them (NativePcActions)
                com.limelight.nvstream.wol.WakeOnLanSender.sendWolPacket(details,
                        NativePcActions.wakeTargets(activity, details.uuid));
                sent = true;
            } catch (java.io.IOException e) {
                sent = false;
            }
            final boolean wakeSent = sent;
            activity.runOnUiThread(() -> {
                if (wakeSent) {
                    com.clue.ui.ClueToast.done(activity, activity.getText(R.string.wol_waking_msg));
                    if (onSent != null) {
                        onSent.run();
                    }
                } else {
                    com.clue.ui.ClueToast.note(activity, R.string.wol_fail);
                    clearWaking(details.uuid);
                }
            });
        }).start();
    }

    // A sleeping PC: offline, with a MAC to wake it, and not already waking
    public static boolean canWake(ComputerDetails details) {
        return details.state == ComputerDetails.State.OFFLINE && details.macAddress != null && !isWaking(details);
    }

    public static int stateText(ComputerDetails details) {
        if (details.state == ComputerDetails.State.OFFLINE) {
            if (isWaking(details)) {
                return R.string.launcher_chip_waking;
            }
            return details.macAddress != null ? R.string.launcher_chip_asleep : R.string.launcher_chip_offline;
        }
        if (details.state != ComputerDetails.State.ONLINE) {
            return R.string.launcher_chip_checking;
        }
        if (details.pairState != PairingManager.PairState.PAIRED) {
            return R.string.launcher_chip_unpaired;
        }
        return details.runningGameId != 0 ? R.string.launcher_chip_in_game : R.string.launcher_chip_online;
    }
}
