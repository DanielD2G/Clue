package com.clue.net;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Changing the stream's bitrate without reconnecting: Rubylight's {@code GET /bitrate?bitrate=<kbps>}
 * on the paired HTTPS port (nvhttp.rs, docs/control-messages.md "Error correction reports" in
 * RamazanKara/Rubylight). The host caps the request by its {@code max_bitrate} and its runtime cap,
 * applies it to this device's streams and answers {@code <bitrate>} with the applied rate (0 on
 * failure). A successful request also hands the bitrate to the client for the rest of the session:
 * the host stops lowering it for the network.
 *
 * <p>Gate: Rubylight advertises its live encoder bitrate in serverinfo
 * ({@code RustHostEncoderBitrateKbps} and {@code RustHostInitialEncoderBitrateKbps}); the control is
 * offered only when both are there. That is the evidence Nightjar gates the feature on for
 * Rubylight. ClueHost (Vibepollo) also serves {@code /bitrate} and lists {@code runtime_bitrate} in
 * {@code /api/abr/capabilities}, but sends neither field, so it stays as it was.
 *
 * <p>Pure logic; {@code Game} runs the request on a worker thread.
 */
public final class LiveBitrate {
    /** The host's runtime cap for H.264, HEVC and AV1 (control-messages.md, configuration.md). */
    public static final int MAX_KBPS = 500_000;
    /** The protocol ceiling (2 Gbps); an applied rate above it is not believed. */
    static final int PROTOCOL_MAX_KBPS = 2_000_000;
    /** The steps the quick menu offers, in kbps; the launch rate is added when it is not one. */
    static final int[] STEPS_KBPS = {10_000, 20_000, 30_000, 50_000, 80_000, 100_000, 150_000, 200_000, 300_000};

    private static final Pattern BITRATE = Pattern.compile("<bitrate>\\s*(\\d{1,10})\\s*</bitrate>");
    private static final Pattern STATUS = Pattern.compile("status_code=\"(\\d{1,4})\"");
    private static final Pattern MESSAGE = Pattern.compile("status_message=\"([^\"]{0,200})\"");

    private LiveBitrate() {
    }

    /** Whether the host advertised a live encoder bitrate that a client may change. */
    public static boolean supported(String serverInfo) {
        return ServerInfoXml.has(serverInfo, "RustHostEncoderBitrateKbps")
                && ServerInfoXml.has(serverInfo, "RustHostInitialEncoderBitrateKbps");
    }

    /** The rates the menu lists, ascending, each at most {@link #MAX_KBPS}, with {@code currentKbps} among them. */
    public static int[] choices(int currentKbps) {
        int[] out = Arrays.copyOf(STEPS_KBPS, STEPS_KBPS.length + 1);
        int n = STEPS_KBPS.length;
        if (currentKbps > 0 && currentKbps <= MAX_KBPS && Arrays.binarySearch(STEPS_KBPS, currentKbps) < 0) {
            out[n++] = currentKbps;
        }
        out = Arrays.copyOf(out, n);
        Arrays.sort(out);
        return out;
    }

    /** The index of {@code kbps} in {@code choices}, or -1. */
    public static int indexOf(int[] choices, int kbps) {
        for (int i = 0; i < choices.length; i++) {
            if (choices[i] == kbps) {
                return i;
            }
        }
        return -1;
    }

    /** "80 Mbps", "12.5 Mbps". */
    public static String label(int kbps) {
        if (kbps % 1000 == 0) {
            return (kbps / 1000) + " Mbps";
        }
        return String.format(java.util.Locale.ROOT, "%.1f Mbps", kbps / 1000f);
    }

    /** What came of one request. */
    public static final class Result {
        /** The rate the host applied, in kbps; 0 when it applied none. */
        public final int appliedKbps;
        /** The host's reason, or the error, when it applied none; null otherwise. */
        public final String error;

        Result(int appliedKbps, String error) {
            this.appliedKbps = appliedKbps;
            this.error = error;
        }

        public boolean ok() {
            return appliedKbps > 0;
        }
    }

    /** The host's {@code GET /bitrate}. */
    public interface Requester {
        /** Sends the request; throws when the host could not be asked. */
        HostUpdateFollower.Answer get(int kbps) throws java.io.IOException;
    }

    /** Asks the host for {@code kbps} once (blocking: never on the UI or a stream thread). */
    public static Result set(Requester host, int kbps) {
        if (kbps <= 0 || kbps > MAX_KBPS) {
            return new Result(0, "out of range");
        }
        try {
            return parse(host.get(kbps));
        } catch (java.io.IOException | RuntimeException e) {
            return new Result(0, String.valueOf(e.getMessage()));
        }
    }

    /** Reads an answer: the applied rate when the host said 200 and named a rate above 0. */
    static Result parse(HostUpdateFollower.Answer a) {
        if (a == null) {
            return new Result(0, "no answer");
        }
        String body = a.body != null ? a.body : "";
        Matcher status = STATUS.matcher(body);
        int code = status.find() ? Integer.parseInt(status.group(1)) : a.code;
        Matcher rate = BITRATE.matcher(body);
        long applied = rate.find() ? Long.parseLong(rate.group(1)) : 0;
        if (a.code == 200 && code == 200 && applied > 0 && applied <= PROTOCOL_MAX_KBPS) {
            return new Result((int) applied, null);
        }
        Matcher message = MESSAGE.matcher(body);
        return new Result(0, message.find() ? message.group(1) : "HTTP " + (a.code != 200 ? a.code : code));
    }
}
