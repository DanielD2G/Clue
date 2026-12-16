/*
 * Translated from Rubylight's Nightjar client,
 * client/app/src/main/java/com/limelight/binding/video/HdrBitstream.java (queuedLength,
 * rpuQueuedLength, isRpu), https://github.com/RamazanKara/Rubylight
 * Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
 * Modified for Clue: only the byte[] form of the HEVC (profile 8) check, in one method.
 */
package com.clue.hdr;

/**
 * Keeps HEVC access units without a Dolby Vision RPU away from a Dolby Vision decoder.
 *
 * <p>Rubylight puts the RPU (NAL unit type 62) last in every frame of a Dolby Vision stream, except
 * while the stream has fallen back to SDR. Some Dolby Vision decoders misbehave on frames without
 * one (an NVIDIA Shield's takes the hardware composer down, nightjar#193), so the renderer checks
 * each picture before queuing it and leaves the Dolby Vision decoder for the plain HEVC one on the
 * first frame that has none. The zero padding of the last FEC shard follows the RPU (legal
 * trailing_zero_8bits for HEVC, which moonlight-common-c does not trim), and MediaTek's parser
 * reads those zeros as RPU data, so the queued length leaves them out. Every NAL unit ends with a
 * nonzero byte, so nothing of the picture or the RPU is lost.
 *
 * <p>Runs only on streams whose ANNOUNCE asked for Dolby Vision and while their Dolby Vision
 * decoder is in use; it allocates nothing.
 */
public final class DolbyVisionRpu {
    // An RPU is at most about 500 bytes; a NAL unit that starts further back means there is none.
    private static final int SEARCH_BYTES = 4096;
    private static final int HEVC_RPU = 62;

    private DolbyVisionRpu() {
    }

    /**
     * The length to queue: the access unit without its trailing zero bytes when its last NAL unit
     * is an RPU, or -1 when it is not.
     */
    public static int queuedLength(byte[] data, int length) {
        int end = Math.min(length, data.length);
        while (end > 0 && data[end - 1] == 0) {
            end--;
        }
        for (int i = end - 4; i >= Math.max(0, end - SEARCH_BYTES); i--) {
            if (data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1) {
                return ((data[i + 3] >> 1) & 0x3f) == HEVC_RPU ? end : -1;
            }
        }
        return -1;
    }
}
