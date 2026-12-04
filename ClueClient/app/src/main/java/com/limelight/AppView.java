package com.limelight;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerListener;
import com.limelight.computers.ComputerManagerService;
import com.limelight.grid.AppGridAdapter;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.AdapterFragment;
import com.limelight.ui.AdapterFragmentCallbacks;
import com.limelight.ui.CoverCarousel;
import com.limelight.ui.HostPicker;
import com.limelight.ui.LauncherUi;
import com.limelight.ui.LaunchModes;
import com.limelight.utils.CacheHelper;
import com.limelight.utils.Dialog;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.SpinnerDialog;
import com.limelight.utils.UiHelper;

import android.app.Activity;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.view.ViewGroup;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.view.ContextMenu;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ContextMenu.ContextMenuInfo;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.AdapterView.OnItemClickListener;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.AdapterView.AdapterContextMenuInfo;
import android.widget.Button;

import org.xmlpull.v1.XmlPullParserException;

public class AppView extends Activity { // CLUE: the launcher carousel replaces the AdapterFragment grid
    // CLUE: console-style launcher (Library tab)
    private LauncherUi launcherUi;
    private CoverCarousel carousel;
    private AppGridAdapter appGridAdapter;
    private String uuidString;
    private ShortcutHelper shortcutHelper;

    private ComputerDetails computer;
    private ComputerManagerService.ApplistPoller poller;
    private SpinnerDialog blockingLoadSpinner;
    private String lastRawApplist;
    private int lastRunningAppId;
    private boolean suspendGridUpdates;
    private boolean inForeground;
    private boolean showHiddenApps;
    private HashSet<Integer> hiddenAppIds = new HashSet<>();
    // CLUE: the host's launch modes (null until its app list has them) and the PC's name
    private NvApp desktopMode, secondScreenMode, mirrorMode, xboxMode;
    private boolean modesShown;
    private String computerName;

    private final static int START_OR_RESUME_ID = 1;
    private final static int QUIT_ID = 2;
    private final static int START_WITH_QUIT = 4;
    private final static int VIEW_DETAILS_ID = 5;
    private final static int CREATE_SHORTCUT_ID = 6;
    private final static int HIDE_APP_ID = 7;

    public final static String HIDDEN_APPS_PREF_FILENAME = "HiddenApps";

    public final static String NAME_EXTRA = "Name";
    public final static String UUID_EXTRA = "UUID";
    public final static String NEW_PAIR_EXTRA = "NewPair";
    // CLUE: opened by a fresh app start for the last host, before anyone knew it was awake
    public final static String FROM_LAUNCH_EXTRA = "com.clue.FromLaunch";
    // CLUE: the cached app list (and the first hero) is on screen, so the first frame can be drawn
    private volatile boolean launcherReady;
    // CLUE: the host has answered at least once since this screen opened
    private volatile boolean seenOnline;
    public final static String SHOW_HIDDEN_APPS_EXTRA = "ShowHiddenApps";

    private ComputerManagerService.ComputerManagerBinder managerBinder;
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        public void onServiceConnected(ComponentName className, IBinder binder) {
            final ComputerManagerService.ComputerManagerBinder localBinder =
                    ((ComputerManagerService.ComputerManagerBinder)binder);

            // Wait in a separate thread to avoid stalling the UI
            new Thread() {
                @Override
                public void run() {
                    // Wait for the binder to be ready
                    localBinder.waitForReady();

                    // Get the computer object
                    computer = localBinder.getComputer(uuidString);
                    if (computer == null) {
                        finish();
                        return;
                    }

                    // Add a launcher shortcut for this PC (forced, since this is user interaction)
                    shortcutHelper.createAppViewShortcut(computer, true, getIntent().getBooleanExtra(NEW_PAIR_EXTRA, false));
                    shortcutHelper.reportComputerShortcutUsed(computer);

                    try {
                        appGridAdapter = new AppGridAdapter(AppView.this,
                                PreferenceConfiguration.readPreferences(AppView.this),
                                computer, localBinder.getUniqueId(),
                                showHiddenApps);
                    } catch (Exception e) {
                        e.printStackTrace();
                        finish();
                        return;
                    }

                    appGridAdapter.updateHiddenApps(hiddenAppIds, true);

                    // Now make the binder visible. We must do this after appGridAdapter
                    // is set to prevent us from reaching updateUiWithServerinfo() and
                    // touching the appGridAdapter prior to initialization.
                    managerBinder = localBinder;

                    // Load the app grid with cached data (if possible).
                    // This must be done _before_ startComputerUpdates()
                    // so the initial serverinfo response can update the running
                    // icon.
                    populateAppGridWithCache();

                    // Start updates
                    startComputerUpdates();

                    // CLUE: show the sleep button if this host lets us put the PC to sleep
                    refreshSleepAction();

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isChangingConfigurations()) {
                                return;
                            }

                            // CLUE: feed the launcher carousel instead of the upstream grid fragment
                            carousel.setAdapter(appGridAdapter);
                            focusHome();
                            // The first hero art usually follows within a few frames
                            carousel.postDelayed(() -> launcherReady = true, 250);
                        }
                    });
                }
            }.start();
        }

        public void onServiceDisconnected(ComponentName className) {
            managerBinder = null;
        }
    };

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // If appGridAdapter is initialized, let it know about the configuration change.
        // If not, it will pick it up when it initializes.
        if (appGridAdapter != null) {
            // Update the app grid adapter to create grid items with the correct layout
            appGridAdapter.updateLayoutWithPreferences(this, PreferenceConfiguration.readPreferences(this));

            // CLUE: rebind the launcher carousel with the new loader
            appGridAdapter.notifyDataSetChanged();
        }
    }

    private void startComputerUpdates() {
        // Don't start polling if we're not bound or in the foreground
        if (managerBinder == null || !inForeground) {
            return;
        }

        managerBinder.startPolling(new ComputerManagerListener() {
            @Override
            public void notifyComputerUpdated(final ComputerDetails details) {
                // Do nothing if updates are suspended
                if (suspendGridUpdates) {
                    return;
                }

                // Don't care about other computers
                if (!details.uuid.equalsIgnoreCase(uuidString)) {
                    return;
                }

                if (details.state == ComputerDetails.State.OFFLINE) {
                    // CLUE: opened on a fresh start before the host was checked, and it is asleep:
                    // go to the host picker, which shows it asleep with a one-tap wake
                    if (!seenOnline && getIntent().getBooleanExtra(FROM_LAUNCH_EXTRA, false)) {
                        AppView.this.runOnUiThread(() -> {
                            Intent picker = new Intent(AppView.this, PcView.class);
                            picker.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                            picker.putExtra(PcView.EXTRA_SHOW_HOST_PICKER, uuidString);
                            startActivity(picker);
                            finish();
                            overridePendingTransition(0, 0);
                        });
                        return;
                    }
                    // The PC is unreachable now
                    AppView.this.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            // Display a toast to the user and quit the activity
                            Toast.makeText(AppView.this, getResources().getText(R.string.lost_connection), Toast.LENGTH_SHORT).show();
                            finish();
                        }
                    });

                    return;
                }

                if (details.state == ComputerDetails.State.ONLINE) {
                    seenOnline = true; // CLUE
                }

                // Close immediately if the PC is no longer paired
                if (details.state == ComputerDetails.State.ONLINE && details.pairState != PairingManager.PairState.PAIRED) {
                    AppView.this.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            // Disable shortcuts referencing this PC for now
                            shortcutHelper.disableComputerShortcut(details,
                                    getResources().getString(R.string.scut_not_paired));

                            // Display a toast to the user and quit the activity
                            Toast.makeText(AppView.this, getResources().getText(R.string.scut_not_paired), Toast.LENGTH_SHORT).show();
                            finish();
                        }
                    });

                    return;
                }

                // App list is the same or empty
                if (details.rawAppList == null || details.rawAppList.equals(lastRawApplist)) {

                    // Let's check if the running app ID changed
                    if (details.runningGameId != lastRunningAppId) {
                        // Update the currently running game using the app ID
                        lastRunningAppId = details.runningGameId;
                        updateUiWithServerinfo(details);
                    }

                    return;
                }

                lastRunningAppId = details.runningGameId;
                lastRawApplist = details.rawAppList;

                try {
                    updateUiWithAppList(NvHTTP.getAppListByReader(new StringReader(details.rawAppList)));
                    updateUiWithServerinfo(details);

                    if (blockingLoadSpinner != null) {
                        blockingLoadSpinner.dismiss();
                        blockingLoadSpinner = null;
                    }
                } catch (XmlPullParserException | IOException e) {
                    e.printStackTrace();
                }
            }
        });

        if (poller == null) {
            poller = managerBinder.createAppListPoller(computer);
        }
        poller.start();
    }

    private void stopComputerUpdates() {
        if (poller != null) {
            poller.stop();
        }

        if (managerBinder != null) {
            managerBinder.stopPolling();
        }

        if (appGridAdapter != null) {
            appGridAdapter.cancelQueuedOperations();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Assume we're in the foreground when created to avoid a race
        // between binding to CMS and onResume()
        inForeground = true;

        shortcutHelper = new ShortcutHelper(this);

        UiHelper.setLocale(this);

        setContentView(R.layout.activity_launcher); // CLUE

        // Allow floating expanded PiP overlays while browsing apps
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setShouldDockBigOverlays(false);
        }

        UiHelper.notifyNewRootView(this);

        showHiddenApps = getIntent().getBooleanExtra(SHOW_HIDDEN_APPS_EXTRA, false);
        uuidString = getIntent().getStringExtra(UUID_EXTRA);

        SharedPreferences hiddenAppsPrefs = getSharedPreferences(HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE);
        for (String hiddenAppIdStr : hiddenAppsPrefs.getStringSet(uuidString, new HashSet<String>())) {
            hiddenAppIds.add(Integer.parseInt(hiddenAppIdStr));
        }

        String computerName = getIntent().getStringExtra(NAME_EXTRA);

        setTitle(computerName);
        setupLauncher(computerName); // CLUE
        // CLUE: full screen from the first frame, so the layout never shifts when the bars go; and
        // no first frame until the cached library is in (at most 700 ms), so a start never shows an
        // empty Library that then fills in
        com.limelight.ui.ClueScreen.applyImmersive(this);
        launcherUi.instant = true;
        com.limelight.ui.ClueScreen.holdFirstFrame(this, 700,
                () -> launcherReady, () -> launcherUi.instant = false);

        // CLUE: this is now the last host; the picker top right switches to another one
        HostPicker.setLastHost(this, uuidString);
        HostPicker.setLabel(this, computerName);
        findViewById(R.id.launcher_host).setOnClickListener(v -> showHostPicker());

        // Bind to the computer manager service
        bindService(new Intent(this, ComputerManagerService.class), serviceConnection,
                Service.BIND_AUTO_CREATE);
    }

    private void updateHiddenApps(boolean hideImmediately) {
        HashSet<String> hiddenAppIdStringSet = new HashSet<>();

        for (Integer hiddenAppId : hiddenAppIds) {
            hiddenAppIdStringSet.add(hiddenAppId.toString());
        }

        getSharedPreferences(HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE)
                .edit()
                .putStringSet(uuidString, hiddenAppIdStringSet)
                .apply();

        appGridAdapter.updateHiddenApps(hiddenAppIds, hideImmediately);
    }

    private void populateAppGridWithCache() {
        try {
            // Try to load from cache
            lastRawApplist = CacheHelper.readInputStreamToString(CacheHelper.openCacheFileForInput(getCacheDir(), "applist", uuidString));
            List<NvApp> applist = NvHTTP.getAppListByReader(new StringReader(lastRawApplist));
            updateUiWithAppList(applist);
            LimeLog.info("Loaded applist from cache");
        } catch (IOException | XmlPullParserException e) {
            if (lastRawApplist != null) {
                LimeLog.warning("Saved applist corrupted: "+lastRawApplist);
                e.printStackTrace();
            }
            LimeLog.info("Loading applist from the network");
            // We'll need to load from the network
            loadAppsBlocking();
        }
    }

    private void loadAppsBlocking() {
        blockingLoadSpinner = SpinnerDialog.displayDialog(this, getResources().getString(R.string.applist_refresh_title),
                getResources().getString(R.string.applist_refresh_msg), true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        SpinnerDialog.closeDialogs(this);
        Dialog.closeDialogs();

        if (managerBinder != null) {
            unbindService(serviceConnection);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        com.limelight.ui.ClueRail.onResume(this); // CLUE: the rail finishes its glide; a page opened from it fades in

        // Display a decoder crash notification if we've returned after a crash
        UiHelper.showDecoderCrashDialog(this);

        inForeground = true;
        startComputerUpdates();
        refreshSleepAction(); // CLUE
    }

    @Override
    protected void onPause() {
        super.onPause();

        inForeground = false;
        stopComputerUpdates();
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
        if (menuInfo == null) {
            return; // CLUE: nothing selected in the launcher carousel
        }

        super.onCreateContextMenu(menu, v, menuInfo);

        AdapterContextMenuInfo info = (AdapterContextMenuInfo) menuInfo;
        AppObject selectedApp = (AppObject) appGridAdapter.getItem(info.position);

        menu.setHeaderTitle(selectedApp.app.getAppName());

        if (lastRunningAppId != 0) {
            if (lastRunningAppId == selectedApp.app.getAppId()) {
                menu.add(Menu.NONE, START_OR_RESUME_ID, 1, getResources().getString(R.string.applist_menu_resume));
                menu.add(Menu.NONE, QUIT_ID, 2, getResources().getString(R.string.applist_menu_quit));
            }
            else {
                menu.add(Menu.NONE, START_WITH_QUIT, 1, getResources().getString(R.string.applist_menu_quit_and_start));
            }
        }

        // Only show the hide checkbox if this is not the currently running app or it's already hidden
        if (lastRunningAppId != selectedApp.app.getAppId() || selectedApp.isHidden) {
            MenuItem hideAppItem = menu.add(Menu.NONE, HIDE_APP_ID, 3, getResources().getString(R.string.applist_menu_hide_app));
            hideAppItem.setCheckable(true);
            hideAppItem.setChecked(selectedApp.isHidden);
        }

        menu.add(Menu.NONE, VIEW_DETAILS_ID, 4, getResources().getString(R.string.applist_menu_details));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Only add an option to create shortcut if box art is loaded
            // and when we're in grid-mode (not list-mode).
            ImageView appImageView = info.targetView.findViewById(R.id.grid_image);
            if (appImageView != null) {
                // We have a grid ImageView, so we must be in grid-mode
                BitmapDrawable drawable = (BitmapDrawable)appImageView.getDrawable();
                if (drawable != null && drawable.getBitmap() != null) {
                    // We have a bitmap loaded too
                    menu.add(Menu.NONE, CREATE_SHORTCUT_ID, 5, getResources().getString(R.string.applist_menu_scut));
                }
            }
        }
    }

    @Override
    public void onContextMenuClosed(Menu menu) {
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        AdapterContextMenuInfo info = (AdapterContextMenuInfo) item.getMenuInfo();
        final AppObject app = (AppObject) appGridAdapter.getItem(info.position);
        switch (item.getItemId()) {
            case START_WITH_QUIT:
                // Display a confirmation dialog first
                UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
                    @Override
                    public void run() {
                        ServerHelper.doStart(AppView.this, app.app, computer, managerBinder);
                    }
                }, null);
                return true;

            case START_OR_RESUME_ID:
                // Resume is the same as start for us
                ServerHelper.doStart(AppView.this, app.app, computer, managerBinder);
                return true;

            case QUIT_ID:
                // Display a confirmation dialog first
                UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
                    @Override
                    public void run() {
                        suspendGridUpdates = true;
                        ServerHelper.doQuit(AppView.this, computer,
                                app.app, managerBinder, new Runnable() {
                            @Override
                            public void run() {
                                // Trigger a poll immediately
                                suspendGridUpdates = false;
                                if (poller != null) {
                                    poller.pollNow();
                                }
                            }
                        });
                    }
                }, null);
                return true;

            case VIEW_DETAILS_ID:
                Dialog.displayDialog(AppView.this, getResources().getString(R.string.title_details), app.app.toString(), false);
                return true;

            case HIDE_APP_ID:
                if (item.isChecked()) {
                    // Transitioning hidden to shown
                    hiddenAppIds.remove(app.app.getAppId());
                }
                else {
                    // Transitioning shown to hidden
                    hiddenAppIds.add(app.app.getAppId());
                }
                updateHiddenApps(false);
                return true;

            case CREATE_SHORTCUT_ID:
                ImageView appImageView = info.targetView.findViewById(R.id.grid_image);
                Bitmap appBits = ((BitmapDrawable)appImageView.getDrawable()).getBitmap();
                if (!shortcutHelper.createPinnedGameShortcut(computer, app.app, appBits)) {
                    Toast.makeText(AppView.this, getResources().getString(R.string.unable_to_pin_shortcut), Toast.LENGTH_LONG).show();
                }
                return true;

            default:
                return super.onContextItemSelected(item);
        }
    }

    private void updateUiWithServerinfo(final ComputerDetails details) {
        AppView.this.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                boolean updated = false;

                // CLUE: a running launch mode shows on its button, not on a tile
                refreshModes();

                    // Look through our current app list to tag the running app
                for (int i = 0; i < appGridAdapter.getCount(); i++) {
                    AppObject existingApp = (AppObject) appGridAdapter.getItem(i);

                    // There can only be one or zero apps running.
                    if (existingApp.isRunning &&
                            existingApp.app.getAppId() == details.runningGameId) {
                        // This app was running and still is, so we're done now
                        return;
                    }
                    else if (existingApp.app.getAppId() == details.runningGameId) {
                        // This app wasn't running but now is
                        existingApp.isRunning = true;
                        updated = true;
                    }
                    else if (existingApp.isRunning) {
                        // This app was running but now isn't
                        existingApp.isRunning = false;
                        updated = true;
                    }
                    else {
                        // This app wasn't running and still isn't
                    }
                }

                if (updated) {
                    appGridAdapter.notifyDataSetChanged();
                }
            }
        });
    }

    private void updateUiWithAppList(final List<NvApp> fullAppList) {
        AppView.this.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                boolean updated = false;

                // CLUE: the launch modes go to the buttons at the top; only apps go to the tiles
                NvApp desktop = null, secondScreen = null, mirror = null, xbox = null;
                List<NvApp> appList = new ArrayList<>();
                for (NvApp app : fullAppList) {
                    if (app.getAppId() == LaunchModes.DESKTOP_ID) {
                        desktop = app;
                    }
                    else if (app.getAppId() == LaunchModes.SECOND_SCREEN_ID) {
                        secondScreen = app;
                    }
                    else if (app.getAppId() == LaunchModes.MIRROR_ID) {
                        mirror = app;
                    }
                    else if (app.getAppId() == LaunchModes.XBOX_ID) {
                        xbox = app;
                    }
                    else {
                        appList.add(app);
                    }
                }
                desktopMode = desktop;
                secondScreenMode = secondScreen;
                mirrorMode = mirror;
                xboxMode = xbox;
                refreshModes();

                // First handle app updates and additions
                for (NvApp app : appList) {
                    boolean foundExistingApp = false;

                    // Try to update an existing app in the list first
                    for (int i = 0; i < appGridAdapter.getCount(); i++) {
                        AppObject existingApp = (AppObject) appGridAdapter.getItem(i);
                        if (existingApp.app.getAppId() == app.getAppId()) {
                            // Found the app; update its properties
                            if (!existingApp.app.getAppName().equals(app.getAppName())) {
                                existingApp.app.setAppName(app.getAppName());
                                updated = true;
                            }

                            foundExistingApp = true;
                            break;
                        }
                    }

                    if (!foundExistingApp) {
                        // This app must be new
                        appGridAdapter.addApp(new AppObject(app));

                        // We could have a leftover shortcut from last time this PC was paired
                        // or if this app was removed then added again. Enable those shortcuts
                        // again if present.
                        shortcutHelper.enableAppShortcut(computer, app);

                        updated = true;
                    }
                }

                // Next handle app removals
                int i = 0;
                while (i < appGridAdapter.getCount()) {
                    boolean foundExistingApp = false;
                    AppObject existingApp = (AppObject) appGridAdapter.getItem(i);

                    // Check if this app is in the latest list
                    for (NvApp app : appList) {
                        if (existingApp.app.getAppId() == app.getAppId()) {
                            foundExistingApp = true;
                            break;
                        }
                    }

                    // This app was removed in the latest app list
                    if (!foundExistingApp) {
                        shortcutHelper.disableAppShortcut(computer, existingApp.app, "App removed from PC");
                        appGridAdapter.removeApp(existingApp);
                        updated = true;

                        // Check this same index again because the item at i+1 is now at i after
                        // the removal
                        continue;
                    }

                    // Move on to the next item
                    i++;
                }

                if (updated) {
                    appGridAdapter.notifyDataSetChanged();
                }
            }
        });
    }

    // CLUE: a game's long-press / Options menu, as a step-out grown from its tile
    private void openTileMenu() {
        if (carousel.getSelection() < 0) {
            return;
        }
        com.clue.ui.ClueMenus.open(this, findViewById(R.id.launcher_root), carousel.getSelectedView(),
                14 * getResources().getDisplayMetrics().density, carousel, carousel.getSelectedMenuInfo(),
                false, QUIT_ID, START_WITH_QUIT);
    }

    // CLUE: host picker. Saved computers come from the database (a handful of rows), with the live
    // state from the computer manager when it's bound.
    private void showHostPicker() {
        java.util.List<ComputerDetails> computers;
        com.limelight.computers.ComputerDatabaseManager db = new com.limelight.computers.ComputerDatabaseManager(this);
        try {
            computers = db.getAllComputers();
        }
        finally {
            db.close();
        }
        for (int i = 0; i < computers.size(); i++) {
            ComputerDetails live = managerBinder != null ? managerBinder.getComputer(computers.get(i).uuid) : null;
            if (live != null) {
                computers.set(i, live);
            }
        }
        HostPicker.show(this, computers, uuidString, new HostPicker.Listener() {
            @Override
            public void onHostPicked(ComputerDetails picked) {
                if (picked.uuid == null || picked.uuid.equals(uuidString)) {
                    return;
                }
                if (picked.state != ComputerDetails.State.ONLINE
                        || picked.pairState != PairingManager.PairState.PAIRED) {
                    // Pairing, waking and the rest live in PcView, under the Library
                    handToHome(picked, false);
                    return;
                }
                Intent i = new Intent(AppView.this, AppView.class);
                i.putExtra(NAME_EXTRA, picked.name);
                i.putExtra(UUID_EXTRA, picked.uuid);
                startActivity(i);
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                finish();
            }

            @Override
            public void onHostOptions(ComputerDetails picked) {
                handToHome(picked, true);
            }

            @Override
            public void onAddHost() {
                startActivity(new Intent(AppView.this, com.limelight.preferences.AddComputerManually.class));
            }

            @Override
            public void onWakeHost(ComputerDetails picked) {
                // CLUE: one tap wakes a sleeping PC; the picker stays open showing "Waking…"
                HostPicker.wake(AppView.this, picked, () -> {
                    if (managerBinder != null) {
                        managerBinder.invalidateStateForComputer(picked.uuid);
                    }
                });
            }
        });
    }

    // CLUE: PcView runs the host actions (pair, wake, options); it opens what is needed for this host
    private void handToHome(ComputerDetails picked, boolean options) {
        Intent i = new Intent(this, PcView.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra(PcView.EXTRA_HOST_UUID, picked.uuid);
        i.putExtra(PcView.EXTRA_HOST_OPTIONS, options);
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    // CLUE: "put the PC to sleep" button in the top bar, next to the clock and the battery.
    // Uses the host's paired-client sleep protocol (Vibepollo/ClueHost, power-actions v1).
    private NvHTTP newHostConnection() throws IOException {
        return new NvHTTP(ServerHelper.getCurrentAddressFromComputer(computer), computer.httpsPort,
                managerBinder.getUniqueId(), computer.serverCert, PlatformBinding.getCryptoProvider(this));
    }

    private void refreshSleepAction() {
        if (computer == null || managerBinder == null || launcherUi == null) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean permitted = false;
                try {
                    NvHTTP.PowerActions actions = newHostConnection().getPowerActions();
                    permitted = actions != null && actions.permitted();
                } catch (Exception e) {
                    LimeLog.info("Power actions unavailable: " + e.getMessage());
                }
                final boolean show = permitted;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || launcherUi == null) {
                            return;
                        }
                        launcherUi.setAction(R.id.action_sleep_pc, show, show ? new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                confirmSleep();
                            }
                        } : null);
                    }
                });
            }
        }).start();
    }

    private String runningAppName(int appId) {
        if (LaunchModes.isModeId(appId)) {
            return getString(appId == LaunchModes.DESKTOP_ID ? R.string.clue_mode_desktop :
                    appId == LaunchModes.SECOND_SCREEN_ID ? R.string.clue_mode_second_screen :
                    appId == LaunchModes.XBOX_ID ? R.string.clue_mode_xbox : R.string.clue_mode_mirror);
        }
        if (appGridAdapter != null) {
            for (int i = 0; i < appGridAdapter.getCount(); i++) {
                AppObject app = (AppObject) appGridAdapter.getItem(i);
                if (app.app.getAppId() == appId) {
                    return app.app.getAppName();
                }
            }
        }
        return getString(R.string.launcher_desktop);
    }

    private void confirmSleep() {
        if (computer == null) {
            return;
        }
        final FrameLayout root = findViewById(R.id.launcher_root);
        final View button = findViewById(R.id.action_sleep_pc);
        if (com.clue.ui.StepOut.isOpen(root)) {
            return;
        }
        final int runningId = computer.runningGameId;
        // CLUE: the confirm steps out of the power button, like the Quick Menu's stop popover
        float density = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Math.round(18 * density), Math.round(14 * density), Math.round(12 * density), Math.round(12 * density));

        TextView title = new TextView(this);
        title.setText(getString(R.string.sleep_pc_title, computer.name));
        title.setTextColor(getColor(R.color.clue_launcher_text));
        title.setTextSize(18);
        title.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        box.addView(title);

        TextView message = new TextView(this);
        message.setText(runningId != 0 ? getString(R.string.sleep_pc_message_running, runningAppName(runningId))
                : getString(R.string.sleep_pc_message));
        message.setTextColor(getColor(R.color.clue_launcher_text_dim));
        message.setTextSize(15);
        message.setPadding(0, Math.round(6 * density), Math.round(6 * density), 0);
        box.addView(message);

        final com.clue.ui.StepOut[] open = new com.clue.ui.StepOut[1];
        final boolean[] confirmed = new boolean[1];
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(android.view.Gravity.END);
        buttons.setPadding(0, Math.round(14 * density), 0, 0);
        TextView cancel = sleepPopoverButton(R.string.sleep_pc_cancel, getColor(R.color.clue_launcher_text),
                () -> open[0].close());
        TextView sleep = sleepPopoverButton(R.string.sleep_pc_confirm, SLEEP_CORAL, () -> {
            confirmed[0] = true;
            open[0].close();
        });
        buttons.addView(cancel);
        buttons.addView(sleep);
        box.addView(buttons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        open[0] = com.clue.ui.StepOut.open(root, button, SLEEP_CORAL, 10 * density, box,
                Math.round(360 * density), new View[] { title, message, cancel, sleep }, cancel, () -> {
                    button.requestFocus();
                    if (confirmed[0]) {
                        doSleep(runningId != 0);
                    }
                });
    }

    private static final int SLEEP_CORAL = 0xFFFF8A80; // CLUE: DroidDeck's stop/danger color

    private TextView sleepPopoverButton(int label, int color, Runnable action) {
        float density = getResources().getDisplayMetrics().density;
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(color);
        b.setTextSize(16);
        b.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        b.setBackgroundResource(R.drawable.clue_text_button);
        b.setMinHeight(Math.round(44 * density));
        b.setGravity(android.view.Gravity.CENTER);
        b.setPadding(Math.round(16 * density), Math.round(10 * density), Math.round(16 * density), Math.round(10 * density));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(Math.round(4 * density));
        b.setLayoutParams(lp);
        return b;
    }

    private void doSleep(final boolean quitRunningApp) {
        final String pcName = computer.name;
        new Thread(new Runnable() {
            @Override
            public void run() {
                String message;
                boolean accepted = false;
                try {
                    NvHTTP http = newHostConnection();
                    if (quitRunningApp) {
                        // The host refuses to sleep while an app is retained for Resume
                        http.quitApp();
                    }
                    // Discovery (not the sleep request) may be repeated while the host finishes
                    // tearing the session down; the sleep POST itself is sent once.
                    NvHTTP.PowerActions actions = http.getPowerActions();
                    for (int i = 0; i < 10 && actions != null && actions.permitted() && !actions.available; i++) {
                        Thread.sleep(500);
                        actions = http.getPowerActions();
                    }
                    if (actions == null || !actions.permitted()) {
                        message = getString(R.string.sleep_pc_not_allowed);
                    } else if (!actions.available || actions.sleepToken == null) {
                        message = getString(R.string.sleep_pc_busy);
                    } else if (http.requestSleep(actions.sleepToken)) {
                        accepted = true;
                        message = getString(R.string.sleep_pc_accepted, pcName);
                    } else {
                        message = getString(R.string.sleep_pc_failed, "not accepted");
                    }
                } catch (HostHttpResponseException e) {
                    switch (e.getErrorCode()) {
                        case 409:
                        case 503:
                            message = getString(R.string.sleep_pc_busy);
                            break;
                        case 401:
                        case 403:
                            message = getString(R.string.sleep_pc_not_allowed);
                            break;
                        case 501:
                            message = getString(R.string.sleep_pc_unsupported);
                            break;
                        default:
                            message = getString(R.string.sleep_pc_failed, e.getMessage());
                            break;
                    }
                } catch (Exception e) {
                    message = getString(R.string.sleep_pc_failed, e.getMessage());
                }

                final String toast = message;
                final boolean done = accepted;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(AppView.this, toast, Toast.LENGTH_LONG).show();
                        if (done) {
                            // The PC is going away: back to the home, where the host picker shows it as asleep
                            finish();
                        }
                    }
                });
            }
        }).start();
    }

    // CLUE: console-style launcher (Library tab)
    private void setupLauncher(String computerName) {
        this.computerName = computerName;
        launcherUi = new LauncherUi(this, LauncherUi.TAB_LIBRARY, new LauncherUi.Host() {
            @Override
            public void onTabRequested(int tab) {
                // CLUE: the rail's Library is this page; hosts are switched from the chip
                if (tab == LauncherUi.TAB_LIBRARY) {
                    focusHome();
                }
            }
        });
        launcherUi.setAction(R.id.action_add_pc, false, null);
        launcherUi.setAction(R.id.action_search, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSearch();
            }
        });
        launcherUi.setFooter(computerName, R.drawable.ic_computer);
        launcherUi.setHint(R.id.hint_x, R.id.hint_x_label, getString(R.string.launcher_search), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSearch();
            }
        });
        // CLUE: no Back hint: there is no Computers page to go back to any more
        launcherUi.setHint(R.id.hint_b, R.id.hint_b_label, null, null);
        updateSelectionInfo();

        carousel = launcherUi.getCarousel();
        carousel.setListener(new CoverCarousel.Listener() {
            @Override
            public void onSelectionChanged(int position) {
                updateSelectionInfo();
            }

            @Override
            public void onItemActivated(int position) {
                AppObject app = (AppObject) appGridAdapter.getItem(position);

                // Only open the context menu if something is running, otherwise start it
                if (lastRunningAppId != 0) {
                    openTileMenu();
                } else {
                    ServerHelper.doStart(AppView.this, app.app, computer, managerBinder);
                }
            }

            @Override
            public void onItemOptions(int position) {
                openTileMenu();
            }

            @Override
            public void onSelectedCoverChanged(int position, Drawable cover) {
                launcherUi.setBackgroundArt(cover);
                launcherReady = true; // CLUE
            }

            @Override
            public void onMetricsChanged(CoverCarousel c) {
                launcherUi.positionInfo();
            }
        });
        registerForContextMenu(carousel);
        setupModes();
        // CLUE: tile name, subtitle and status badge
        carousel.setTileBinder(new CoverCarousel.TileBinder() {
            @Override
            public void bindTile(int position, View tile) {
                AppObject app = (AppObject) appGridAdapter.getItem(position);
                String badge = app.isRunning ? getString(R.string.launcher_chip_running) :
                        app.isHidden ? getString(R.string.launcher_chip_hidden) : null;
                LauncherUi.bindTile(tile, app.app.getAppName(), computerName, badge, !app.isRunning);
            }
        });
    }

    // CLUE: the launch modes at the top of the Library. D-pad: left from Desktop enters the rail,
    // up goes to the host chip, down to the app row (whose up comes back to Desktop).
    private void setupModes() {
        final Button desktop = findViewById(R.id.clue_mode_desktop);
        final Button secondScreen = findViewById(R.id.clue_mode_second_screen);
        final Button mirror = findViewById(R.id.clue_mode_mirror);
        final Button xbox = findViewById(R.id.clue_mode_xbox);
        desktop.setNextFocusLeftId(com.limelight.ui.ClueRail.tabId(LauncherUi.TAB_LIBRARY));
        desktop.setCompoundDrawablesRelative(modeIcon(R.drawable.clue_home_ic_monitor, 0xFF03111F), null, null, null);
        secondScreen.setCompoundDrawablesRelative(modeIcon(R.drawable.clue_home_ic_second_screen, getResources().getColor(R.color.clue_accent)), null, null, null);
        mirror.setCompoundDrawablesRelative(modeIcon(R.drawable.clue_home_ic_mirror, getResources().getColor(R.color.clue_accent)), null, null, null);
        xbox.setCompoundDrawablesRelative(modeIcon(R.drawable.clue_home_ic_xbox, 0xFFFFFFFF), null, null, null);
        desktop.setOnClickListener(v -> startMode(desktopMode));
        secondScreen.setOnClickListener(v -> startMode(secondScreenMode));
        mirror.setOnClickListener(v -> startMode(mirrorMode));
        xbox.setOnClickListener(v -> startMode(xboxMode));
        View.OnFocusChangeListener lineOnFocus = (v, hasFocus) -> refreshModeLine();
        desktop.setOnFocusChangeListener(lineOnFocus);
        secondScreen.setOnFocusChangeListener(lineOnFocus);
        mirror.setOnFocusChangeListener(lineOnFocus);
        xbox.setOnFocusChangeListener(lineOnFocus);
        ((TextView) findViewById(R.id.clue_modes_title)).setText(computerName);
    }

    private Drawable modeIcon(int res, int tint) {
        Drawable icon = getResources().getDrawable(res, getTheme()).mutate();
        int size = Math.round(20 * getResources().getDisplayMetrics().density);
        icon.setBounds(0, 0, size, size);
        icon.setTint(tint);
        return icon;
    }

    private void refreshModes() {
        if (launcherUi == null) {
            return;
        }
        boolean show = desktopMode != null || secondScreenMode != null || mirrorMode != null || xboxMode != null;
        findViewById(R.id.clue_modes).setVisibility(show ? View.VISIBLE : View.GONE);
        findViewById(R.id.clue_mode_desktop).setVisibility(desktopMode != null ? View.VISIBLE : View.GONE);
        findViewById(R.id.clue_mode_second_screen).setVisibility(secondScreenMode != null ? View.VISIBLE : View.GONE);
        findViewById(R.id.clue_mode_mirror).setVisibility(mirrorMode != null ? View.VISIBLE : View.GONE);
        findViewById(R.id.clue_mode_xbox).setVisibility(xboxMode != null ? View.VISIBLE : View.GONE);
        int top = firstModeId();
        carousel.setNextFocusUpId(show ? top : R.id.launcher_host);
        findViewById(R.id.launcher_host).setNextFocusDownId(show ? top : R.id.launcher_carousel);
        findViewById(R.id.action_sleep_pc).setNextFocusDownId(show ? top : R.id.launcher_carousel);
        // The rail's right goes to the modes too, since they come first
        com.limelight.ui.ClueRail.setNextFocusRight(this, show ? top : R.id.launcher_carousel);
        // The modes are the big title now; the selected app's hero below gets a smaller one, and
        // the "Apps" label sits over the row, so the top label is just the page's name
        launcherUi.setHeroTitleSize(show ? 36 : 58);
        launcherUi.setFooter(show ? null : computerName, R.drawable.ic_computer);
        refreshModeLine();

        // Modes are chosen first: the first time they appear, they take the focus from the row
        if (show && !modesShown) {
            modesShown = true;
            View focused = getCurrentFocus();
            if (focused == null || carousel.hasFocus()) {
                findViewById(top).requestFocus();
            }
        }
    }

    // The line under the PC's name says what the focused mode does, or that one is running
    private void refreshModeLine() {
        TextView line = findViewById(R.id.clue_modes_line);
        if (LaunchModes.isModeId(lastRunningAppId)) {
            line.setText(getString(R.string.clue_mode_running, runningAppName(lastRunningAppId)));
        }
        else if (findViewById(R.id.clue_mode_desktop).hasFocus()) {
            line.setText(R.string.clue_mode_desktop_line);
        }
        else if (findViewById(R.id.clue_mode_second_screen).hasFocus()) {
            line.setText(R.string.clue_mode_second_screen_line);
        }
        else if (findViewById(R.id.clue_mode_mirror).hasFocus()) {
            line.setText(R.string.clue_mode_mirror_line);
        }
        else if (findViewById(R.id.clue_mode_xbox).hasFocus()) {
            line.setText(R.string.clue_mode_xbox_line);
        }
        else {
            line.setText(R.string.clue_modes_line);
        }
    }

    // Starts (or resumes) a mode; another running app is quit first, after asking
    private void startMode(final NvApp mode) {
        if (mode == null) {
            return;
        }
        if (lastRunningAppId != 0 && lastRunningAppId != mode.getAppId()) {
            UiHelper.displayQuitConfirmationDialog(this, () -> ServerHelper.doStart(AppView.this, mode, computer, managerBinder), null);
        }
        else {
            ServerHelper.doStart(this, mode, computer, managerBinder);
        }
    }

    private int firstModeId() {
        return desktopMode != null ? R.id.clue_mode_desktop :
                xboxMode != null ? R.id.clue_mode_xbox :
                secondScreenMode != null ? R.id.clue_mode_second_screen : R.id.clue_mode_mirror;
    }

    // Where the focus starts on this page: the first mode when the host has them, else the app row
    private void focusHome() {
        View modes = findViewById(R.id.clue_modes);
        if (modes.getVisibility() == View.VISIBLE) {
            findViewById(firstModeId()).requestFocus();
        }
        else {
            carousel.requestFocus();
        }
    }

    private void updateSelectionInfo() {
        int position = carousel != null && appGridAdapter != null ? carousel.getSelection() : -1;
        if (position < 0) {
            launcherUi.setInfo(null, null, 0);
            launcherUi.setHint(R.id.hint_a, R.id.hint_a_label, null, null);
            launcherUi.setHint(R.id.hint_y, R.id.hint_y_label, null, null);

            // Only once we know the app list, so it doesn't flash during the first load
            String filter = appGridAdapter != null ? appGridAdapter.getFilter() : "";
            if (!filter.isEmpty()) {
                launcherUi.setEmpty(getString(R.string.launcher_no_results, filter), false);
            }
            else if (lastRawApplist != null && blockingLoadSpinner == null) {
                launcherUi.setEmpty(getString(R.string.launcher_no_games), false);
            }
            else {
                launcherUi.setEmpty(null, false);
            }
            return;
        }
        launcherUi.setEmpty(null, false);

        AppObject app = (AppObject) appGridAdapter.getItem(position);
        String chip = null;
        int chipIcon = 0;
        if (app.isRunning) {
            chip = getString(R.string.launcher_chip_running);
            chipIcon = R.drawable.ic_play;
        }
        else if (app.isHidden) {
            chip = getString(R.string.launcher_chip_hidden);
        }
        launcherUi.setInfo(app.app.getAppName(), chip, chipIcon);

        int action;
        if (app.isRunning) {
            action = R.string.launcher_hint_resume;
        }
        else if (lastRunningAppId != 0) {
            action = R.string.launcher_hint_options;
        }
        else {
            action = R.string.launcher_hint_launch;
        }
        launcherUi.setHint(R.id.hint_a, R.id.hint_a_label, getString(action), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                carousel.activateSelection();
            }
        });
        launcherUi.setHint(R.id.hint_y, R.id.hint_y_label, getString(R.string.launcher_hint_options), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (carousel.getSelection() >= 0) {
                    openTileMenu();
                }
            }
        });
    }

    private void showSearch() {
        if (appGridAdapter == null) {
            return;
        }

        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(R.string.launcher_search_hint);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setText(appGridAdapter.getFilter());
        input.setSelection(input.getText().length());

        FrameLayout container = new FrameLayout(this);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(input);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.launcher_search)
                .setView(container)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.launcher_search_clear, (d, which) -> applySearch(""))
                .create();

        // Filter live while typing
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                applySearch(s.toString());
            }
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            dialog.dismiss();
            return true;
        });

        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        input.requestFocus();
    }

    private void applySearch(String text) {
        appGridAdapter.setFilter(text);
        launcherUi.setFilterLabel(appGridAdapter.getFilter());
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // CLUE: an open step-out (sleep confirm, host picker, menus) takes Back and the first key
        if (com.clue.ui.StepOut.dispatchKey(findViewById(R.id.launcher_root), event)) {
            return true;
        }
        // CLUE: after touch, the first D-pad press lands on the first mode (modes come first)
        if (event.getAction() == KeyEvent.ACTION_DOWN && getWindow().getDecorView().isInTouchMode()
                && findViewById(R.id.clue_modes).getVisibility() == View.VISIBLE && isDpadKey(event.getKeyCode())) {
            View focused = getCurrentFocus();
            if (focused == null || carousel.hasFocus() || focused.getId() == com.limelight.ui.ClueRail.tabId(LauncherUi.TAB_LIBRARY)) {
                findViewById(firstModeId()).requestFocusFromTouch();
                return true;
            }
        }
        if (launcherUi != null) {
            // CLUE: X searches, shoulder buttons switch launcher tabs
            if (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_X) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    showSearch();
                }
                return true;
            }
            if (launcherUi.handleKeyEvent(event)) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // CLUE: full-screen launcher
        if (hasFocus && launcherUi != null) {
            launcherUi.applyImmersive();
        }
    }

    private static boolean isDpadKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    public static class AppObject {
        public final NvApp app;
        public boolean isRunning;
        public boolean isHidden;

        public AppObject(NvApp app) {
            if (app == null) {
                throw new IllegalArgumentException("app must not be null");
            }
            this.app = app;
        }

        @Override
        public String toString() {
            return app.getAppName();
        }
    }
}
