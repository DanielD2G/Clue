package com.clue.launcher;

import android.app.Activity;
import android.content.Context;
import android.preference.PreferenceManager;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import com.clue.ui.StepOut;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.PairingManager;

import java.util.ArrayList;
import java.util.List;

// CLUE: the host picker in the launcher's top-right status cluster. The chip shows the current
// host (the last one whose library was opened); tapping it lists every known computer with its
// state, and picking one opens that host. The last host is remembered so the Library tab, and the
// app's start, go straight to it.
public final class HostPicker {
    public interface Listener {
        // A tap on a host
        void onHostPicked(ComputerDetails computer);
        // A long press on a host: its options (wake, pair, details, delete...)
        void onHostOptions(ComputerDetails computer);
        void onAddHost();
        // A tap on a sleeping host (offline with a known MAC): send it Wake-on-LAN. The picker stays
        // open and the row shows "Waking…".
        void onWakeHost(ComputerDetails computer);
        // "Manage PCs" (the PCs page); the row only shows when the screen can open it
        default boolean canManagePcs() {
            return false;
        }
        default void onManagePcs() {
        }
    }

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

    // Sets the chip's label; null shows "Choose host"
    public static void setLabel(Activity activity, CharSequence hostName) {
        TextView label = activity.findViewById(R.id.launcher_host_name);
        label.setText(hostName == null || hostName.length() == 0
                ? activity.getString(R.string.launcher_host_choose) : hostName);
    }

    // PCs this device sent a Wake-on-LAN packet to, and when. Shown as "Waking…" until they answer,
    // so one tap is enough and nothing wakes a PC without the user asking. Shared by the home and
    // the Library, UI thread only.
    private static final long WAKE_TIMEOUT_MS = 90_000;
    private static final java.util.HashMap<String, Long> wakingSince = new java.util.HashMap<>();

    public static void markWaking(String uuid) {
        wakingSince.put(uuid, android.os.SystemClock.elapsedRealtime());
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

    // Sends one Wake-on-LAN packet off the UI thread, toasts the result and, once sent, marks the PC
    // as waking and runs {@code onSent} on the UI thread (to poll it again right away).
    public static void wake(final Activity activity, final ComputerDetails details, final Runnable onSent) {
        if (details.macAddress == null) {
            android.widget.Toast.makeText(activity, R.string.wol_no_mac, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            boolean sent;
            try {
                com.limelight.nvstream.wol.WakeOnLanSender.sendWolPacket(details);
                sent = true;
            } catch (java.io.IOException e) {
                sent = false;
            }
            final boolean wakeSent = sent;
            activity.runOnUiThread(() -> {
                android.widget.Toast.makeText(activity, wakeSent ? R.string.wol_waking_msg : R.string.wol_fail,
                        android.widget.Toast.LENGTH_LONG).show();
                if (wakeSent) {
                    markWaking(details.uuid);
                    if (onSent != null) {
                        onSent.run();
                    }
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

    // Opens the picker as a DroidDeck step-out grown from the chip (no new page): a small "Host"
    // label, one row per computer (the current one highlighted and focused) and an "Add PC" row.
    // A tap picks the host; a long press opens its options.
    public static void show(final Activity activity, final List<ComputerDetails> computers,
                            final String currentUuid, final Listener listener) {
        FrameLayout host = activity.findViewById(R.id.launcher_root);
        View anchor = activity.findViewById(R.id.launcher_host);
        if (StepOut.isOpen(host)) {
            return;
        }
        float density = activity.getResources().getDisplayMetrics().density;
        LayoutInflater inflater = LayoutInflater.from(activity);

        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(8 * density);
        panel.setPadding(pad, Math.round(12 * density), pad, pad);

        TextView title = new TextView(activity);
        title.setText(R.string.launcher_host_picker);
        title.setAllCaps(true);
        title.setLetterSpacing(0.18f);
        title.setTextSize(12);
        title.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        title.setTextColor(activity.getColor(R.color.clue_launcher_text_dim));
        title.setPadding(Math.round(10 * density), 0, 0, Math.round(8 * density));
        panel.addView(title);

        final StepOut[] open = new StepOut[1];
        // What to do once the panel has folded back into the chip
        final Runnable[] after = new Runnable[1];
        List<View> items = new ArrayList<>();
        items.add(title);
        View focus = null;
        // The user's priority order (PCs page: Move up / Move down)
        for (final ComputerDetails details : PcPriority.sort(activity, computers)) {
            View row = inflater.inflate(R.layout.clue_host_row, panel, false);
            TextView name = row.findViewById(R.id.clue_host_row_name);
            TextView state = row.findViewById(R.id.clue_host_row_state);
            name.setText(details.name);
            state.setText(stateText(details));
            boolean ready = details.state == ComputerDetails.State.ONLINE
                    && details.pairState == PairingManager.PairState.PAIRED;
            state.setTextColor(activity.getColor(ready ? R.color.clue_accent : R.color.clue_launcher_text_dim));
            boolean current = details.uuid != null && details.uuid.equals(currentUuid);
            row.setActivated(current);
            row.setOnClickListener(v -> {
                if (canWake(details)) {
                    listener.onWakeHost(details);
                    state.setText(R.string.launcher_chip_waking);
                    return;
                }
                after[0] = () -> listener.onHostPicked(details);
                open[0].close();
            });
            row.setOnLongClickListener(v -> {
                after[0] = () -> listener.onHostOptions(details);
                open[0].close();
                return true;
            });
            panel.addView(row);
            items.add(row);
            if (current || focus == null) {
                focus = row;
            }
        }
        if (computers.isEmpty()) {
            TextView none = new TextView(activity);
            none.setText(R.string.launcher_searching);
            none.setTextColor(activity.getColor(R.color.clue_launcher_text_dim));
            none.setTextSize(15);
            none.setPadding(Math.round(10 * density), Math.round(8 * density), 0, Math.round(10 * density));
            panel.addView(none);
            items.add(none);
        }

        // Add PC
        View add = inflater.inflate(R.layout.clue_host_row, panel, false);
        android.widget.ImageView addIcon = add.findViewById(R.id.clue_host_row_icon);
        addIcon.setImageResource(R.drawable.ic_add);
        addIcon.setImageTintList(android.content.res.ColorStateList.valueOf(activity.getColor(R.color.clue_accent)));
        TextView addName = add.findViewById(R.id.clue_host_row_name);
        addName.setText(R.string.launcher_add_pc);
        addName.setTextColor(activity.getColor(R.color.clue_accent));
        add.setOnClickListener(v -> {
            after[0] = listener::onAddHost;
            open[0].close();
        });
        panel.addView(add);
        items.add(add);
        if (focus == null) {
            focus = add;
        }

        // Manage PCs: the PCs page, grown from the chip once the picker has folded back
        if (listener.canManagePcs()) {
            View manage = inflater.inflate(R.layout.clue_host_row, panel, false);
            android.widget.ImageView manageIcon = manage.findViewById(R.id.clue_host_row_icon);
            manageIcon.setImageResource(R.drawable.clue_ic_computer);
            ((TextView) manage.findViewById(R.id.clue_host_row_name)).setText(R.string.clue_pcs_manage);
            manage.setOnClickListener(v -> {
                after[0] = listener::onManagePcs;
                open[0].close();
            });
            panel.addView(manage);
            items.add(manage);
        }

        open[0] = StepOut.open(host, anchor, activity.getColor(R.color.clue_accent), 10 * density,
                panel, Math.round(340 * density), items.toArray(new View[0]), focus, () -> {
                    anchor.requestFocus();
                    if (after[0] != null) {
                        after[0].run();
                    }
                });
    }
}
