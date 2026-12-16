package com.clue.chroma;

import static org.junit.Assert.*;

import com.limelight.R;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class FullChromaTest {
    // Limelight.h values Clue already offers
    private static final int H264 = 0x0001, H265 = 0x0100, H265_MAIN10 = 0x0200,
            AV1_MAIN8 = 0x1000, AV1_MAIN10 = 0x2000;
    private static final int MASK_H264 = 0x000F, MASK_H265 = 0x0F00, CLUE_MASK_10BIT = 0x2200;

    @Test
    public void settingOffAddsNothingWhateverTheDevice() {
        assertEquals(0, FullChroma.videoFormats(false, false));
        assertEquals(0, FullChroma.videoFormats(false, true));
    }

    @Test
    public void noHardwareDecoderAddsNothing() {
        // No software fallback: without the decoder the stream starts in 4:2:0
        assertEquals(0, FullChroma.videoFormats(true, false));
    }

    @Test
    public void onWithADecoderAddsOnlyHevc8Bit444() {
        int bits = FullChroma.videoFormats(true, true);
        assertEquals(FullChroma.VIDEO_FORMAT_H265_REXT8_444, bits);
        assertEquals(bits, bits & MASK_H265);
        assertEquals(0, bits & MASK_H264);
        // Does not make NvConnection think the client asked for HDR
        assertEquals(0, bits & CLUE_MASK_10BIT);
    }

    @Test
    public void onlyA444FormatIsNegotiated444() {
        for (int f : new int[] {H264, H265, H265_MAIN10, AV1_MAIN8, AV1_MAIN10}) {
            assertFalse(Integer.toHexString(f), FullChroma.negotiated(f));
        }
        assertTrue(FullChroma.negotiated(0x0004)); // H264_HIGH8_444
        assertTrue(FullChroma.negotiated(0x0400)); // H265_REXT8_444
        assertTrue(FullChroma.negotiated(0x0800)); // H265_REXT10_444
        assertTrue(FullChroma.negotiated(0x4000)); // AV1_HIGH8_444
        assertTrue(FullChroma.negotiated(0x8000)); // AV1_HIGH10_444
    }

    @Test
    public void unavailableOnlyWithoutADecoder() {
        assertEquals(0, FullChroma.unavailableReason(true));
        assertEquals(R.string.clue_settings_yuv444_no_decoder, FullChroma.unavailableReason(false));
    }

    @Test
    public void constantsMatchMoonlightCommonC() throws IOException {
        String h = new String(Files.readAllBytes(Paths.get(
                "src/main/jni/moonlight-core/moonlight-common-c/src/Limelight.h")), StandardCharsets.UTF_8);
        assertEquals(FullChroma.VIDEO_FORMAT_H265_REXT8_444, define(h, "VIDEO_FORMAT_H265_REXT8_444"));
        assertEquals(FullChroma.VIDEO_FORMAT_MASK_YUV444, define(h, "VIDEO_FORMAT_MASK_YUV444"));
    }

    private static int define(String header, String name) {
        Matcher m = Pattern.compile("#define\\s+" + name + "\\s+0x([0-9A-Fa-f]+)").matcher(header);
        assertTrue(name, m.find());
        return Integer.parseInt(m.group(1), 16);
    }
}
