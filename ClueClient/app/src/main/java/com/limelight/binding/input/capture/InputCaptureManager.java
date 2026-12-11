package com.limelight.binding.input.capture;

import android.app.Activity;

import com.limelight.LimeLog;
import com.limelight.R;

public class InputCaptureManager {
    // CLUE: upstream also had the evdev listener of the removed root flavor, NVIDIA's (SHIELD) mouse
    // capture extension, a pointer-hiding-only fallback for Android 7 and a no-capture fallback.
    // Native pointer capture exists on every Android version this app installs on (minSdk 26),
    // so it is the only provider.
    public static InputCaptureProvider getInputCaptureProvider(Activity activity) {
        LimeLog.info("Using Android O+ native mouse capture");
        return new AndroidNativePointerCaptureProvider(activity, activity.findViewById(R.id.surfaceView));
    }
}
