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
import android.os.Handler;
import android.os.Vibrator;
import android.preference.CheckBoxPreference;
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
import android.text.Editable;
import android.text.TextWatcher;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Locale;

import com.limelight.LimeLog;
import com.limelight.AppView;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.utils.Dialog;
import com.limelight.utils.UiHelper;
import com.limelight.ui.ClueScreen;
import com.limelight.ui.LauncherUi;
import com.limelight.utils.HelpLauncher;

import java.lang.reflect.Method;
import java.util.Arrays;

public class StreamSettings extends Activity {
    private PreferenceConfiguration previousPrefs;
    private int previousDisplayPixelCount;

    // HACK for Android 9
    static DisplayCutout displayCutoutP;

    void reloadSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display.Mode mode = getWindowManager().getDefaultDisplay().getMode();
            previousDisplayPixelCount = mode.getPhysicalWidth() * mode.getPhysicalHeight();
        }
        getFragmentManager().beginTransaction().replace(
                R.id.stream_settings, new SettingsFragment()
        ).commitAllowingStateLoss();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        previousPrefs = PreferenceConfiguration.readPreferences(this);

        UiHelper.setLocale(this);

        setContentView(R.layout.activity_stream_settings);

        UiHelper.notifyNewRootView(this);

        // CLUE: DroidDeck header (rail, pill tabs, search)
        setupChrome();
        ClueScreen.applyImmersive(this);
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
        }

        reloadSettings();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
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
    }

    @Override
    // NOTE: This will NOT be called on Android 13+ with android:enableOnBackInvokedCallback="true"
    public void onBackPressed() {
        // CLUE: B first closes the settings search
        if (searchOpen) {
            closeSearch();
            return;
        }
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

    // CLUE: DroidDeck settings chrome. An icon rail on the left (Library, Computers, Settings,
    // more); the "Settings" title with a row of pill tabs, each grouping a few preference
    // categories; and a search button that turns the tab row into a search field filtering
    // every row by title and summary. Tabs and search only filter what the list shows (see
    // GroupedSettingsAdapter), so the preference tree, its listeners and dependencies stay
    // untouched. L1/R1 switch tabs.
    public static final String EXTRA_LAUNCHER_TAB = "com.clue.LAUNCHER_TAB";

    private static final int TAB_VIDEO_AUDIO = 0;
    private static final int TAB_CONTROLLER = 1;
    private static final int TAB_INPUT = 2;
    private static final int TAB_HOST = 3;
    private static final int TAB_INTERFACE = 4;
    private static final int TAB_ADVANCED = 5;
    private static final int TAB_CLUE = 6;
    private static final int[] TAB_LABELS = {
            R.string.clue_set_tab_video_audio, R.string.clue_set_tab_controller,
            R.string.clue_set_tab_input, R.string.clue_set_tab_host,
            R.string.clue_set_tab_interface, R.string.clue_set_tab_advanced,
            R.string.clue_set_tab_clue,
    };

    private final ArrayList<View> tabViews = new ArrayList<>();
    private final ArrayList<Integer> tabNumbers = new ArrayList<>();
    private int currentTab = TAB_VIDEO_AUDIO;
    private String query = "";
    private boolean searchOpen;
    private ListView navList;
    private TextView emptyView;
    private com.clue.ui.GroupedSettingsAdapter groupedAdapter;
    private Object backCallback;

    private HorizontalScrollView tabsScroll;
    private EditText searchField;
    private ImageButton searchButton;

    private final com.clue.ui.GroupedSettingsAdapter.Filter filter = new com.clue.ui.GroupedSettingsAdapter.Filter() {
        @Override
        public boolean showCategory(PreferenceCategory category) {
            return !query.isEmpty() || category == null || tabFor(category) == currentTab;
        }

        @Override
        public boolean showPreference(PreferenceCategory category, Preference preference) {
            return query.isEmpty() || matches(preference.getTitle()) || matches(preference.getSummary());
        }
    };

    private boolean matches(CharSequence text) {
        return text != null && text.toString().toLowerCase(Locale.getDefault()).contains(query);
    }

    private boolean titleIs(CharSequence title, int stringId) {
        return title != null && title.toString().equals(getString(stringId));
    }

    // Which tab a preference category belongs to. Anything unknown lands in Advanced, so every
    // category stays reachable.
    private int tabFor(PreferenceCategory category) {
        String key = category.getKey();
        CharSequence title = category.getTitle();
        if ("category_basic_settings".equals(key) || titleIs(title, R.string.category_audio_settings)) {
            return TAB_VIDEO_AUDIO;
        }
        if ("category_gamepad_settings".equals(key)) {
            return TAB_CONTROLLER;
        }
        if ("category_input_settings".equals(key) || "category_onscreen_controls".equals(key)) {
            return TAB_INPUT;
        }
        if (titleIs(title, R.string.category_host_settings)) {
            return TAB_HOST;
        }
        if ("category_ui_settings".equals(key) || "category_general_settings".equals(key)
                || "category_special_key_layout".equals(key)) {
            return TAB_INTERFACE;
        }
        if ("category_clue_about".equals(key)) {
            return TAB_CLUE;
        }
        return TAB_ADVANCED;
    }

    private void setupChrome() {
        tabsScroll = findViewById(R.id.clue_set_tabs_scroll);
        searchField = findViewById(R.id.clue_set_search_field);
        searchButton = findViewById(R.id.clue_set_search_button);

        View library = findViewById(R.id.clue_set_rail_library);
        View computers = findViewById(R.id.clue_set_rail_computers);
        View settings = findViewById(R.id.clue_set_rail_settings);
        View more = findViewById(R.id.clue_set_rail_more);
        settings.setSelected(true);
        library.setOnClickListener(v -> openLauncherTab(LauncherUi.TAB_LIBRARY));
        computers.setOnClickListener(v -> openLauncherTab(LauncherUi.TAB_COMPUTERS));
        settings.setOnClickListener(v -> {
            if (navList != null) {
                navList.requestFocus();
            }
        });
        more.setOnClickListener(v -> HelpLauncher.launchSetupGuide(this));
        for (View rail : new View[]{library, computers, settings, more}) {
            rail.setNextFocusRightId(android.R.id.list);
        }

        searchButton.setOnClickListener(v -> {
            if (searchOpen) {
                closeSearch();
            }
            else {
                openSearch();
            }
        });
        searchField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                String newQuery = s.toString().trim().toLowerCase(Locale.getDefault());
                if (!newQuery.equals(query)) {
                    query = newQuery;
                    applyFilter();
                }
            }
        });
        searchField.setOnEditorActionListener((v, actionId, event) -> {
            // Search: drop the keyboard and go to the matches
            hideKeyboard();
            if (navList != null && navList.getCount() > 0) {
                navList.requestFocus();
            }
            return true;
        });
    }

    // Library and Computers go back to the launcher tabs, the way its top-bar tabs do
    private void openLauncherTab(int tab) {
        if (tab == LauncherUi.TAB_LIBRARY && libraryIsBelow()) {
            finish();
            return;
        }
        Intent intent = new Intent(this, PcView.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_LAUNCHER_TAB, tab);
        startActivity(intent);
        finish();
    }

    // True when Settings was opened from the Library (AppView) rather than from Computers
    private boolean libraryIsBelow() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return false;
        }
        android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am == null) {
            return false;
        }
        for (android.app.ActivityManager.AppTask task : am.getAppTasks()) {
            android.app.ActivityManager.RecentTaskInfo info;
            try {
                info = task.getTaskInfo();
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (info == null || info.id != getTaskId()) {
                continue;
            }
            boolean libraryRoot = info.baseActivity != null
                    && info.baseActivity.getClassName().equals(AppView.class.getName());
            // PcView -> AppView -> StreamSettings, or AppView (from a shortcut) -> StreamSettings
            return libraryRoot || info.numActivities >= 3;
        }
        return false;
    }

    // Called each time PreferenceFragment binds a new adapter to the list
    void attachAdapter(com.clue.ui.GroupedSettingsAdapter adapter) {
        groupedAdapter = adapter;
        adapter.setFilter(filter);
    }

    void buildTabs(PreferenceScreen screen, final ListView list, TextView empty) {
        navList = list;
        emptyView = empty;
        boolean[] present = new boolean[TAB_LABELS.length];
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference pref = screen.getPreference(i);
            if (pref instanceof PreferenceCategory) {
                present[tabFor((PreferenceCategory) pref)] = true;
            }
        }

        ViewGroup row = findViewById(R.id.clue_set_tabs);
        row.removeAllViews();
        tabViews.clear();
        tabNumbers.clear();
        LayoutInflater inflater = getLayoutInflater();
        for (int t = 0; t < TAB_LABELS.length; t++) {
            if (!present[t]) {
                continue;
            }
            final int tab = t;
            View pill = inflater.inflate(R.layout.clue_set_tab, row, false);
            pill.setId(View.generateViewId());
            ((TextView) pill.findViewById(R.id.clue_set_tab_label)).setText(TAB_LABELS[t]);
            pill.setOnClickListener(v -> selectTab(tab));
            // DroidDeck tabs follow the focus
            pill.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    selectTab(tab);
                }
            });
            pill.setNextFocusDownId(android.R.id.list);
            row.addView(pill);
            tabViews.add(pill);
            tabNumbers.add(t);
        }
        if (!tabNumbers.contains(currentTab) && !tabNumbers.isEmpty()) {
            currentTab = tabNumbers.get(0);
        }
        updateTabViews();
        applyFilter();
        list.requestFocus();
    }

    private void selectTab(int tab) {
        if (tab == currentTab) {
            return;
        }
        currentTab = tab;
        updateTabViews();
        applyFilter();
    }

    private void updateTabViews() {
        View selected = null;
        for (int i = 0; i < tabViews.size(); i++) {
            View pill = tabViews.get(i);
            boolean current = tabNumbers.get(i) == currentTab;
            pill.setSelected(current);
            pill.findViewById(R.id.clue_set_tab_bar).setVisibility(current ? View.VISIBLE : View.INVISIBLE);
            ((TextView) pill.findViewById(R.id.clue_set_tab_label)).setTypeface(
                    android.graphics.Typeface.create("sans-serif-medium", current ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL));
            if (current) {
                selected = pill;
            }
        }
        if (selected != null) {
            final View target = selected;
            for (int id : new int[]{R.id.clue_set_rail_library, R.id.clue_set_rail_computers,
                    R.id.clue_set_rail_settings, R.id.clue_set_rail_more}) {
                findViewById(id).setNextFocusRightId(searchOpen ? android.R.id.list : target.getId());
            }
            tabsScroll.post(() -> {
                int pad = Math.round(24 * getResources().getDisplayMetrics().density);
                int x = tabsScroll.getScrollX();
                if (target.getLeft() - pad < x) {
                    tabsScroll.smoothScrollTo(Math.max(0, target.getLeft() - pad), 0);
                }
                else if (target.getRight() + pad > x + tabsScroll.getWidth()) {
                    tabsScroll.smoothScrollTo(target.getRight() + pad - tabsScroll.getWidth(), 0);
                }
            });
        }
        updateListFocusUp();
    }

    private void updateListFocusUp() {
        if (navList == null) {
            return;
        }
        if (searchOpen) {
            navList.setNextFocusUpId(R.id.clue_set_search_field);
        }
        else {
            int index = tabNumbers.indexOf(currentTab);
            navList.setNextFocusUpId(index >= 0 ? tabViews.get(index).getId() : View.NO_ID);
        }
    }

    private void applyFilter() {
        if (emptyView != null) {
            emptyView.setText(query.isEmpty() ? "" : getString(R.string.clue_set_no_results, query));
        }
        if (groupedAdapter != null) {
            groupedAdapter.refilter();
        }
        if (navList != null) {
            navList.setSelection(0);
        }
    }

    private void openSearch() {
        if (searchOpen) {
            return;
        }
        searchOpen = true;
        tabsScroll.setVisibility(View.GONE);
        searchField.setVisibility(View.VISIBLE);
        searchButton.setImageResource(R.drawable.ic_clue_close);
        searchButton.setContentDescription(getString(R.string.clue_set_close_search));
        updateTabViews();
        searchField.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            android.window.OnBackInvokedCallback callback = this::closeSearch;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            backCallback = callback;
        }
    }

    private void closeSearch() {
        if (!searchOpen) {
            return;
        }
        searchOpen = false;
        hideKeyboard();
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
        searchField.setText(""); // clears the query and refilters
        searchField.setVisibility(View.GONE);
        tabsScroll.setVisibility(View.VISIBLE);
        searchButton.setImageResource(R.drawable.ic_launcher_search);
        searchButton.setContentDescription(getString(R.string.clue_set_search_hint));
        updateTabViews();
        if (getCurrentFocus() == null || getCurrentFocus() == searchField || getCurrentFocus() == searchButton) {
            searchButton.requestFocus();
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // CLUE: shoulder buttons switch settings tabs
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && !tabNumbers.isEmpty()) {
                if (searchOpen) {
                    closeSearch();
                }
                int index = tabNumbers.indexOf(currentTab) + (code == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : -1);
                if (index >= 0 && index < tabNumbers.size()) {
                    boolean focusOnTab = tabViews.contains(getCurrentFocus());
                    selectTab(tabNumbers.get(index));
                    if (focusOnTab) {
                        tabViews.get(index).requestFocus();
                    }
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // CLUE: full-screen like the launcher
        if (hasFocus) {
            ClueScreen.applyImmersive(this);
        }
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
            if (PreferenceConfiguration.isSquarishScreen(nativeWidth, nativeHeight)) {
                addNativeResolutionEntry(nativeHeight, nativeWidth, insetsRemoved, true);
            }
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
            // CLUE: our own list, so every adapter PreferenceFragment binds is wrapped into
            // DroidDeck SettingsGroup cards (one card per category, 1dp dividers between rows)
            // that also filter by the current tab or search. The focus ring is drawn on top of
            // the rows.
            android.widget.FrameLayout view = new android.widget.FrameLayout(getActivity());
            ListView list = new ListView(getActivity()) {
                @Override
                public void setAdapter(ListAdapter adapter) {
                    ListAdapter wrapped = adapter == null || adapter instanceof com.clue.ui.GroupedSettingsAdapter
                            ? adapter : new com.clue.ui.GroupedSettingsAdapter(adapter);
                    if (wrapped instanceof com.clue.ui.GroupedSettingsAdapter && getActivity() instanceof StreamSettings) {
                        ((StreamSettings) getActivity()).attachAdapter((com.clue.ui.GroupedSettingsAdapter) wrapped);
                    }
                    super.setAdapter(wrapped);
                }

                @Override
                public void setOnItemClickListener(final OnItemClickListener listener) {
                    // PreferenceScreen looks rows up in its own adapter: hand it the unfiltered position
                    super.setOnItemClickListener(listener == null ? null : (parent, row, position, id) -> {
                        ListAdapter current = getAdapter();
                        int basePosition = current instanceof com.clue.ui.GroupedSettingsAdapter
                                ? ((com.clue.ui.GroupedSettingsAdapter) current).toBasePosition(position) : position;
                        listener.onItemClick(parent, row, basePosition, id);
                    });
                }
            };
            list.setId(android.R.id.list);
            view.addView(list, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            // Shown when a search matches nothing
            TextView empty = new TextView(getActivity());
            empty.setId(android.R.id.empty);
            empty.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            empty.setTextColor(getResources().getColor(R.color.clue_launcher_text_dim, null));
            empty.setTextSize(16);
            empty.setPadding(0, Math.round(48 * getResources().getDisplayMetrics().density), 0, 0);
            view.addView(empty, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            list.setEmptyView(empty);
            UiHelper.applyStatusBarPadding(view);
            {
                float density = getResources().getDisplayMetrics().density;
                list.setDivider(null);
                list.setDividerHeight(0);
                list.setSelector(R.drawable.clue_pref_selector);
                list.setDrawSelectorOnTop(true);
                list.setPadding(Math.round(24 * density), 0, Math.round(24 * density), Math.round(48 * density));
                list.setClipToPadding(false);
                list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
            }
            return view;
        }

        @Override
        public void onActivityCreated(Bundle savedInstanceState) {
            super.onActivityCreated(savedInstanceState);
            // CLUE: pill tabs, built from the final preference tree
            View view = getView();
            ListView list = view != null ? view.findViewById(android.R.id.list) : null;
            if (list != null && getActivity() instanceof StreamSettings) {
                ((StreamSettings) getActivity()).buildTabs(getPreferenceScreen(), list,
                        (TextView) view.findViewById(android.R.id.empty));
                // PreferenceFragment applies its own divider after onCreateView(); the group
                // backgrounds draw the row dividers themselves
                list.setDivider(null);
                list.setDividerHeight(0);
            }
        }

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);

            addPreferencesFromResource(R.xml.preferences);
            PreferenceScreen screen = getPreferenceScreen();

            // hide on-screen controls category on non touch screen devices
            if (!getActivity().getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_onscreen_controls");
                screen.removePreference(category);
            }

            // Hide remote desktop mouse mode on pre-Oreo (which doesn't have pointer capture)
            // and NVIDIA SHIELD devices (which support raw mouse input in pointer capture mode)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                    getActivity().getPackageManager().hasSystemFeature("com.nvidia.feature.shield")) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_input_settings");
                category.removePreference(findPreference("checkbox_absolute_mouse_mode"));
            }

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
            }

            // Remove PiP mode on devices pre-Oreo, where the feature is not available (some low RAM devices),
            // and on Fire OS where it violates the Amazon App Store guidelines for some reason.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                    !getActivity().getPackageManager().hasSystemFeature("android.software.picture_in_picture") ||
                    getActivity().getPackageManager().hasSystemFeature("com.amazon.software.fireos")) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_ui_settings");
                category.removePreference(findPreference("checkbox_enable_pip"));
            }

            // Fire TV apps are not allowed to use WebViews or browsers, so hide the Help category
            /*if (getActivity().getPackageManager().hasSystemFeature("amazon.hardware.fire_tv")) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_help");
                screen.removePreference(category);
            }*/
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
            else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                    !((Vibrator)getActivity().getSystemService(Context.VIBRATOR_SERVICE)).hasAmplitudeControl() ) {
                // Remove the vibration strength selector of the device doesn't have amplitude control
                category_gamepad_settings.removePreference(findPreference("seekbar_vibrate_fallback_strength"));
            }

            Display display = getActivity().getWindowManager().getDefaultDisplay();
            float maxSupportedFps = display.getRefreshRate();

            // Hide non-supported resolution/FPS combinations
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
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

                    // Some TVs report strange values here, so let's avoid native resolutions on a TV
                    // unless they report greater than 4K resolutions.
                    if (!getActivity().getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
                            (width > 3840 || height > 2160)) {
                        addNativeResolutionEntries(width, height, hasInsets);
                    }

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
            }
            else {
                // We can get the true metrics via the getRealMetrics() function (unlike the lies
                // that getWidth() and getHeight() tell to us).
                DisplayMetrics metrics = new DisplayMetrics();
                display.getRealMetrics(metrics);
                int width = Math.max(metrics.widthPixels, metrics.heightPixels);
                int height = Math.min(metrics.widthPixels, metrics.heightPixels);
                addNativeResolutionEntries(width, height, false);
            }

            if (!PreferenceConfiguration.readPreferences(this.getActivity()).unlockFps) {
                // We give some extra room in case the FPS is rounded down
                // CLUE: same rule for the 165/144 entries; a hidden selection falls to the next one down
                final String fallbackFrom165 = maxSupportedFps >= 142 ? "144" : "120";
                if (maxSupportedFps < 163) {
                    removeValue(PreferenceConfiguration.FPS_PREF_STRING, "165", new Runnable() {
                        @Override
                        public void run() {
                            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                            setValue(PreferenceConfiguration.FPS_PREF_STRING, fallbackFrom165);
                            resetBitrateToDefault(prefs, null, null);
                        }
                    });
                }
                if (maxSupportedFps < 142) {
                    removeValue(PreferenceConfiguration.FPS_PREF_STRING, "144", new Runnable() {
                        @Override
                        public void run() {
                            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                            setValue(PreferenceConfiguration.FPS_PREF_STRING, "120");
                            resetBitrateToDefault(prefs, null, null);
                        }
                    });
                }
                if (maxSupportedFps < 118) {
                    removeValue(PreferenceConfiguration.FPS_PREF_STRING, "120", new Runnable() {
                        @Override
                        public void run() {
                            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                            setValue(PreferenceConfiguration.FPS_PREF_STRING, "90");
                            resetBitrateToDefault(prefs, null, null);
                        }
                    });
                }
                if (maxSupportedFps < 88) {
                    // 1080p is unsupported
                    removeValue(PreferenceConfiguration.FPS_PREF_STRING, "90", new Runnable() {
                        @Override
                        public void run() {
                            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(SettingsFragment.this.getActivity());
                            setValue(PreferenceConfiguration.FPS_PREF_STRING, "60");
                            resetBitrateToDefault(prefs, null, null);
                        }
                    });
                }
                // Never remove 30 FPS or 60 FPS
            }
            addNativeFrameRateEntry(maxSupportedFps);

            // Android L introduces the drop duplicate behavior of releaseOutputBuffer()
            // that the unlock FPS option relies on to not massively increase latency.
            findPreference(PreferenceConfiguration.UNLOCK_FPS_STRING).setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
                @Override
                public boolean onPreferenceChange(Preference preference, Object newValue) {
                    // HACK: We need to let the preference change succeed before reinitializing to ensure
                    // it's reflected in the new layout.
                    final Handler h = new Handler();
                    h.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            // Ensure the activity is still open when this timeout expires
                            StreamSettings settingsActivity = (StreamSettings) SettingsFragment.this.getActivity();
                            if (settingsActivity != null) {
                                settingsActivity.reloadSettings();
                            }
                        }
                    }, 500);

                    // Allow the original preference change to take place
                    return true;
                }
            });

            // Remove HDR preference for devices below Nougat
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                LimeLog.info("Excluding HDR toggle based on OS");
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_advanced_settings");
                category.removePreference(findPreference("checkbox_enable_hdr"));
            }
            else {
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
                else if (PreferenceConfiguration.isShieldAtvFirmwareWithBrokenHdr()) {
                    LimeLog.info("Disabling HDR toggle on old broken SHIELD TV firmware");
                    PreferenceCategory category =
                            (PreferenceCategory) findPreference("category_advanced_settings");
                    CheckBoxPreference hdrPref = (CheckBoxPreference) category.findPreference("checkbox_enable_hdr");
                    hdrPref.setEnabled(false);
                    hdrPref.setChecked(false);
                    hdrPref.setSummary("Update the firmware on your NVIDIA SHIELD Android TV to enable HDR");
                }
            }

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
                        Dialog.displayDialog(getActivity(),
                                getResources().getString(R.string.title_native_res_dialog),
                                getResources().getString(R.string.text_native_res_dialog),
                                false);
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
                        Dialog.displayDialog(getActivity(),
                                getResources().getString(R.string.title_native_fps_dialog),
                                getResources().getString(R.string.text_native_res_dialog),
                                false);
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
                try {
                    android.net.Uri uri = data.getData();
                    String json = com.limelight.utils.FileUriUtils.openUriForRead(getActivity(), uri);
                    if (android.text.TextUtils.isEmpty(json)) {
                        android.widget.Toast.makeText(getActivity(), getString(R.string.pref_empty_file), android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    SharedPreferences.Editor prefEditor = getActivity().getSharedPreferences(com.limelight.GameMenu.PREF_NAME, Activity.MODE_PRIVATE).edit();
                    prefEditor.putString(com.limelight.GameMenu.KEY_NAME, json);
                    prefEditor.apply();
                    android.widget.Toast.makeText(getActivity(), getString(R.string.pref_import_success), android.widget.Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    e.printStackTrace();
                    android.widget.Toast.makeText(getActivity(), getString(R.string.pref_error_occurred) + e.getMessage(), android.widget.Toast.LENGTH_SHORT).show();
                }
            }
        }
    }
}
