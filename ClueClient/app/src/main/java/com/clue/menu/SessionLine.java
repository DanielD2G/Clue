package com.clue.menu;

import java.util.Locale;

/** The quick menu header's live line, such as "PC · 1904p · 165 FPS · AV1 · 1:24:07". */
public final class SessionLine {
    private SessionLine() {
    }

    /**
     * Builds the line. The PC name and the codec are left out when null, and the session clock
     * when {@code elapsedMs} is negative (the stream has not started).
     */
    public static String format(String pcName, int height, int fps, String codec, long elapsedMs) {
        StringBuilder sb = new StringBuilder();
        if (pcName != null) sb.append(pcName).append(" · ");
        sb.append(height).append("p · ").append(fps).append(" FPS");
        if (codec != null) sb.append(" · ").append(codec);
        if (elapsedMs >= 0) {
            long s = elapsedMs / 1000;
            sb.append(" · ").append(String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60));
        }
        return sb.toString();
    }
}
