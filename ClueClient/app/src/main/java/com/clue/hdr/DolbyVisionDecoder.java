package com.clue.hdr;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;

import com.limelight.LimeLog;

/**
 * Finds the hardware video/dolby-vision decoder for Rubylight's Dolby Vision profile 8 streams
 * (DolbyVisionProfileDvheSt: an HDR10-compatible HEVC base layer with RPU NAL units). Software
 * decoders are never used, and a decoder that advertises FEATURE_LowLatency wins over one that
 * does not, as for every other codec. Looked up only while the Dolby Vision setting is on.
 */
public final class DolbyVisionDecoder {
    private DolbyVisionDecoder() {
    }

    /** The decoder, or null when the device has none. */
    public static MediaCodecInfo find() {
        MediaCodecInfo fallback = null;
        try {
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (info.isEncoder() || !hardware(info) || !takesProfile8(info)) {
                    continue;
                }
                if (info.getCapabilitiesForType(HdrFormats.MIME_DOLBY_VISION)
                        .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) {
                    return info;
                }
                if (fallback == null) {
                    fallback = info;
                }
            }
        } catch (RuntimeException e) {
            // Some decoders throw from getCapabilitiesForType(); none is used then
            LimeLog.warning("Dolby Vision decoder lookup failed: " + e);
        }
        return fallback;
    }

    private static boolean hardware(MediaCodecInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated() && !info.isSoftwareOnly() && !info.isAlias();
        }
        String name = info.getName().toLowerCase(java.util.Locale.ROOT);
        return !name.startsWith("omx.google.") && !name.startsWith("c2.android.");
    }

    private static boolean takesProfile8(MediaCodecInfo info) {
        for (String type : info.getSupportedTypes()) {
            if (!type.equalsIgnoreCase(HdrFormats.MIME_DOLBY_VISION)) {
                continue;
            }
            for (MediaCodecInfo.CodecProfileLevel pl : info.getCapabilitiesForType(type).profileLevels) {
                if (pl.profile == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt) {
                    return true;
                }
            }
        }
        return false;
    }
}
