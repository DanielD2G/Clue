package com.clue.net;

/**
 * What the host's paired-client power actions allow this client (GET /power-actions/v1 on
 * Vibepollo and ClueHost, docs/power-actions.md in the host repo). {@code NvHTTP} reads it from
 * the host; null there means the host has no power actions.
 */
public final class PowerActions {
    public final boolean supported;
    public final boolean allowed;
    public final boolean available;
    public final String sleepToken;

    public PowerActions(boolean supported, boolean allowed, boolean available, String sleepToken) {
        this.supported = supported;
        this.allowed = allowed;
        this.available = available;
        this.sleepToken = sleepToken;
    }

    /** The host lets this client put the PC to sleep (it may still be busy right now). */
    public boolean permitted() {
        return supported && allowed;
    }
}
