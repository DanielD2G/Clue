package com.clue.defaults;

import java.util.ArrayList;
import java.util.List;

/**
 * Which frame rates the Settings screen hides for a panel. An entry is hidden when the panel's
 * fastest mode is more than 2 Hz below it, since some panels report a rate rounded down
 * (164.9 for 165). 30 and 60 are never hidden.
 */
public final class FrameRateChoices {
    /** A hidden frame rate, and the value a stored choice of it falls back to. */
    public static final class Hidden {
        public final String value;
        public final String fallback;

        Hidden(String value, String fallback) {
            this.value = value;
            this.fallback = fallback;
        }
    }

    private FrameRateChoices() {
    }

    /**
     * The entries to hide for a panel whose fastest mode is {@code maxRefreshHz}, fastest first.
     * They must be applied in this order: a stored 165 that falls back to 120 on a 90 Hz panel
     * falls again, to 90, when 120 is hidden next.
     */
    public static List<Hidden> hidden(float maxRefreshHz) {
        List<Hidden> hidden = new ArrayList<>(4);
        if (maxRefreshHz < 163) {
            hidden.add(new Hidden("165", maxRefreshHz >= 142 ? "144" : "120"));
        }
        if (maxRefreshHz < 142) {
            hidden.add(new Hidden("144", "120"));
        }
        if (maxRefreshHz < 118) {
            hidden.add(new Hidden("120", "90"));
        }
        if (maxRefreshHz < 88) {
            hidden.add(new Hidden("90", "60"));
        }
        return hidden;
    }
}
