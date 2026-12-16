package com.clue.launcher;

import com.clue.net.LaunchModes;

import java.util.ArrayList;
import java.util.List;

/**
 * The order of Home's mode cards, which the user can change (Move left / Move right / Make main
 * mode, from a mode's long-press menu or its page's Options). The first mode is the one Home
 * opens on, so the hero shows it. The order holds every known mode by its {@link LaunchModes} id,
 * shown or not: a mode a PC does not publish keeps its place for the PCs that do. Stored as one
 * comma-separated string ({@link LauncherStore#modeOrder}), the same for every PC.
 */
public final class ModeOrder {
    /** Clue's own order: Desktop, Xbox mode, Steam Big Picture, Second screen, Mirror. */
    public static final int[] DEFAULT = {LaunchModes.DESKTOP_ID, LaunchModes.XBOX_ID, LaunchModes.BIG_PICTURE_ID,
            LaunchModes.SECOND_SCREEN_ID, LaunchModes.MIRROR_ID};

    private ModeOrder() {
    }

    /**
     * The full order from what was stored: the stored ids that are known modes, once each, then
     * the known modes the string lacks in their default order. Null or garbage gives the default.
     */
    public static List<Integer> parse(String raw) {
        List<Integer> out = new ArrayList<>();
        if (raw != null) {
            for (String part : raw.split(",")) {
                try {
                    int id = Integer.parseInt(part.trim());
                    if (isKnown(id) && !out.contains(id)) {
                        out.add(id);
                    }
                } catch (NumberFormatException ignored) {
                    // skipped
                }
            }
        }
        for (int id : DEFAULT) {
            if (!out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    public static String format(List<Integer> order) {
        StringBuilder b = new StringBuilder();
        for (int id : order) {
            if (b.length() > 0) {
                b.append(',');
            }
            b.append(id);
        }
        return b.toString();
    }

    /** {@code ids} (the modes a PC shows) sorted by {@code order}; ids it lacks go last, as they came. */
    public static List<Integer> sort(List<Integer> ids, List<Integer> order) {
        List<Integer> out = new ArrayList<>();
        for (int id : order) {
            if (ids.contains(id)) {
                out.add(id);
            }
        }
        for (int id : ids) {
            if (!out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    /**
     * The full order after moving {@code id} by {@code delta} places among the {@code shown} modes
     * (as they show, left to right), clamped to the row's ends: -1 swaps it with the card on its
     * left, and minus its index makes it the first. Modes not shown keep their places in the
     * order. Unchanged when {@code id} is not shown.
     */
    public static List<Integer> move(List<Integer> order, List<Integer> shown, int id, int delta) {
        int from = shown.indexOf(id);
        if (from < 0) {
            return new ArrayList<>(order);
        }
        List<Integer> row = new ArrayList<>(shown);
        int to = Math.max(0, Math.min(row.size() - 1, from + delta));
        row.remove(from);
        row.add(to, id);
        // The shown modes take their slots in the full order in their new sequence
        List<Integer> out = new ArrayList<>(order);
        for (int id2 : shown) {
            if (!out.contains(id2)) {
                out.add(id2);
            }
        }
        int next = 0;
        for (int i = 0; i < out.size(); i++) {
            if (shown.contains(out.get(i))) {
                out.set(i, row.get(next++));
            }
        }
        return out;
    }

    private static boolean isKnown(int id) {
        for (int d : DEFAULT) {
            if (d == id) {
                return true;
            }
        }
        return false;
    }
}
