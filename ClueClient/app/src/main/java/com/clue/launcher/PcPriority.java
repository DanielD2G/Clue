package com.clue.launcher;

import android.content.Context;
import android.preference.PreferenceManager;
import android.text.TextUtils;

import com.clue.ui.ClueToast;
import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.PairingManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * CLUE: the user's PC priority order (set with Move up / Move down on the PCs page), kept on this
 * device, and the rule built on it: Clue connects to the highest-priority PC that is online, with
 * no prompt. A sleeping PC is never picked by itself; it stays in the PC menu to be woken.
 * PCs that are not in the stored order yet (just discovered or added) go after the ordered ones,
 * in the order they were given.
 */
public final class PcPriority {
    private static final String PREF_ORDER = "clue_pc_priority";

    private PcPriority() {
    }

    /** The stored order: PC uuids, highest priority first. */
    public static List<String> getOrder(Context c) {
        String s = PreferenceManager.getDefaultSharedPreferences(c).getString(PREF_ORDER, "");
        List<String> list = new ArrayList<>();
        for (String id : s.split(",")) {
            if (!id.isEmpty()) {
                list.add(id);
            }
        }
        return list;
    }

    public static void setOrder(Context c, List<String> uuids) {
        PreferenceManager.getDefaultSharedPreferences(c).edit().putString(PREF_ORDER, TextUtils.join(",", uuids)).apply();
    }

    /** Drops a PC from the order (it was removed). */
    public static void forget(Context c, String uuid) {
        List<String> order = getOrder(c);
        if (order.remove(uuid)) {
            setOrder(c, order);
        }
    }

    /** Where a PC sits in the order; PCs not in it rank after every ordered one. */
    public static int rank(List<String> order, String uuid) {
        int i = order.indexOf(uuid);
        return i >= 0 ? i : Integer.MAX_VALUE;
    }

    /** A copy of {@code computers} in priority order (stable for PCs not in the stored order). */
    public static List<ComputerDetails> sort(Context c, List<ComputerDetails> computers) {
        final List<String> order = getOrder(c);
        List<ComputerDetails> sorted = new ArrayList<>(computers);
        Collections.sort(sorted, (a, b) -> Integer.compare(rank(order, a.uuid), rank(order, b.uuid)));
        return sorted;
    }

    /**
     * Moves a PC {@code delta} places (-1 up, +1 down) within {@code shown} (the PCs in the order
     * the user sees them) and stores the result. Returns the new order.
     */
    public static List<String> move(Context c, List<String> shown, String uuid, int delta) {
        List<String> order = new ArrayList<>(shown);
        int i = order.indexOf(uuid), j = i + delta;
        if (i >= 0 && j >= 0 && j < order.size()) {
            Collections.swap(order, i, j);
        }
        setOrder(c, order);
        return order;
    }

    /** True for a PC that can be used right away: online and paired. */
    public static boolean isReady(ComputerDetails d) {
        return d.state == ComputerDetails.State.ONLINE && d.pairState == PairingManager.PairState.PAIRED;
    }

    /**
     * The highest-priority PC that is online and paired, or null. A sleeping or offline PC is never
     * returned, so nothing wakes a PC without the user asking.
     */
    public static ComputerDetails pickOnline(Context c, List<ComputerDetails> computers) {
        for (ComputerDetails d : sort(c, computers)) {
            if (isReady(d)) {
                return d;
            }
        }
        return null;
    }

    /**
     * Shows {@code text} as a Clue toast on the next screen that comes to the front (the switch
     * usually opens the other PC's library), or on {@code from} if it stays in front.
     */
    public static void toastOnNextScreen(final android.app.Activity from, final String text) {
        final android.app.Application app = from.getApplication();
        app.registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(android.app.Activity a) {
                app.unregisterActivityLifecycleCallbacks(this);
                com.clue.ui.ClueToast.show(a, text);
            }

            @Override
            public void onActivityCreated(android.app.Activity a, android.os.Bundle b) {
            }

            @Override
            public void onActivityStarted(android.app.Activity a) {
            }

            @Override
            public void onActivityPaused(android.app.Activity a) {
            }

            @Override
            public void onActivityStopped(android.app.Activity a) {
            }

            @Override
            public void onActivitySaveInstanceState(android.app.Activity a, android.os.Bundle b) {
            }

            @Override
            public void onActivityDestroyed(android.app.Activity a) {
            }
        });
    }

    /**
     * The short toast for a switch Clue made by itself: "Connected to Legion: DanielsPC is offline"
     * (or "is asleep" when the PC can be woken).
     */
    public static String switchToast(Context c, ComputerDetails to, ComputerDetails from) {
        boolean asleep = from.state == ComputerDetails.State.OFFLINE && from.macAddress != null;
        return c.getString(asleep ? R.string.clue_pcs_switched_asleep : R.string.clue_pcs_switched_offline, to.name, from.name);
    }

}
