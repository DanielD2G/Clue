package com.limelight.nvstream;

public interface NvConnectionListener {
    void stageStarting(String stage);
    void stageComplete(String stage);
    void stageFailed(String stage, int portFlags, int errorCode);
    
    void connectionStarted();
    void connectionTerminated(int errorCode);
    void connectionStatusUpdate(int connectionStatus);
    
    void displayMessage(String message);
    void displayTransientMessage(String message);

    void rumble(short controllerNumber, short lowFreqMotor, short highFreqMotor);
    void rumbleTriggers(short controllerNumber, short leftTrigger, short rightTrigger);

    void setHdrMode(boolean enabled, byte[] hdrMetadata);

    void setMotionEventState(short controllerNumber, byte motionType, short reportRateHz);

    void setControllerLED(short controllerNumber, byte r, byte g, byte b);

    // CLUE: the host's adaptive trigger effects for a DualSense (control message 0x5503, which
    // moonlight-common-c parses). Called on the control stream's callback thread; left and right
    // hold 10 bytes each and are reused after the call returns.
    default void setAdaptiveTriggers(short controllerNumber, byte eventFlags, byte typeLeft,
                                     byte typeRight, byte[] left, byte[] right) {}

    // CLUE: a control message the host advertised in a=x-rl-control (see HostCapabilities).
    // Called on the control stream's callback thread; the payload follows the control header.
    default void hostControlMessage(int messageType, byte[] payload) {}
}
