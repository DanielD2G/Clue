package com.clue.input.dualsense;

import android.content.SharedPreferences;
import android.hardware.usb.UsbDevice;

/**
 * The "USB DualSense driver" setting and what it lets UsbDriverService claim.
 *
 * Off by default: with it on, a DualSense on USB is read by {@link DualSenseUsbController}
 * instead of Android's input stack, which changes that pad's input path and has not been measured
 * on the reference tablets yet. It is what lets the host's adaptive trigger effects reach the pad.
 * A DualSense on Bluetooth is never claimed: Android lets no app write its output reports.
 */
public final class DualSenseUsb {
    public static final String PREF = "clue_usb_dualsense";
    public static final boolean DEFAULT = false;

    private DualSenseUsb() {}

    public static boolean enabled(SharedPreferences prefs) {
        return prefs.getBoolean(PREF, DEFAULT);
    }

    /** True when the setting is on and the device is a DualSense or Edge with a HID interface. */
    public static boolean shouldClaim(UsbDevice device, boolean enabled) {
        return enabled && DualSenseUsbController.canClaimDevice(device);
    }
}
