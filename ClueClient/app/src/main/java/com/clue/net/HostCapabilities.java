package com.clue.net;

import java.util.Arrays;
import java.util.Locale;

/**
 * What the host of the current stream says it can do, in one place. Every protocol extension Clue
 * speaks is gated here on what the host advertised, never on the host's name or family:
 *
 * <ul>
 *   <li><b>Rubylight control messages</b>: the ids listed in every {@code a=x-rl-control:} line of
 *   the RTSP DESCRIBE answer (moonlight-common-c parses them; docs/control-messages.md in
 *   RamazanKara/Rubylight). A message is sent only when its id is listed.</li>
 *   <li><b>Rubylight serverinfo fields</b> that a feature needs on top of its id, such as
 *   {@code FecControlVersion} for FEC reports.</li>
 *   <li><b>ClueHost/Vibepollo extras</b>: {@code x-ss-video.captureTiming}. The HTTP extras
 *   (power actions, Apollo server commands) stay where they are: each is found by asking its
 *   endpoint.</li>
 *   <li><b>Client microphone stream</b> (Rubylight, Apollo): the {@code m=audio} Opus offer with
 *   microphone encryption in DESCRIBE, set up only when the user turned the microphone on
 *   (moonlight-common-c ClueMicWire.c; docs/microphone.md in RamazanKara/Rubylight).</li>
 * </ul>
 *
 * ClueHost, Sunshine and GFE send no {@code a=x-rl-control} line and no Rubylight fields, so for
 * them every Rubylight feature here reads false and nothing changes. Immutable.
 */
public final class HostCapabilities {
    /** 0x5530: the client's display-latch slack, every 500 ms (phase lock). */
    public static final int PHASE_LOCK_REPORT = 0x5530;
    /** 0x5531: the client's display luminance, the target of the host's Dolby Vision metadata. */
    public static final int DISPLAY_LUMINANCE = 0x5531;
    /** 0x5538: the host's notice that it lowered the bitrate for the network. */
    public static final int LINK_NOTICE = 0x5538;
    /** 0x5539: the client's once-a-second video FEC loss report. */
    public static final int FEC_REPORT = 0x5539;
    /** 0x553B: the host's notices when one of its text fields takes or loses focus. */
    public static final int TEXT_INPUT = 0x553B;

    /** 0x553E: the client's keyboard layout, at stream start and when it changes. */
    public static final int KEYBOARD_LAYOUT = 0x553E;

    /** A host that advertised nothing. */
    public static final HostCapabilities NONE = new HostCapabilities(new int[0], 0, false, false, 0, 0);

    private final int[] controlMessages; // sorted
    private final int fecControlVersion;
    private final boolean captureTiming;
    private final boolean microphone;
    private final int keyboardLayoutVersion;
    private final int textInputVersion;

    private HostCapabilities(int[] controlMessages, int fecControlVersion, boolean captureTiming,
                             boolean microphone, int keyboardLayoutVersion, int textInputVersion) {
        this.controlMessages = controlMessages;
        this.fecControlVersion = fecControlVersion;
        this.captureTiming = captureTiming;
        this.microphone = microphone;
        this.keyboardLayoutVersion = keyboardLayoutVersion;
        this.textInputVersion = textInputVersion;
    }

    /**
     * @param controlMessages   the a=x-rl-control ids, or null for none
     * @param fecControlVersion serverinfo FecControlVersion, 0 when absent
     * @param captureTiming     the host advertised x-ss-video.captureTiming
     */
    public static HostCapabilities of(int[] controlMessages, int fecControlVersion, boolean captureTiming) {
        return of(controlMessages, fecControlVersion, captureTiming, false);
    }

    /**
     * @param microphone the host offered the client microphone stream (Rubylight, Apollo) in its
     *                   DESCRIBE answer and set it up for this connection, which Clue asks for only
     *                   with the microphone setting on
     */
    public static HostCapabilities of(int[] controlMessages, int fecControlVersion, boolean captureTiming,
                                      boolean microphone) {
        int[] ids = controlMessages != null ? controlMessages.clone() : new int[0];
        Arrays.sort(ids);
        return new HostCapabilities(ids, Math.max(0, fecControlVersion), captureTiming, microphone, 0, 0);
    }

    /** A serverinfo version field: its number, or 0 when absent or not a number. */
    public static int parseVersion(String value) {
        if (value == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public boolean hasControlMessage(int id) {
        return Arrays.binarySearch(controlMessages, id) >= 0;
    }

    /** The host tells us when it lowers the bitrate for the network (0x5538). */
    public boolean linkNotices() {
        return hasControlMessage(LINK_NOTICE);
    }

    /** The host takes FEC reports (0x5539): listed in DESCRIBE and announced in serverinfo. */
    public boolean fecReports() {
        return hasControlMessage(FEC_REPORT) && fecControlVersion >= 1;
    }

    /**
     * The launch and resume query parameter that hands the host's video FEC percentage to our
     * 0x5539 reports ("&rlFecPercentage=auto"), or "" to keep the host's own setting. Only the
     * serverinfo element is known before the launch; a host with it lists 0x5539 too.
     */
    public static String fecLaunchParameter(boolean automaticFec, int fecControlVersion) {
        return automaticFec && fecControlVersion >= 1 ? "&rlFecPercentage=auto" : "";
    }

    /** The host takes the display luminance message (0x5531). */
    public boolean displayLuminance() {
        return hasControlMessage(DISPLAY_LUMINANCE);
    }

    /** The host steers its capture to our display latch from phase lock reports (0x5530). */
    public boolean phaseLock() {
        return hasControlMessage(PHASE_LOCK_REPORT);
    }

    /**
     * The host took the client microphone stream: it offered it in DESCRIBE (an {@code m=audio}
     * Opus offer with microphone encryption, bit 0x08) and answered its SETUP. Hosts that do not
     * offer it (ClueHost, Sunshine, GFE) read false, and so does any host when the setting is off.
     */
    public boolean microphone() {
        return microphone;
    }

    /** ClueHost/Vibepollo stamps frames with their capture time (x-ss-video.captureTiming). */
    public boolean captureTiming() {
        return captureTiming;
    }

    /** These capabilities with serverinfo {@code KeyboardLayoutVersion}, 0 when absent. */
    public HostCapabilities withKeyboardLayoutVersion(int version) {
        return new HostCapabilities(controlMessages, fecControlVersion, captureTiming, microphone,
                Math.max(0, version), textInputVersion);
    }

    /** These capabilities with serverinfo {@code TextInputVersion}, 0 when absent. */
    public HostCapabilities withTextInputVersion(int version) {
        return new HostCapabilities(controlMessages, fecControlVersion, captureTiming, microphone,
                keyboardLayoutVersion, Math.max(0, version));
    }

    /**
     * The host takes this device's keyboard layout (0x553E): listed in DESCRIBE and announced in
     * serverinfo ({@code KeyboardLayoutVersion} 1 or newer).
     */
    public boolean keyboardLayout() {
        return hasControlMessage(KEYBOARD_LAYOUT) && keyboardLayoutVersion >= 1;
    }

    /**
     * The host says when one of its text fields takes or loses focus (0x553B): listed in DESCRIBE
     * and announced in serverinfo ({@code TextInputVersion} 1 or newer).
     */
    public boolean textInput() {
        return hasControlMessage(TEXT_INPUT) && textInputVersion >= 1;
    }

    /** The host names the focused element in its text field notices ({@code TextInputVersion} 2). */
    public boolean textInputElementIds() {
        return textInput() && textInputVersion >= 2;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("control messages [");
        for (int i = 0; i < controlMessages.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(Locale.ROOT, "0x%04x", controlMessages[i]));
        }
        return sb.append("], FecControlVersion ").append(fecControlVersion)
                .append(", captureTiming ").append(captureTiming)
                .append("; link notices ").append(linkNotices())
                .append(", FEC reports ").append(fecReports())
                .append(", phase lock ").append(phaseLock())
                .append(", microphone ").append(microphone)
                .append(", keyboard layout ").append(keyboardLayout())
                .append(", text input ").append(textInput() ? "v" + textInputVersion : "no")
                .toString();
    }
}
