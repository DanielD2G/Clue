package com.clue.audio;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.preference.Preference;
import android.preference.TwoStatePreference;

import com.limelight.R;

/**
 * Asks for RECORD_AUDIO when, and only when, the user turns the microphone setting on. Until
 * Android grants it the switch stays off; a grant turns it on. Nothing else in Clue asks for it.
 */
public final class MicrophonePermission {
    /** The permission request code StreamSettings routes back here. */
    public static final int REQUEST_CODE = 0x4D1C;

    // The activity whose request Android has not answered yet (UI thread). A second A on the switch
    // while the system dialog came up asked again; Android answers an overlapping request as
    // cancelled, which read as a denial. Weak, so a page closed before the answer is not kept alive or left waiting.
    private static java.lang.ref.WeakReference<Activity> asking;

    private MicrophonePermission() {
    }

    /** The setting's change listener: turning it on without the permission asks for it instead. */
    public static Preference.OnPreferenceChangeListener listener(final Activity activity) {
        return (preference, value) -> {
            boolean turningOn = Boolean.TRUE.equals(value);
            boolean permitted = Microphone.permitted(activity);
            if (MicrophonePolicy.settingChangeAllowed(turningOn, permitted)) {
                return true;
            }
            if (asking == null || asking.get() != activity) {
                asking = new java.lang.ref.WeakReference<>(activity);
                activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_CODE);
            }
            return false;
        };
    }

    /**
     * From the activity's onRequestPermissionsResult. Turns the setting on when Android granted
     * the permission, and says why it stays off otherwise. Returns whether the request was ours.
     *
     * @param setting the microphone preference, or null when the tree is gone
     * @param refresh redraws the settings page
     */
    public static boolean onResult(Activity activity, int requestCode, int[] grantResults,
                                   Preference setting, Runnable refresh) {
        if (requestCode != REQUEST_CODE) {
            return false;
        }
        asking = null;
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted && setting instanceof TwoStatePreference) {
            ((TwoStatePreference) setting).setChecked(true);
            if (refresh != null) {
                refresh.run();
            }
        } else if (!granted) {
            com.clue.ui.ClueToast.show(activity, activity.getString(R.string.clue_settings_microphone_denied));
        }
        return true;
    }
}
