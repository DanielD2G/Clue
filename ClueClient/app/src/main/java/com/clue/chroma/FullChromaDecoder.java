package com.clue.chroma;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;

import com.limelight.LimeLog;

import java.util.Locale;

/**
 * Finds a hardware HEVC decoder that lists HEVCProfileMain444. The decoder Clue already chose for
 * HEVC wins when it takes the profile; otherwise a decoder that advertises FEATURE_LowLatency
 * wins over one that does not. Software decoders are never returned. Looked up only while the
 * full chroma setting is on.
 */
public final class FullChromaDecoder {
    private static final String MIME_HEVC = "video/hevc";

    private FullChromaDecoder() {
    }

    /** The decoder, or null when the device has none. {@code preferred} may be null. */
    public static MediaCodecInfo find(MediaCodecInfo preferred) {
        try {
            if (preferred != null && hardware(preferred) && takesMain444(preferred)) {
                return preferred;
            }
            MediaCodecInfo fallback = null;
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (info.isEncoder() || !hardware(info) || !takesMain444(info)) {
                    continue;
                }
                if (info.getCapabilitiesForType(MIME_HEVC)
                        .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) {
                    return info;
                }
                if (fallback == null) {
                    fallback = info;
                }
            }
            return fallback;
        } catch (RuntimeException e) {
            // Some decoders throw from getCapabilitiesForType(); none is used then
            LimeLog.warning("HEVC 4:4:4 decoder lookup failed: " + e);
            return null;
        }
    }

    private static boolean hardware(MediaCodecInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated() && !info.isSoftwareOnly() && !info.isAlias();
        }
        String name = info.getName().toLowerCase(Locale.ROOT);
        return !name.startsWith("omx.google.") && !name.startsWith("c2.android.");
    }

    private static boolean takesMain444(MediaCodecInfo info) {
        for (String type : info.getSupportedTypes()) {
            if (!type.equalsIgnoreCase(MIME_HEVC)) {
                continue;
            }
            for (MediaCodecInfo.CodecProfileLevel pl : info.getCapabilitiesForType(type).profileLevels) {
                if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain444) {
                    return true;
                }
            }
        }
        return false;
    }
}
