package com.clue.net;

/**
 * Starting a game while another device plays one on the PC. Rubylight shows that device's game only
 * to the device itself, so here the PC looks idle and the launch gets a 410: "launch again within 60
 * seconds to confirm". Without help, a second tap would close the other device's game with no
 * question asked.
 *
 * <p>Rubylight takes {@code rlConfirmReplace} on {@code /launch} ({@code docs/control-messages.md},
 * {@code launch_steps.rs}): {@code 1} closes the running game as the user's answer to the 410, any
 * other value never does and asks again. On a host that serves the native API (serverinfo
 * {@code NativeApiVersion} 1 or higher), Clue sends {@code 0} on every launch, shows its own
 * question on the 410 and launches again with {@code 1} only when the user says yes. Other hosts get
 * no parameter and keep today's behaviour, the 410 shown as a failure.
 */
public final class ReplaceConfirmation {
    /** The status a host answers a launch with when it needs the user to confirm the replacement. */
    public static final int PROMPT_STATUS = 410;

    private ReplaceConfirmation() {
    }

    /** Whether the host takes {@code rlConfirmReplace}, from serverinfo's NativeApiVersion. */
    public static boolean supported(int nativeApiVersion) {
        return nativeApiVersion >= 1;
    }

    /** The parameter a {@code /launch} adds: nothing, the default "0", or "1" for a confirmed launch. */
    public static String launchParameter(boolean supported, boolean confirmed) {
        if (!supported) {
            return "";
        }
        return confirmed ? "&rlConfirmReplace=1" : "&rlConfirmReplace=0";
    }

    /** Whether a failed {@code /launch} is the host asking to confirm, so Clue asks the user. */
    public static boolean isPrompt(boolean supported, int statusCode) {
        return supported && statusCode == PROMPT_STATUS;
    }
}
