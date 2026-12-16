package com.limelight.binding.input.driver;

public interface UsbDriverListener {
    void reportControllerState(int controllerId, int buttonFlags,
                               float leftStickX, float leftStickY,
                               float rightStickX, float rightStickY,
                               float leftTrigger, float rightTrigger);

    // CLUE: touchpad, motion and battery of a USB driver's pad (com.clue.input.dualsense).
    // Called on the driver's input thread, like reportControllerState.
    default void reportControllerTouch(int controllerId, byte eventType, int pointerId,
                                       float x, float y, float pressure) {}
    default void reportControllerMotion(int controllerId, byte motionType, float x, float y, float z) {}
    default void reportControllerBattery(int controllerId, byte batteryState, byte batteryPercentage) {}

    void deviceRemoved(AbstractController controller);
    void deviceAdded(AbstractController controller);
}
