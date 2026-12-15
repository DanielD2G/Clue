package com.clue.hdr;

/**
 * Rubylight's display luminance message, control message 0x5531 (docs/control-messages.md in
 * RamazanKara/Rubylight): the screen's light levels, which the host uses as the target display of
 * the Dolby Vision metadata it writes (level 2) and logs. It does not change HDR10 metadata.
 *
 * <p>16 bytes, little-endian: version 1, flags (bit 0: the screen can show HDR10 or HLG now), two
 * reserved bytes, then the peak and the frame-average maximum in hundredths of a nit and the black
 * level in ten-thousandths of a nit, each 0 when unknown. A value the host would reject (a peak
 * outside 1 to 10,000 nits, an average above the peak, a black level of 1 nit or more) is sent as
 * 0, so the rest of the message still counts.
 *
 * <p>Clue sends it only on a stream whose ANNOUNCE asked for Dolby Vision or HLG, to a host that
 * lists 0x5531, so streams with those settings off send nothing new.
 */
public final class DisplayLuminance {
    public static final int VERSION = 1;
    public static final int LENGTH = 16;
    public static final int FLAG_HDR = 1;

    private DisplayLuminance() {
    }

    /**
     * @param hdrNow  the screen can show HDR10 or HLG in its current mode
     * @param peak    Display.HdrCapabilities.getDesiredMaxLuminance(), nits; 0 or less if unknown
     * @param average getDesiredMaxAverageLuminance(), nits
     * @param black   getDesiredMinLuminance(), nits
     */
    public static byte[] encode(boolean hdrNow, float peak, float average, float black) {
        long peakUnits = peak >= 1f && peak <= 10_000f ? Math.round(peak * 100.0) : 0;
        long averageUnits = average > 0f && average <= 10_000f ? Math.round(average * 100.0) : 0;
        if (peakUnits != 0 && averageUnits > peakUnits) {
            averageUnits = 0;
        }
        long blackUnits = black > 0f && black < 1f ? Math.round(black * 10_000.0) : 0;

        byte[] out = new byte[LENGTH];
        out[0] = VERSION;
        out[1] = (byte) (hdrNow ? FLAG_HDR : 0);
        putU32(out, 4, peakUnits);
        putU32(out, 8, averageUnits);
        putU32(out, 12, blackUnits);
        return out;
    }

    private static void putU32(byte[] out, int at, long v) {
        out[at] = (byte) v;
        out[at + 1] = (byte) (v >>> 8);
        out[at + 2] = (byte) (v >>> 16);
        out[at + 3] = (byte) (v >>> 24);
    }
}
