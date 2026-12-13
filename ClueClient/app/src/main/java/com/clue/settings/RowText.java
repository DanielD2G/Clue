package com.clue.settings;

import android.app.Activity;
import android.os.Build;
import android.preference.ListPreference;

import com.clue.defaults.Vbc2Profile;
import com.clue.net.HostCapabilities;
import com.clue.settings.ClueSettingsPage.RowView;
import com.limelight.R;
import com.limelight.preferences.SeekBarPreference;

import java.util.Locale;

/**
 * The text a Settings row shows: a slider's value, a choice's labels and values, a resolution as
 * "2560 x 1600", and the Stream section's summary line.
 */
final class RowText {
    private final Activity a;

    final String pc;
    final boolean offersVbc2;
    boolean vbc2;

    RowText(Activity a) {
        this.a = a;
        pc = a.getIntent().getStringExtra(Vbc2Profile.HOST);
        offersVbc2 = pc != null && a.getIntent().getBooleanExtra(Vbc2Profile.OFFERED, false);
        vbc2 = Vbc2Profile.selected(a, pc);
    }

    private String vbc2Label() {
        return a.getString(offersVbc2 ? R.string.clue_vbc2_name : R.string.clue_vbc2_missing);
    }

    String choiceValue(RowView rv) {
        if (vbc2) {
            switch (rv.row.key) {
                case ClueSettingsSpec.KEY_CODEC: return ClueSettingsSpec.VBC2;
                case ClueSettingsSpec.KEY_RESOLUTION: return HostCapabilities.VBC2_WIDTH + "x" + HostCapabilities.VBC2_HEIGHT;
                case ClueSettingsSpec.KEY_FPS: return Integer.toString(HostCapabilities.VBC2_FPS);
            }
        }
        return ((ListPreference) rv.pref).getValue();
    }

    static String sliderText(SeekBarPreference sp, int v) {
        int d = Math.max(1, sp.getDivisor());
        String t = v % d == 0 ? String.valueOf(v / d) : String.format(Locale.getDefault(), "%.1f", v / (float) d);
        String suffix = sp.getSuffix();
        return suffix == null ? t : t + (suffix.length() > 1 ? " " + suffix : suffix);
    }

    String[] choiceValues(RowView rv) {
        if (rv.row.values != null) {
            return rv.row.values;
        }
        CharSequence[] v = ((ListPreference) rv.pref).getEntryValues();
        String[] out = new String[v.length];
        for (int i = 0; i < v.length; i++) {
            out[i] = v[i].toString();
        }
        return out;
    }

    String[] choiceLabels(RowView rv) {
        ListPreference lp = (ListPreference) rv.pref;
        if (rv.row.labels != null) {
            String[] out = new String[rv.row.labels.length];
            for (int i = 0; i < out.length; i++) {
                out[i] = a.getString(rv.row.labels[i]);
            }
            return out;
        }
        CharSequence[] e = lp.getEntries();
        String[] values = choiceValues(rv);
        String[] out = new String[e.length];
        String nativePrefix = a.getString(R.string.resolution_prefix_native);
        String fullscreenPrefix = a.getString(R.string.resolution_prefix_native_fullscreen);
        boolean bothNatives = false;
        if (ClueSettingsSpec.KEY_RESOLUTION.equals(rv.row.key)) {
            for (CharSequence n : e) {
                bothNatives |= n.toString().startsWith(fullscreenPrefix);
            }
        }
        for (int i = 0; i < e.length; i++) {
            String name = e[i].toString();
            if (ClueSettingsSpec.KEY_RESOLUTION.equals(rv.row.key)) {
                // As the mockup: "2560 x 1600", and the screen's own size marked as such
                String size = resolutionText(values[i]);
                if (name.startsWith(fullscreenPrefix) || (name.startsWith(nativePrefix) && !bothNatives)) {
                    name = a.getString(R.string.clue_settings_resolution_this_screen, size);
                } else if (name.startsWith(nativePrefix)) {
                    name = a.getString(R.string.clue_settings_resolution_safe_area, size);
                } else {
                    name = size;
                }
            } else if (ClueSettingsSpec.KEY_LANGUAGE.equals(rv.row.key) && "default".equals(values[i])) {
                name = a.getString(R.string.clue_settings_language_system);
            }
            out[i] = name;
        }
        return out;
    }

    String resolutionText(String value) {
        int x = value.indexOf('x');
        if (x > 0) {
            try {
                return a.getString(R.string.clue_settings_resolution_value,
                        Integer.parseInt(value.substring(0, x)), Integer.parseInt(value.substring(x + 1)));
            } catch (NumberFormatException ignored) {
            }
        }
        return value;
    }

    static int indexOf(String[] values, String v) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(v)) {
                return i;
            }
        }
        return -1;
    }

    String choiceText(RowView rv) {
        if (ClueSettingsSpec.KEY_LANGUAGE.equals(rv.row.key) && Build.VERSION.SDK_INT >= 33) {
            // Android 13+ keeps the app's language in its own settings
            android.app.LocaleManager lm = a.getSystemService(android.app.LocaleManager.class);
            android.os.LocaleList l = lm != null ? lm.getApplicationLocales() : null;
            if (l == null || l.isEmpty()) {
                return a.getString(R.string.clue_settings_language_system);
            }
            String name = l.get(0).getDisplayName(l.get(0));
            return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(l.get(0)) + name.substring(1);
        }
        if (vbc2 && ClueSettingsSpec.KEY_CODEC.equals(rv.row.key)) return vbc2Label();
        String value = choiceValue(rv);
        if (ClueSettingsSpec.KEY_RESOLUTION.equals(rv.row.key)) {
            return resolutionText(value); // the pill drops "(this screen)", as the mockup's shortRes
        }
        int i = indexOf(choiceValues(rv), value);
        return i >= 0 ? choiceLabels(rv)[i] : value != null ? value : "";
    }

    // "2560 x 1600 · 120 FPS · 80 Mbps · HEVC", from the real preferences
    String summary(ClueSettingsPage.Host host) {
        if (vbc2) {
            return a.getString(R.string.clue_settings_summary_line,
                    a.getString(R.string.clue_settings_resolution_value, HostCapabilities.VBC2_WIDTH, HostCapabilities.VBC2_HEIGHT),
                    a.getString(R.string.clue_settings_fps_value, Integer.toString(HostCapabilities.VBC2_FPS)),
                    a.getString(R.string.clue_gp_mbps, HostCapabilities.VBC2_KBPS / 1000), vbc2Label());
        }
        ListPreference res = (ListPreference) host.find(ClueSettingsSpec.KEY_RESOLUTION);
        ListPreference fps = (ListPreference) host.find(ClueSettingsSpec.KEY_FPS);
        SeekBarPreference bitrate = (SeekBarPreference) host.find(ClueSettingsSpec.KEY_BITRATE);
        ListPreference codec = (ListPreference) host.find(ClueSettingsSpec.KEY_CODEC);
        String r = res != null ? resolutionText(res.getValue()) : "";
        String f = fps != null ? a.getString(R.string.clue_settings_fps_value, fps.getValue()) : "";
        String b = bitrate != null ? sliderText(bitrate, bitrate.getValue()) : "";
        String c = "";
        if (codec != null) {
            int i = indexOf(ClueSettingsSpec.CODEC_VALUES, codec.getValue());
            c = a.getString(ClueSettingsSpec.CODEC_LABELS[Math.max(0, i)]);
        }
        return a.getString(R.string.clue_settings_summary_line, r, f, b, c);
    }
}
