/*
 * Translated from Rubylight's Nightjar client,
 * client/app/src/main/java/com/limelight/binding/input/driver/DualSenseController.java,
 * https://github.com/RamazanKara/Rubylight
 * Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
 * Modified for Clue: the waveform haptics and controller audio parts are left out; the input
 * thread takes no lock and allocates nothing per report; output goes through
 * DualSenseOutputSlots into one preallocated report; the motion rate is handed over in volatile
 * fields instead of under the controller's monitor.
 */
package com.clue.input.dualsense;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.os.Process;
import android.os.SystemClock;

import com.limelight.LimeLog;
import com.limelight.binding.input.driver.AbstractController;
import com.limelight.binding.input.driver.UsbDriverListener;
import com.limelight.nvstream.jni.MoonBridge;

/**
 * A DualSense or DualSense Edge on USB, driven from user space so the host's adaptive trigger
 * effects (control message 0x5503) reach it: Android has no API for them. It reads input, touchpad,
 * motion and battery from the HID interface and writes rumble, the light bar and trigger effects.
 * Only the HID interface is claimed; the pad's audio interfaces stay with Android.
 *
 * Two threads, never sharing a lock:
 * - the input thread reads each report and hands it to the listener at once, at the input
 *   priority, with no lock and no allocation;
 * - the output thread waits on {@link DualSenseOutputSlots} and writes one report at a time with a
 *   short timeout. Its slots hold only the newest value of each kind.
 */
public final class DualSenseUsbController extends AbstractController {
    private static final int SONY = 0x054C;
    private static final int DUALSENSE = 0x0CE6;
    private static final int DUALSENSE_EDGE = 0x0DF2;
    private static final int READ_TIMEOUT_MS = 1000;
    private static final int WRITE_TIMEOUT_MS = 100;

    private final UsbDevice device;
    private final UsbDeviceConnection connection;
    private final UsbDriverListener listener;
    private final boolean edge;

    private final DualSenseReport.Calibration calibration = new DualSenseReport.Calibration();
    private final DualSenseOutputSlots slots = new DualSenseOutputSlots();
    private DualSenseReport.Output output;

    private UsbInterface hidInterface;
    private UsbEndpoint inEndpoint, outEndpoint;
    private volatile Thread inputThread, outputThread;
    private final Object stopLock = new Object();
    private volatile boolean stopped;
    private boolean released;

    // Written by the control stream's callback thread, read by the input thread
    private volatile long accelIntervalNs, gyroIntervalNs;

    public DualSenseUsbController(UsbDevice device, UsbDeviceConnection connection, int deviceId,
                                  UsbDriverListener listener) {
        super(deviceId, listener, device.getVendorId(), device.getProductId());
        this.device = device;
        this.connection = connection;
        this.listener = listener;
        edge = device.getProductId() == DUALSENSE_EDGE;
        type = MoonBridge.LI_CTYPE_PS;
        capabilities = MoonBridge.LI_CCAP_ANALOG_TRIGGERS | MoonBridge.LI_CCAP_RUMBLE |
                MoonBridge.LI_CCAP_TOUCHPAD | MoonBridge.LI_CCAP_ACCEL | MoonBridge.LI_CCAP_GYRO |
                MoonBridge.LI_CCAP_RGB_LED | MoonBridge.LI_CCAP_BATTERY_STATE;
        supportedButtonFlags = DualSenseReport.BUTTONS | (edge ? DualSenseReport.EDGE_BUTTONS : 0);
    }

    private static UsbInterface findHidInterface(UsbDevice device) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface iface = device.getInterface(i);
            if (iface.getInterfaceClass() != UsbConstants.USB_CLASS_HID) {
                continue;
            }
            boolean input = false, output = false;
            for (int j = 0; j < iface.getEndpointCount(); j++) {
                UsbEndpoint endpoint = iface.getEndpoint(j);
                if (endpoint.getType() == UsbConstants.USB_ENDPOINT_XFER_INT) {
                    input |= endpoint.getDirection() == UsbConstants.USB_DIR_IN &&
                            endpoint.getMaxPacketSize() >= DualSenseReport.INPUT_SIZE;
                    output |= endpoint.getDirection() == UsbConstants.USB_DIR_OUT;
                }
            }
            if (input && output) {
                return iface;
            }
        }
        return null;
    }

    public static boolean canClaimDevice(UsbDevice device) {
        return device.getVendorId() == SONY &&
                (device.getProductId() == DUALSENSE || device.getProductId() == DUALSENSE_EDGE) &&
                findHidInterface(device) != null;
    }

    private int readFeature(int reportId, byte[] data) {
        return connection.controlTransfer(0xA1, 0x01, 0x0300 | reportId,
                hidInterface.getId(), data, data.length, 1000);
    }

    @Override
    public synchronized boolean start() {
        if (stopped) {
            return false;
        }
        UsbInterface iface = findHidInterface(device);
        // Forcing the claim detaches the kernel's driver, so Android's InputDevice goes away
        if (iface == null || !connection.claimInterface(iface, true)) {
            LimeLog.warning("DualSense USB HID interface could not be claimed");
            return false;
        }
        hidInterface = iface;
        for (int i = 0; i < iface.getEndpointCount(); i++) {
            UsbEndpoint endpoint = iface.getEndpoint(i);
            if (endpoint.getType() == UsbConstants.USB_ENDPOINT_XFER_INT) {
                if (endpoint.getDirection() == UsbConstants.USB_DIR_IN) {
                    inEndpoint = endpoint;
                }
                else {
                    outEndpoint = endpoint;
                }
            }
        }

        byte[] feature = new byte[41];
        calibration.parse(feature, readFeature(0x05, feature));
        feature = new byte[64];
        int size = readFeature(0x20, feature);
        int firmware = size >= 46 && feature[0] == 0x20 ?
                (feature[44] & 0xFF) | ((feature[45] & 0xFF) << 8) : 0;
        output = new DualSenseReport.Output(edge || firmware >= 0x0224);

        byte[] report = new byte[DualSenseReport.OUTPUT_SIZE];
        output.reset(report);
        if (!writeOutput(report)) {
            connection.releaseInterface(hidInterface);
            hidInterface = null;
            return false;
        }
        LimeLog.info("DualSense USB driver ready: firmware 0x" + Integer.toHexString(firmware) +
                (edge ? ", Edge" : ""));
        if (stopped) {
            // stop() came during the feature reads; its release frees the interface
            return false;
        }

        outputThread = new Thread(() -> runOutput(report), "DualSense USB output");
        outputThread.start();
        inputThread = new Thread(this::runInput, "DualSense USB input");
        inputThread.start();
        return true;
    }

    // Rumble, the light bar and trigger effects go out here, so a slow write never holds the input
    // thread or the caller (the control stream's callback thread).
    private void runOutput(byte[] report) {
        try {
            while (slots.awaitNext(output, report)) {
                writeOutput(report);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void runInput() {
        // Same as a controller read through Android's input stack
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
        try {
            // Give Android's detached InputDevice time to release its controller number first
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            return;
        }
        if (stopped) {
            return;
        }
        notifyDeviceAdded();

        final int id = getControllerId();
        final DualSenseReport.TouchSink touchSink = (eventType, pointerId, x, y, pressure) ->
                listener.reportControllerTouch(id, eventType, pointerId, x, y, pressure);
        DualSenseReport.Input input = new DualSenseReport.Input();
        DualSenseReport.Input previous = new DualSenseReport.Input();
        byte[] data = new byte[DualSenseReport.INPUT_SIZE];
        boolean batteryReported = false;
        long accelInterval = 0, gyroInterval = 0, lastAccelNs = 0, lastGyroNs = 0;

        while (!stopped) {
            long before = SystemClock.uptimeMillis();
            int size = connection.bulkTransfer(inEndpoint, data, data.length, READ_TIMEOUT_MS);
            if (size <= 0) {
                // A fast failure means the pad is gone; an expired read is retried
                if (SystemClock.uptimeMillis() - before < READ_TIMEOUT_MS / 2) {
                    LimeLog.warning("DualSense USB read failed");
                    break;
                }
                continue;
            }
            if (stopped) {
                break;
            }
            if (!input.parse(data, size, edge)) {
                continue;
            }
            calibration.apply(input);

            // Buttons, sticks and triggers first: nothing else in this report goes before them
            listener.reportControllerState(id, input.buttons,
                    input.leftStickX, input.leftStickY, input.rightStickX, input.rightStickY,
                    input.leftTrigger, input.rightTrigger);
            input.reportTouchChanges(previous, touchSink);

            long now = SystemClock.elapsedRealtimeNanos();
            long wantAccel = accelIntervalNs, wantGyro = gyroIntervalNs;
            if (wantAccel != accelInterval) {
                accelInterval = wantAccel;
                lastAccelNs = 0;
            }
            if (wantGyro != gyroInterval) {
                gyroInterval = wantGyro;
                lastGyroNs = 0;
            }
            if (accelInterval != 0 && now - lastAccelNs >= accelInterval) {
                listener.reportControllerMotion(id, MoonBridge.LI_MOTION_TYPE_ACCEL,
                        input.accel[0], input.accel[1], input.accel[2]);
                lastAccelNs = advanceMotionTimestamp(lastAccelNs, now, accelInterval);
            }
            if (gyroInterval != 0 && now - lastGyroNs >= gyroInterval) {
                listener.reportControllerMotion(id, MoonBridge.LI_MOTION_TYPE_GYRO,
                        input.gyro[0], input.gyro[1], input.gyro[2]);
                lastGyroNs = advanceMotionTimestamp(lastGyroNs, now, gyroInterval);
            }

            if (!batteryReported || input.batteryState != previous.batteryState ||
                    input.batteryPercentage != previous.batteryPercentage) {
                listener.reportControllerBattery(id, input.batteryState, input.batteryPercentage);
                batteryReported = true;
            }

            DualSenseReport.Input swap = previous;
            previous = input;
            input = swap;
        }
        stop();
    }

    /** The next motion deadline on the {@code interval} grid, so reports keep their rate. */
    static long advanceMotionTimestamp(long previous, long now, long interval) {
        return previous == 0 ? now : now - (now - previous) % interval;
    }

    private boolean writeOutput(byte[] report) {
        int size = connection.bulkTransfer(outEndpoint, report, report.length, WRITE_TIMEOUT_MS);
        if (size != report.length) {
            LimeLog.warning("DualSense USB output transfer failed: " + size);
            return false;
        }
        return true;
    }

    @Override
    public void stop() {
        // Not under this object's monitor: start() holds it through two feature reads of up to a
        // second each
        synchronized (stopLock) {
            if (stopped) {
                return;
            }
            stopped = true;
        }
        slots.stop();
        // Releasing waits for a read in progress (at most READ_TIMEOUT_MS), so never on the
        // caller's thread, which may be the UI thread or the input thread itself.
        Thread releaser = new Thread(this::release, "DualSense USB release");
        releaser.start();
    }

    private void release() {
        Thread current = Thread.currentThread();
        for (Thread worker : new Thread[] {inputThread, outputThread}) {
            if (worker != null && worker != current) {
                worker.interrupt();
                try {
                    worker.join(READ_TIMEOUT_MS + 500);
                } catch (InterruptedException e) {
                    current.interrupt();
                }
            }
        }
        synchronized (this) {
            if (released) {
                return;
            }
            released = true;
            if (hidInterface != null) {
                if (output != null) {
                    // Free the triggers and stop the motors before Android takes the pad back
                    byte[] report = new byte[DualSenseReport.OUTPUT_SIZE];
                    output.reset(report);
                    writeOutput(report);
                }
                connection.releaseInterface(hidInterface);
                hidInterface = null;
            }
            connection.close();
        }
        notifyDeviceRemoved();
    }

    @Override
    public void rumble(short lowFreqMotor, short highFreqMotor) {
        slots.offerRumble(lowFreqMotor, highFreqMotor);
    }

    @Override
    public void rumbleTriggers(short leftTrigger, short rightTrigger) {
        // A DualSense has no trigger motors; its triggers take the effects of 0x5503 instead
    }

    @Override
    public void setAdaptiveTriggers(byte eventFlags, byte typeLeft, byte typeRight, byte[] left, byte[] right) {
        slots.offerTriggers(eventFlags, typeLeft, typeRight, left, right);
    }

    @Override
    public void setLed(byte r, byte g, byte b) {
        slots.offerLed(r, g, b);
    }

    @Override
    public void setPlayerNumber(int playerNumber) {
        slots.offerPlayer(playerNumber);
    }

    @Override
    public void setMotionEventState(byte motionType, short reportRateHz) {
        long interval = reportRateHz == 0 ? 0 : 1_000_000_000L / (reportRateHz & 0xFFFF);
        if (motionType == MoonBridge.LI_MOTION_TYPE_ACCEL) {
            accelIntervalNs = interval;
        }
        else if (motionType == MoonBridge.LI_MOTION_TYPE_GYRO) {
            gyroIntervalNs = interval;
        }
    }
}
