package com.limelight.preferences;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.MediaCodecInfo;
import android.os.Build;
import android.os.Bundle;
import android.app.Activity;
import android.os.Vibrator;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceManager;
import android.preference.PreferenceScreen;
import android.util.DisplayMetrics;
import android.util.Range;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.ListView;

import com.limelight.LimeLog;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.utils.UiHelper;
import com.clue.launcher.ClueScreen;

import java.util.Arrays;

public class StreamSettings extends Activity {
    private PreferenceConfiguration previousPrefs;
    private int previousDisplayPixelCount;

    // HACK for Android 9
    static DisplayCutout displayCutoutP;

    // CLUE: the redesigned page (com.clue.settings.ClueSettingsPage) draws every row; the fragment only
    // builds the preference tree it reads from and writes to, so the display-dependent lists, codec
    // and HDR checks, change listeners and dependencies all stay in SettingsFragment below.
    private com.clue.settings.ClueSettingsPage page;
    private SettingsFragment fragment;
    private Object backCallback;

    /**
     * CLUE: the launcher contract. Settings finishes with RESULT_OK and this extra set to the tab
     * the launcher should show, {@code com.clue.launcher.TopBar.HOME} or {@code TopBar.LIBRARY} (Home or
     * Library chosen in the top bar, LB, or B from the section list).
     */
    public static final String EXTRA_TAB = "com.clue.EXTRA_TAB";
    /** CLUE: optional, true when the Settings tab itself was chosen, so focus starts on that tab. */
    public static final String EXTRA_FOCUS_TAB = "com.clue.EXTRA_FOCUS_TAB";

    void reloadSettings() {
        Display.Mode mode = getWindowManager().getDefaultDisplay().getMode();
        previousDisplayPixelCount = mode.getPhysicalWidth() * mode.getPhysicalHeight();
        fragment = new SettingsFragment();
        getFragmentManager().beginTransaction().replace(
                R.id.stream_settings, fragment
        ).commitAllowingStateLoss();
        // CLUE: build the tree now, so the page can show it in its first frame
        getFragmentManager().executePendingTransactions();
        page.build();
    }

    // CLUE: the top bar finishes its pill's glide and the page fades in rising over the launcher
    @Override
    protected void onResume() {
        super.onResume();
        page.onResume();
    }

    // CLUE: the Controller section's gyro strip lets its sensors go
    @Override
    protected void onPause() {
        page.onPause();
        super.onPause();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        previousPrefs = PreferenceConfiguration.readPreferences(this);

        UiHelper.setLocale(this);

        setContentView(R.layout.activity_stream_settings);
        com.clue.ui.FocusRoom.install(findViewById(android.R.id.content)); // CLUE: focus rings are never cut by a container

        UiHelper.notifyNewRootView(this);

        // CLUE: the redesign's Settings tab under the shared top bar
        page = new com.clue.settings.ClueSettingsPage(this, findViewById(R.id.clue_settings_root), new com.clue.settings.ClueSettingsPage.Host() {
            @Override
            public Preference find(String key) {
                return fragment != null ? fragment.findPreference(key) : null;
            }

            @Override
            public void leave(int tab) {
                leaveTo(tab);
            }
        });
        // CLUE: recreated (a language change on Android 13+): back to the same section and row
        page.restoreState(savedInstanceState);
        // Android 9 needs the cutout from onAttachedToWindow() before it can build the lists
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.P) {
            reloadSettings();
            page.focusStart(getIntent().getBooleanExtra(EXTRA_FOCUS_TAB, false));
        }
        ClueScreen.applyImmersive(this);

        // CLUE: Back (gesture or key) with predictive back on: the same as B
        if (Build.VERSION.SDK_INT >= 33) {
            android.window.OnBackInvokedCallback callback = () -> page.back();
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            backCallback = callback;
        }
    }

    // CLUE: the section and row to come back to when Android recreates the screen
    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        page.saveState(outState);
    }

    // CLUE: the microphone permission asked for by the microphone setting
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (!com.clue.audio.MicrophonePermission.onResult(this, requestCode, grantResults,
                fragment != null ? fragment.findPreference(PreferenceConfiguration.MICROPHONE_PREF_STRING) : null,
                page::refresh)) {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
        super.onDestroy();
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();

        // We have to use this hack on Android 9 because we don't have Display.getCutout()
        // which was added in Android 10.
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P) {
            // Insets can be null when the activity is recreated on screen rotation
            // https://stackoverflow.com/questions/61241255/windowinsets-getdisplaycutout-is-null-everywhere-except-within-onattachedtowindo
            WindowInsets insets = getWindow().getDecorView().getRootWindowInsets();
            if (insets != null) {
                displayCutoutP = insets.getDisplayCutout();
            }

            reloadSettings();
            page.focusStart(getIntent().getBooleanExtra(EXTRA_FOCUS_TAB, false));
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        Display.Mode mode = getWindowManager().getDefaultDisplay().getMode();

        // If the display's physical pixel count has changed, we consider that it's a new display
        // and we should reload our settings (which include display-dependent values).
        //
        // NB: We aren't using displayId here because that stays the same (DEFAULT_DISPLAY) when
        // switching between screens on a foldable device.
        if (mode.getPhysicalWidth() * mode.getPhysicalHeight() != previousDisplayPixelCount) {
            reloadSettings();
        }
    }

    @Override
    // NOTE: This will NOT be called on Android 13+ with android:enableOnBackInvokedCallback="true"
    public void onBackPressed() {
        // CLUE: from the rows back to the section list, from the list to Home
        page.back();
    }

    // CLUE: Home or Library from the top bar: the launcher shows that tab (EXTRA_TAB)
    private void leaveTo(int tab) {
        Intent data = new Intent();
        data.putExtra(EXTRA_TAB, tab);
        setResult(RESULT_OK, data);
        finish();

        // Language changes are handled via configuration changes in Android 13+,
        // so manual activity relaunching is no longer required.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            PreferenceConfiguration newPrefs = PreferenceConfiguration.readPreferences(this);
            if (!newPrefs.language.equals(previousPrefs.language)) {
                // Restart the PC view to apply UI changes
                Intent intent = new Intent(this, PcView.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent, null);
            }
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // CLUE: LB/RB, B, sliders and open step-outs first
        if (page.dispatchKey(event)) {
            return true;
        }
        // A selects, as the D-pad centre does (the key's fallback is not there on every device)
        if (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_A) {
            return super.dispatchKeyEvent(new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(),
                    KeyEvent.KEYCODE_DPAD_CENTER, event.getRepeatCount(), event.getMetaState(), event.getDeviceId(),
                    event.getScanCode(), event.getFlags(), event.getSource()));
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        // CLUE: the live controller and a recording shortcut editor read the pad's sticks and hat
        if (page.dispatchMotion(event)) {
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // CLUE: full-screen like the launcher
        if (hasFocus) {
            ClueScreen.applyImmersive(this);
        }
        page.onWindowFocusChanged(hasFocus); // CLUE: A works again once a row's screen is gone
    }

    public static class SettingsFragment extends PreferenceFragment {
        private int nativeResolutionStartIndex = Integer.MAX_VALUE;
        private boolean nativeFramerateShown = false;

        private void setValue(String preferenceKey, String value) {
            ListPreference pref = (ListPreference) findPreference(preferenceKey);

            pref.setValue(value);
        }

        private void appendPreferenceEntry(ListPreference pref, String newEntryName, String newEntryValue) {
            CharSequence[] newEntries = Arrays.copyOf(pref.getEntries(), pref.getEntries().length + 1);
            CharSequence[] newValues = Arrays.copyOf(pref.getEntryValues(), pref.getEntryValues().length + 1);

            // Add the new option
            newEntries[newEntries.length - 1] = newEntryName;
            newValues[newValues.length - 1] = newEntryValue;

            pref.setEntries(newEntries);
            pref.setEntryValues(newValues);
        }

        private void addNativeResolutionEntry(int nativeWidth, int nativeHeight, boolean insetsRemoved, boolean portrait) {
            ListPreference pref = (ListPreference) findPreference(PreferenceConfiguration.RESOLUTION_PREF_STRING);

            String newName;

            if (insetsRemoved) {
                newName = getResources().getString(R.string.resolution_prefix_native_fullscreen);
            }
            else {
                newName = getResources().getString(R.string.resolution_prefix_native);
            }

            if (PreferenceConfiguration.isSquarishScreen(nativeWidth, nativeHeight)) {
                if (portrait) {
                    newName += " " + getResources().getString(R.string.resolution_prefix_native_portrait);
                }
                else {
                    newName += " " + getResources().getString(R.string.resolution_prefix_native_landscape);
                }
            }

            newName += " ("+nativeWidth+"x"+nativeHeight+")";

            String newValue = nativeWidth+"x"+nativeHeight;

            // Check if the native resolution is already present
            for (CharSequence value : pref.getEntryValues()) {
                if (newValue.equals(value.toString())) {
                    // It is present in the default list, so don't add it again
                    return;
                }
            }

            if (pref.getEntryValues().length < nativeResolutionStartIndex) {
                nativeResolutionStartIndex = pref.getEntryValues().length;
            }
            appendPreferenceEntry(pref, newName, newValue);
        }

        private void addNativeResolutionEntries(int nativeWidth, int nativeHeight, boolean insetsRemoved) {
            // CLUE: no portrait native entry on square-ish screens; Clue is landscape-only.
            addNativeResolutionEntry(nativeWidth, nativeHeight, insetsRemoved, false);
        }

        private void addNativeFrameRateEntry(float framerate) {
            int frameRateRounded = Math.round(framerate);
            if (frameRateRounded == 0) {
                return;
            }

            ListPreference pref = (ListPreference) findPreference(PreferenceConfiguration.FPS_PREF_STRING);
            String fpsValue = Integer.toString(frameRateRounded);
            String fpsName = getResources().getString(R.string.resolution_prefix_native) +
                    " (" + fpsValue + " " + getResources().getString(R.string.fps_suffix_fps) + ")";

            // Check if the native frame rate is already present
            for (CharSequence value : pref.getEntryValues()) {
                if (fpsValue.equals(value.toString())) {
                    // It is present in the default list, so don't add it again
                    nativeFramerateShown = false;
                    return;
                }
            }

            appendPreferenceEntry(pref, fpsName, fpsValue);
            nativeFramerateShown = true;
        }

        // CLUE: turns off the Dolby Vision and HLG rows this device cannot use, with the reason in
        // the preference's extras, which the Settings screen shows in place of the description
        private void clueMarkHdrFormatRows(Display.HdrCapabilities hdrCaps) {
            int displayMask = com.clue.hdr.HdrFormats.displayMask(hdrCaps != null ? hdrCaps.getSupportedHdrTypes() : null);
            MediaCodecInfo hevc = MediaCodecHelper.findProbableSafeDecoder("video/hevc",
                    MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10);
            boolean hevcMain10 = false;
            if (hevc != null) {
                for (MediaCodecInfo.CodecProfileLevel pl : hevc.getCapabilitiesForType("video/hevc").profileLevels) {
                    if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10) {
                        hevcMain10 = true;
                        break;
                    }
                }
            }
            // Asked only for a screen that shows Dolby Vision
            boolean dvDecoder = (displayMask & com.clue.hdr.HdrFormats.DISPLAY_DOLBY_VISION) != 0 &&
                    com.clue.hdr.DolbyVisionDecoder.find() != null;
            clueMarkUnavailable(PreferenceConfiguration.DOLBY_VISION_PREF_STRING,
                    com.clue.hdr.HdrSettings.dolbyVisionUnavailable(displayMask, dvDecoder, hevcMain10));
            clueMarkUnavailable(PreferenceConfiguration.HLG_PREF_STRING,
                    com.clue.hdr.HdrSettings.hlgUnavailable(displayMask, hevcMain10));
        }

        // CLUE: the native resolution and frame rate warnings are the Settings page's Clue dialog
        // (OK, and the dialog's legend while it is up); the stock one had an unrelated Help button
        private void clueWarn(int title, int text) {
            if (getActivity() instanceof StreamSettings) {
                ((StreamSettings) getActivity()).page.info(getString(title), getString(text));
            }
        }

        private void clueMarkUnavailable(String key, int reason) {
            Preference pref = findPreference(key);
            if (pref == null || reason == 0) {
                return;
            }
            pref.setEnabled(false);
            pref.getExtras().putString(com.clue.settings.ClueSettingsPage.EXTRA_UNAVAILABLE, getString(reason));
        }

        private void removeValue(String preferenceKey, String value, Runnable onMatched) {
            int matchingCount = 0;

            ListPreference pref = (ListPreference) findPreference(preferenceKey);

            // Count the number of matching entries we'll be removing
            for (CharSequence seq : pref.getEntryValues()) {
                if (seq.toString().equalsIgnoreCase(value)) {
                    matchingCount++;
                }
            }

            // Create the new arrays
            CharSequence[] entries = new CharSequence[pref.getEntries().length-matchingCount];
            CharSequence[] entryValues = new CharSequence[pref.getEntryValues().length-matchingCount];
            int outIndex = 0;
            for (int i = 0; i < pref.getEntryValues().length; i++) {
                if (pref.getEntryValues()[i].toString().equalsIgnoreCase(value)) {
                    // Skip matching values
                    continue;
                }

                entries[outIndex] = pref.getEntries()[i];
                entryValues[outIndex] = pref.getEntryValues()[i];
                outIndex++;
            }

            if (pref.getValue().equalsIgnoreCase(value)) {
                onMatched.run();
            }

            // Update the preference with the new list
            pref.setEntries(entries);
            pref.setEntryValues(entryValues);
        }

        private void resetBitrateToDefault(SharedPreferences prefs, String res, String fps) {
            if (res == null) {
                res = prefs.getString(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.DEFAULT_RESOLUTION);
            }
            if (fps == null) {
                fps = prefs.getString(PreferenceConfiguration.FPS_PREF_STRING, PreferenceConfiguration.DEFAULT_FPS);
            }

            prefs.edit()
                    .putInt(PreferenceConfiguration.BITRATE_PREF_STRING,
                            PreferenceConfiguration.getDefaultBitrate(res, fps))
                    .apply();
        }

        @Override
        public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
            // CLUE: the page draws the rows (com.clue.settings.ClueSettingsPage). PreferenceFragment
            // still wants a list to bind its tree to; it stays hidden, so no row is ever inflated.
            FrameLayout view = new FrameLayout(getActivity());
            ListView list = new ListView(getActivity());
            list.setId(android.R.id.list);
            list.setVisibility(View.GONE);
            view.addView(list, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return view;
        }

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);

            addPreferencesFromResource(R.xml.preferences);
            PreferenceScreen screen = getPreferenceScreen();

            // CLUE: turning the microphone on asks for Android's permission first
            Preference microphone = findPreference(PreferenceConfiguration.MICROPHONE_PREF_STRING);
            if (microphone != null) {
                microphone.setOnPreferenceChangeListener(com.clue.audio.MicrophonePermission.listener(getActivity()));
            }

            // CLUE: "About Clue" shows the version this APK was built as (clueVersion)
            Preference about = findPreference("clue_about");
            if (about != null) {
                about.setSummary(getString(R.string.clue_about_summary, com.limelight.BuildConfig.VERSION_NAME));
            }

            // hide on-screen controls category on non touch screen devices
            if (!getActivity().getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_onscreen_controls");
                screen.removePreference(category);
            }

            // CLUE: upstream hid remote desktop mouse mode before Android 8 and on NVIDIA SHIELD
            // devices. Clue needs Android 8 and doesn't target SHIELD, so it is always shown.

            // Hide gamepad motion sensor option when running on OSes before Android 12.
            // Support for motion, LED, battery, and other extensions were introduced in S.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_gamepad_settings");
                category.removePreference(findPreference("checkbox_gamepad_motion_sensors"));
            }

            // Hide gamepad motion sensor fallback option if the device has no gyro or accelerometer
            if (!getActivity().getPackageManager().hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER) &&
                    !getActivity().getPackageManager().hasSystemFeature(PackageManager.FEATURE_SENSOR_GYROSCOPE)) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_gamepad_settings");
                category.removePreference(findPreference("checkbox_gamepad_motion_fallback"));
            }

            // Hide USB driver options on devices without USB host support
            if (!getActivity().getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST)) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_gamepad_settings");
                category.removePreference(findPreference("checkbox_usb_bind_all"));
                category.removePreference(findPreference("checkbox_usb_driver"));
                category.removePreference(findPreference(com.clue.input.dualsense.DualSenseUsb.PREF)); // CLUE
            }

            // Remove PiP mode on devices where the feature is not available (some low RAM devices),
            // and on Fire OS where it violates the Amazon App Store guidelines for some reason.
            if (!getActivity().getPackageManager().hasSystemFeature("android.software.picture_in_picture") ||
                    getActivity().getPackageManager().hasSystemFeature("com.amazon.software.fireos")) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_ui_settings");
                category.removePreference(findPreference("checkbox_enable_pip"));
            }

            PreferenceCategory category_gamepad_settings =
                    (PreferenceCategory) findPreference("category_gamepad_settings");
            // Remove the vibration options if the device can't vibrate
            if (!((Vibrator)getActivity().getSystemService(Context.VIBRATOR_SERVICE)).hasVibrator()) {
                category_gamepad_settings.removePreference(findPreference("checkbox_vibrate_fallback"));
                category_gamepad_settings.removePreference(findPreference("seekbar_vibrate_fallback_strength"));
                // The entire OSC category may have already been removed by the touchscreen check above
                PreferenceCategory category = (PreferenceCategory) findPreference("category_onscreen_controls");
                if (category != null) {
                    category.removePreference(findPreference("checkbox_vibrate_osc"));
                }
            }
            else if (!((Vibrator)getActivity().getSystemService(Context.VIBRATOR_SERVICE)).hasAmplitudeControl()) {
                // Remove the vibration strength selector of the device doesn't have amplitude control
                category_gamepad_settings.removePreference(findPreference("seekbar_vibrate_fallback_strength"));
            }

            Display display = getActivity().getWindowManager().getDefaultDisplay();
            float maxSupportedFps = display.getRefreshRate();

            // Hide non-supported resolution/FPS combinations
            int maxSupportedResW = 0;

            // Add a native resolution with any insets included for users that don't want content
            // behind the notch of their display
            boolean hasInsets = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                DisplayCutout cutout;

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Use the much nicer Display.getCutout() API on Android 10+
                    cutout = display.getCutout();
                }
                else {
                    // Android 9 only
                    cutout = displayCutoutP;
                }

                if (cutout != null) {
                    int widthInsets = cutout.getSafeInsetLeft() + cutout.getSafeInsetRight();
                    int heightInsets = cutout.getSafeInsetBottom() + cutout.getSafeInsetTop();

                    if (widthInsets != 0 || heightInsets != 0) {
                        DisplayMetrics metrics = new DisplayMetrics();
                        display.getRealMetrics(metrics);

                        int width = Math.max(metrics.widthPixels - widthInsets, metrics.heightPixels - heightInsets);
                        int height = Math.min(metrics.widthPixels - widthInsets, metrics.heightPixels - heightInsets);

                        addNativeResolutionEntries(width, height, false);
                        hasInsets = true;
                    }
                }
            }

            // Always allow resolutions that are smaller or equal to the active
            // display resolution because decoders can report total non-sense to us.
            // For example, a p201 device reports:
            // AVC Decoder: OMX.amlogic.avc.decoder.awesome
            // HEVC Decoder: OMX.amlogic.hevc.decoder.awesome
            // AVC supported width range: 64 - 384
            // HEVC supported width range: 64 - 544
            for (Display.Mode candidate : display.getSupportedModes()) {
                // Some devices report their dimensions in the portrait orientation
                // where height > width. Normalize these to the conventional width > height
                // arrangement before we process them.

                int width = Math.max(candidate.getPhysicalWidth(), candidate.getPhysicalHeight());
                int height = Math.min(candidate.getPhysicalWidth(), candidate.getPhysicalHeight());

                // CLUE: upstream skipped native resolutions up to 4K on TVs; Clue does not target TVs
                addNativeResolutionEntries(width, height, hasInsets);

                if ((width >= 3840 || height >= 2160) && maxSupportedResW < 3840) {
                    maxSupportedResW = 3840;
                }
                else if ((width >= 2560 || height >= 1440) && maxSupportedResW < 2560) {
                    maxSupportedResW = 2560;
                }
                else if ((width >= 1920 || height >= 1080) && maxSupportedResW < 1920) {
                    maxSupportedResW = 1920;
                }

                if (candidate.getRefreshRate() > maxSupportedFps) {
                    maxSupportedFps = candidate.getRefreshRate();
                }
            }

            // This must be called to do runtime initialization before calling functions that evaluate
            // decoder lists.
            MediaCodecHelper.initialize(getContext(), GlPreferences.readPreferences(getContext()).glRenderer);

            MediaCodecInfo avcDecoder = MediaCodecHelper.findProbableSafeDecoder("video/avc", -1);
            MediaCodecInfo hevcDecoder = MediaCodecHelper.findProbableSafeDecoder("video/hevc", -1);

            if (avcDecoder != null) {
                Range<Integer> avcWidthRange = avcDecoder.getCapabilitiesForType("video/avc").getVideoCapabilities().getSupportedWidths();

                LimeLog.info("AVC supported width range: "+avcWidthRange.getLower()+" - "+avcWidthRange.getUpper());

                // If 720p is not reported as supported, ignore all results from this API
                if (avcWidthRange.contains(1280)) {
                    if (avcWidthRange.contains(3840) && maxSupportedResW < 3840) {
                        maxSupportedResW = 3840;
                    }
                    else if (avcWidthRange.contains(1920) && maxSupportedResW < 1920) {
                        maxSupportedResW = 1920;
                    }
                    else if (maxSupportedResW < 1280) {
                        maxSupportedResW = 1280;
                    }
                }
            }

            if (hevcDecoder != null) {
                Range<Integer> hevcWidthRange = hevcDecoder.getCapabilitiesForType("video/hevc").getVideoCapabilities().getSupportedWidths();

                LimeLog.info("HEVC supported width range: "+hevcWidthRange.getLower()+" - "+hevcWidthRange.getUpper());

                // If 720p is not reported as supported, ignore all results from this API
                if (hevcWidthRange.contains(1280)) {
                    if (hevcWidthRange.contains(3840) && maxSupportedResW < 3840) {
                        maxSupportedResW = 3840;
                    }
                    else if (hevcWidthRange.contains(1920) && maxSupportedResW < 1920) {
                        maxSupportedResW = 1920;
                    }
                    else if (maxSupportedResW < 1280) {
                        maxSupportedResW = 1280;
                    }
                }
            }

            LimeLog.info("Maximum resolution slot: "+maxSupportedResW);

            if (maxSupportedResW != 0) {
                if (maxSupportedResW < 3840) {
                    // 4K is unsupported
                    removeValue(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_4K, new Runnable() {
                        @Override
                        public void run() {
                            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                            setValue(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_1440P);
                            resetBitrateToDefault(prefs, null, null);
                        }
                    });
                }
                if (maxSupportedResW < 2560) {
                    // 1440p is unsupported
                    removeValue(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_1440P, new Runnable() {
                        @Override
                        public void run() {
                            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                            setValue(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_1080P);
                            resetBitrateToDefault(prefs, null, null);
                        }
                    });
                }
                if (maxSupportedResW < 1920) {
                    // 1080p is unsupported
                    removeValue(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_1080P, new Runnable() {
                        @Override
                        public void run() {
                            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                            setValue(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_720P);
                            resetBitrateToDefault(prefs, null, null);
                        }
                    });
                }
                // Never remove 720p
            }

            // CLUE: frame rates above the panel's are always hidden (com.clue.defaults.FrameRateChoices);
            // upstream's "unlock all possible frame rates" option is gone, since Clue already lists
            // 120/144/165 per panel. A hidden selection falls to the next one down.
            for (final com.clue.defaults.FrameRateChoices.Hidden hidden : com.clue.defaults.FrameRateChoices.hidden(maxSupportedFps)) {
                removeValue(PreferenceConfiguration.FPS_PREF_STRING, hidden.value, new Runnable() {
                    @Override
                    public void run() {
                        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                        setValue(PreferenceConfiguration.FPS_PREF_STRING, hidden.fallback);
                        resetBitrateToDefault(prefs, null, null);
                    }
                });
            }
            addNativeFrameRateEntry(maxSupportedFps);

            Display.HdrCapabilities hdrCaps = display.getHdrCapabilities();

            // We must now ensure our display is compatible with HDR10
            boolean foundHdr10 = false;
            if (hdrCaps != null) {
                // getHdrCapabilities() returns null on Lenovo Lenovo Mirage Solo (vega), Android 8.0
                for (int hdrType : hdrCaps.getSupportedHdrTypes()) {
                    if (hdrType == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                        foundHdr10 = true;
                        break;
                    }
                }
            }

            if (!foundHdr10) {
                LimeLog.info("Excluding HDR toggle based on display capabilities");
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_advanced_settings");
                category.removePreference(findPreference("checkbox_enable_hdr"));
            }

            // CLUE: Dolby Vision and HLG stay listed; a row this device cannot use is turned off
            // and says why (com.clue.hdr.HdrSettings)
            clueMarkHdrFormatRows(hdrCaps);
            // CLUE: full chroma stays listed; without a hardware HEVC 4:4:4 decoder it is turned off and
            // says why (com.clue.chroma.FullChroma)
            clueMarkUnavailable(PreferenceConfiguration.YUV444_PREF_STRING,
                    com.clue.chroma.FullChroma.unavailableReason(
                            com.clue.chroma.FullChromaDecoder.find(null) != null));
            // CLUE: ADPF hints stay listed; below Android 12 the row is turned off and says why
            clueMarkUnavailable(com.clue.perf.DecoderHints.PREF,
                    com.clue.perf.DecoderHints.unavailableReason(Build.VERSION.SDK_INT));
            // CLUE: upstream's SHIELD Android TV firmware workaround is gone (tablets only)

            // Add a listener to the FPS and resolution preference
            // so the bitrate can be auto-adjusted
            findPreference(PreferenceConfiguration.RESOLUTION_PREF_STRING).setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
                @Override
                public boolean onPreferenceChange(Preference preference, Object newValue) {
                    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                    String valueStr = (String) newValue;

                    // Detect if this value is the native resolution option
                    CharSequence[] values = ((ListPreference)preference).getEntryValues();
                    boolean isNativeRes = true;
                    for (int i = 0; i < values.length; i++) {
                        // Look for a match prior to the start of the native resolution entries
                        if (valueStr.equals(values[i].toString()) && i < nativeResolutionStartIndex) {
                            isNativeRes = false;
                            break;
                        }
                    }

                    // If this is native resolution, show the warning dialog
                    if (isNativeRes) {
                        clueWarn(R.string.title_native_res_dialog, R.string.text_native_res_dialog); // CLUE
                    }

                    // Write the new bitrate value
                    resetBitrateToDefault(prefs, valueStr, null);

                    // Allow the original preference change to take place
                    return true;
                }
            });
            findPreference(PreferenceConfiguration.FPS_PREF_STRING).setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
                @Override
                public boolean onPreferenceChange(Preference preference, Object newValue) {
                    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                    String valueStr = (String) newValue;

                    // If this is native frame rate, show the warning dialog
                    CharSequence[] values = ((ListPreference)preference).getEntryValues();
                    if (nativeFramerateShown && values[values.length - 1].toString().equals(newValue.toString())) {
                        clueWarn(R.string.title_native_fps_dialog, R.string.text_native_res_dialog); // CLUE
                    }

                    // Write the new bitrate value
                    resetBitrateToDefault(prefs, null, valueStr);

                    // Allow the original preference change to take place
                    return true;
                }
            });

            // CLUE: import custom game menu shortcuts (Artemis)
            Preference importSpecialKeys = findPreference("import_special_button_file");
            if (importSpecialKeys != null) {
                importSpecialKeys.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                    @Override
                    public boolean onPreferenceClick(Preference preference) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("application/json");
                        startActivityForResult(intent, READ_REQUEST_SPECIAL_CODE);
                        return false;
                    }
                });
            }
        }

        // CLUE: from Artemis' StreamSettings
        private static final int READ_REQUEST_SPECIAL_CODE = 1002;

        @Override
        public void onActivityResult(int requestCode, int resultCode, Intent data) {
            super.onActivityResult(requestCode, resultCode, data);
            if (requestCode == READ_REQUEST_SPECIAL_CODE && resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                // CLUE: reads the picked file and stores it for the game menu
                com.clue.menu.CustomShortcuts.importFrom(getActivity(), data.getData());
            }
        }
    }
}
