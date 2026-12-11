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
import com.limelight.ui.HostPicker;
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
    // CLUE: the redesigned launcher (Home and Library tabs, top bar)
    private com.clue.ui.LauncherHome home;
    private FrameLayout launcherRoot;
    // CLUE: the PC is unreachable (asleep or off), and a wake was sent
    private boolean pcAsleep, pcWaking;
    private boolean sleepPermitted;
    private SharedPreferences launcherPrefs;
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

                            // CLUE: the launcher reads the adapter's list (it is not shown in a grid)
                            appGridAdapter.registerDataSetObserver(new android.database.DataSetObserver() {
                                @Override
                                public void onChanged() {
                                    refreshHome();
                                }
                            });
                            refreshHome();
                            home.focusContent();
                            // The first backdrop art usually follows within a few frames
                            launcherRoot.postDelayed(() -> launcherReady = true, 250);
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

            // CLUE: rebind the launcher with the new loader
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
                    // CLUE: the PC is asleep or off. The launcher stays, showing its cached library
                    // faded with a Wake button, and comes back to life when the PC answers again.
                    AppView.this.runOnUiThread(() -> setPcAsleep(true));
                    return;
                }

                if (details.state == ComputerDetails.State.ONLINE) {
                    seenOnline = true; // CLUE
                    AppView.this.runOnUiThread(() -> {
                        setPcAsleep(false);
                        refreshHostLibrary(); // the host is reachable now
                    });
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

        // CLUE: the redesigned launcher is built in code (activity_launcher.xml stays PcView's)
        launcherRoot = new FrameLayout(this);
        launcherRoot.setId(R.id.launcher_root);
        setContentView(launcherRoot);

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
        // empty Home that then fills in
        com.limelight.ui.ClueScreen.applyImmersive(this);
        home.setInstant(true);
        com.limelight.ui.ClueScreen.holdFirstFrame(this, 700,
                () -> launcherReady, () -> home.setInstant(false));

        // CLUE: this is now the last host; the chip in the top bar switches to another one
        HostPicker.setLastHost(this, uuidString);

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
        // CLUE: back from Settings, the top bar's pill finishes its glide
        if (home != null) {
            home.onResume();
        }

        // Display a decoder crash notification if we've returned after a crash
        UiHelper.showDecoderCrashDialog(this);

        inForeground = true;
        startComputerUpdates();
        refreshSleepAction(); // CLUE
        refreshHostLibrary(); // CLUE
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

        menu.setHeaderTitle(com.clue.ui.AppNames.display(selectedApp.app.getAppName())); // CLUE: displayed title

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

                // CLUE: a running launch mode shows on its card and in the hero
                refreshHome();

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
                    int mode = LaunchModes.modeOf(app);
                    if (mode == LaunchModes.DESKTOP_ID) {
                        desktop = app;
                    }
                    else if (mode == LaunchModes.SECOND_SCREEN_ID) {
                        secondScreen = app;
                    }
                    else if (mode == LaunchModes.MIRROR_ID) {
                        mirror = app;
                    }
                    else if (mode == LaunchModes.XBOX_ID) {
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
                else {
                    refreshHome(); // CLUE: the modes may have changed
                }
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

    // CLUE: "put the PC to sleep", from the PC chip's menu in the top bar.
    // Uses the host's paired-client sleep protocol (Vibepollo/ClueHost, power-actions v1).
    private NvHTTP newHostConnection() throws IOException {
        return new NvHTTP(ServerHelper.getCurrentAddressFromComputer(computer), computer.httpsPort,
                managerBinder.getUniqueId(), computer.serverCert, PlatformBinding.getCryptoProvider(this));
    }

    private void refreshSleepAction() {
        if (computer == null || managerBinder == null || home == null) {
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
                        sleepPermitted = show;
                    }
                });
            }
        }).start();
    }

    // CLUE: what the host's own library says about each game (Rubylight's native API): its store,
    // whether it is installed, its own cover, and when it was last played, so Continue also lists
    // games started on the PC or from another client. Empty for hosts without the native API.
    private com.limelight.nvstream.http.NativeLibrary hostLibrary = com.limelight.nvstream.http.NativeLibrary.EMPTY;
    private long hostLibraryAt;

    private void refreshHostLibrary() {
        if (computer == null || managerBinder == null || home == null) {
            return;
        }
        // The host caches its launcher scan for minutes; the app list arrives far more often
        long now = android.os.SystemClock.elapsedRealtime();
        if (hostLibraryAt != 0 && now - hostLibraryAt < 30_000) {
            return;
        }
        hostLibraryAt = now;
        new Thread(() -> {
            com.limelight.nvstream.http.NativeLibrary library;
            try {
                library = newHostConnection().getNativeLibrary();
            } catch (Exception e) {
                // Not reachable yet: the next app list tries again
                LimeLog.info("Host library unavailable: " + e.getMessage());
                runOnUiThread(() -> hostLibraryAt = 0);
                return;
            }
            if (library == null) {
                return;
            }
            LimeLog.info("Host library: " + library.size() + " games");
            runOnUiThread(() -> {
                if (library.equals(hostLibrary)) {
                    return;
                }
                hostLibrary = library;
                java.util.List<String> uuids = new ArrayList<>();
                if (appGridAdapter != null) {
                    for (int i = 0; i < appGridAdapter.getCount(); i++) {
                        NvApp app = ((AppObject) appGridAdapter.getItem(i)).app;
                        uuids.add(app.getUuid());
                        com.limelight.nvstream.http.NativeLibrary.Game g = library.get(app.getUuid());
                        if (g != null && BuildConfig.DEBUG) {
                            LimeLog.info("Host library: " + app.getAppName() + " store=" + g.storeSource
                                    + " installed=" + g.installed + " cover=" + g.coverPath);
                        }
                    }
                }
                com.limelight.grid.assets.NativeCovers.update(computer.uuid, uuids, library);
                refreshHome();
            });
        }).start();
    }

    // CLUE: the launch mode a host app ID is:a ClueHost mode ID, or the app this host marked as one by UUID
    private int modeOfAppId(int appId) {
        if (LaunchModes.isModeId(appId)) {
            return appId;
        }
        for (NvApp m : new NvApp[]{desktopMode, secondScreenMode, mirrorMode, xboxMode}) {
            if (m != null && m.getAppId() == appId) {
                return LaunchModes.modeOf(m);
            }
        }
        return 0;
    }

    private String runningAppName(int appId) {
        int mode = modeOfAppId(appId);
        if (mode != 0) {
            return getString(mode == LaunchModes.DESKTOP_ID ? R.string.clue_mode_desktop :
                    mode == LaunchModes.SECOND_SCREEN_ID ? R.string.clue_mode_second_screen :
                    mode == LaunchModes.XBOX_ID ? R.string.clue_mode_xbox : R.string.clue_mode_mirror);
        }
        if (appGridAdapter != null) {
            for (int i = 0; i < appGridAdapter.getCount(); i++) {
                AppObject app = (AppObject) appGridAdapter.getItem(i);
                if (app.app.getAppId() == appId) {
                    return com.clue.ui.AppNames.display(app.app.getAppName()); // CLUE: displayed title
                }
            }
        }
        return getString(R.string.launcher_desktop);
    }

    private void confirmSleep() {
        if (computer == null) {
            return;
        }
        final FrameLayout root = launcherRoot;
        final View button = home.topBar().host();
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
                            // The PC is going away: the launcher shows it asleep, with Wake
                            setPcAsleep(true);
                        }
                    }
                });
            }
        }).start();
    }

    // CLUE: the redesigned launcher (design/mockups/option-1-v2-topbar.html). LauncherHome lays out
    // and animates Home and Library; this activity feeds it the host's modes and apps, keeps the
    // local favourites and history, and runs the actions.
    private static final String LAUNCHER_PREFS = "ClueLauncher";
    private static final int RECENT_MAX = 10;

    private void setupLauncher(String computerName) {
        this.computerName = computerName;
        launcherPrefs = getSharedPreferences(LAUNCHER_PREFS, MODE_PRIVATE);
        home = new com.clue.ui.LauncherHome(this, launcherRoot, new com.clue.ui.LauncherHome.Host() {
            @Override
            public void bindArt(com.clue.ui.LauncherHome.Item it, ImageView art, TextView fallback) {
                if (appGridAdapter != null && it.payload instanceof AppObject) {
                    appGridAdapter.loadArt(((AppObject) it.payload).app, art, fallback);
                }
            }

            @Override
            public void play(com.clue.ui.LauncherHome.Item it) {
                playItem(it);
            }

            @Override
            public void openPage(com.clue.ui.LauncherHome.Item it, View from) {
                openItemPage(it, from);
            }

            @Override
            public void setFavourite(com.clue.ui.LauncherHome.Item it, boolean favourite) {
                AppView.this.setFavourite(it, favourite);
            }

            @Override
            public void hide(com.clue.ui.LauncherHome.Item it) {
                hideItem(it);
            }

            @Override
            public void quit(com.clue.ui.LauncherHome.Item it) {
                quitRunning(appOf(it));
            }

            @Override
            public void search(View anchor) {
                openSearchMenu(anchor);
            }

            @Override
            public void hostMenu(View chip) {
                openHostMenu(chip);
            }

            @Override
            public void settings() {
                openSettings();
            }

            @Override
            public void help() {
                new AlertDialog.Builder(AppView.this)
                        .setTitle(R.string.clue_tab_help)
                        .setMessage(R.string.clue_help_text)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            }

            @Override
            public void wake() {
                wakePc();
            }
        });
        home.setPc(computerName, false, false);
    }

    private void setFavourite(com.clue.ui.LauncherHome.Item it, boolean favourite) {
        java.util.Set<String> favs = new HashSet<>(favourites());
        if (favourite) {
            favs.add(it.key());
        }
        else {
            favs.remove(it.key());
        }
        launcherPrefs.edit().putStringSet("fav:" + uuidString, favs).apply();
        refreshHome();
    }

    private void hideItem(com.clue.ui.LauncherHome.Item it) {
        if (appGridAdapter != null && it.kind == com.clue.ui.LauncherHome.KIND_APP) {
            if (it.hidden) {
                hiddenAppIds.remove(it.id);
            }
            else {
                hiddenAppIds.add(it.id);
            }
            updateHiddenApps(true);
        }
    }

    private java.util.Set<String> favourites() {
        return launcherPrefs.getStringSet("fav:" + uuidString, new HashSet<String>());
    }

    // Local play history: "key=when" entries, newest first
    private java.util.Map<String, Long> history() {
        java.util.Map<String, Long> out = new java.util.LinkedHashMap<>();
        String raw = launcherPrefs.getString("recent:" + uuidString, "");
        for (String entry : raw.split(",")) {
            int eq = entry.indexOf('=');
            if (eq > 0) {
                try {
                    out.put(entry.substring(0, eq), Long.parseLong(entry.substring(eq + 1)));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    private void recordPlayed(com.clue.ui.LauncherHome.Item it) {
        java.util.Map<String, Long> h = history();
        h.remove(it.key());
        StringBuilder sb = new StringBuilder(it.key()).append('=').append(System.currentTimeMillis());
        int n = 1;
        for (java.util.Map.Entry<String, Long> e : h.entrySet()) {
            if (n++ >= RECENT_MAX * 2) {
                break;
            }
            sb.append(',').append(e.getKey()).append('=').append(e.getValue());
        }
        launcherPrefs.edit().putString("recent:" + uuidString, sb.toString()).apply();
    }

    private static NvApp appOf(com.clue.ui.LauncherHome.Item it) {
        return it.payload instanceof AppObject ? ((AppObject) it.payload).app : (NvApp) it.payload;
    }

    private com.clue.ui.LauncherHome.Item modeItem(NvApp mode, int name, int line, int style, int icon) {
        com.clue.ui.LauncherHome.Item it = new com.clue.ui.LauncherHome.Item(com.clue.ui.LauncherHome.KIND_MODE,
                mode.getAppId(), mode, getString(name));
        it.line = getString(line);
        it.style = style;
        it.icon = icon;
        it.running = lastRunningAppId == mode.getAppId();
        return it;
    }

    // Rebuilds what the launcher shows from the host's list, the favourites and the history
    private void refreshHome() {
        if (home == null || isFinishing()) {
            return;
        }
        List<com.clue.ui.LauncherHome.Item> modes = new ArrayList<>();
        if (desktopMode != null) {
            modes.add(modeItem(desktopMode, R.string.clue_mode_desktop, R.string.clue_mode_desktop_line,
                    com.clue.ui.LauncherHome.STYLE_DESKTOP, R.drawable.clue_ic_monitor));
        }
        if (xboxMode != null) {
            modes.add(modeItem(xboxMode, R.string.clue_mode_xbox, R.string.clue_mode_xbox_line,
                    com.clue.ui.LauncherHome.STYLE_XBOX, R.drawable.clue_ic_xbox));
        }
        if (secondScreenMode != null) {
            modes.add(modeItem(secondScreenMode, R.string.clue_mode_second_screen, R.string.clue_mode_second_screen_line,
                    com.clue.ui.LauncherHome.STYLE_SECONDARY, R.drawable.clue_ic_second));
        }
        if (mirrorMode != null) {
            modes.add(modeItem(mirrorMode, R.string.clue_mode_mirror, R.string.clue_mode_mirror_line,
                    com.clue.ui.LauncherHome.STYLE_SECONDARY, R.drawable.clue_ic_mirror));
        }
        java.util.Map<String, Long> played = history();
        List<com.clue.ui.LauncherHome.Item> library = new ArrayList<>();
        if (appGridAdapter != null) {
            for (int i = 0; i < appGridAdapter.getCount(); i++) {
                AppObject app = (AppObject) appGridAdapter.getItem(i);
                com.clue.ui.LauncherHome.Item it = new com.clue.ui.LauncherHome.Item(com.clue.ui.LauncherHome.KIND_APP,
                        app.app.getAppId(), app, com.clue.ui.AppNames.display(app.app.getAppName()));
                it.running = app.isRunning;
                it.hidden = app.isHidden;
                com.limelight.nvstream.http.NativeLibrary.Game onHost = hostLibrary.get(app.app.getUuid());
                if (onHost != null) {
                    // The host names it "Microsoft Store and Xbox", too long for a cover's badge
                    it.store = "microsoft".equals(onHost.storeSource) ? "Xbox" : onHost.storeName;
                    it.installed = onHost.installed;
                    it.art = onHost.coverVersion;
                }
                // The later of this client's history and the host's stores
                Long when = played.get(it.key());
                it.lastPlayed = Math.max(when != null ? when : 0, onHost != null ? onHost.lastPlayedMs : 0);
                library.add(it);
            }
        }
        // Continue: the games played last, here or on the host, newest first (no modes, no hidden games)
        List<com.clue.ui.LauncherHome.Item> recent = new ArrayList<>();
        for (com.clue.ui.LauncherHome.Item it : library) {
            if (it.lastPlayed > 0 && !it.hidden) {
                recent.add(it);
            }
        }
        java.util.Collections.sort(recent, (a, b) -> Long.compare(b.lastPlayed, a.lastPlayed));
        if (recent.size() > RECENT_MAX) {
            recent = new ArrayList<>(recent.subList(0, RECENT_MAX));
        }
        home.setItems(modes, recent, library, favourites());
    }

    private void setPcAsleep(boolean asleep) {
        if (home == null) {
            return;
        }
        if (!asleep) {
            pcWaking = false;
        }
        if (asleep != pcAsleep || !asleep) {
            pcAsleep = asleep;
            home.setPc(computerName, pcAsleep, pcWaking);
        }
        updatePageState();
    }

    private void updatePageState() {
        com.clue.ui.GamePage page = com.clue.ui.GamePage.find(launcherRoot);
        if (page != null) {
            page.setPcState(pcPageState());
        }
    }

    private void wakePc() {
        if (computer == null || pcWaking) {
            return;
        }
        pcWaking = true;
        home.setPc(computerName, pcAsleep, true);
        updatePageState();
        HostPicker.wake(this, computer, () -> {
            if (managerBinder != null) {
                managerBinder.invalidateStateForComputer(uuidString);
            }
        });
    }

    // Starts (or resumes) an item; another running app is quit first, after asking
    private void playItem(com.clue.ui.LauncherHome.Item it) {
        if (pcAsleep) {
            wakePc();
            return;
        }
        final NvApp app = appOf(it);
        if (app == null || computer == null || managerBinder == null) {
            return;
        }
        Runnable start = () -> {
            if (it.kind == com.clue.ui.LauncherHome.KIND_APP) {
                recordPlayed(it);
            }
            ServerHelper.doStart(AppView.this, app, computer, managerBinder);
        };
        if (lastRunningAppId != 0 && lastRunningAppId != app.getAppId()) {
            UiHelper.displayQuitConfirmationDialog(this, start, null);
        }
        else {
            start.run();
        }
    }

    private void quitRunning(final NvApp app) {
        if (app == null || computer == null || managerBinder == null) {
            return;
        }
        UiHelper.displayQuitConfirmationDialog(this, () -> {
            suspendGridUpdates = true;
            ServerHelper.doQuit(AppView.this, computer, app, managerBinder, () -> {
                // Trigger a poll immediately
                suspendGridUpdates = false;
                if (poller != null) {
                    poller.pollNow();
                }
            });
        }, null);
    }

    // The item's own page (design/mockups/game.html), grown from its tile or the hero's cover
    private void openItemPage(com.clue.ui.LauncherHome.Item it, View from) {
        if (com.clue.ui.GamePage.find(launcherRoot) != null) {
            return;
        }
        final NvApp app = appOf(it);
        if (app == null) {
            return;
        }
        com.clue.ui.GamePage.Item page = new com.clue.ui.GamePage.Item();
        page.kind = it.kind == com.clue.ui.LauncherHome.KIND_MODE ? com.clue.ui.GamePage.KIND_MODE : com.clue.ui.GamePage.KIND_GAME;
        page.pcUuid = uuidString;
        page.appId = it.id;
        page.title = it.name;
        page.pcName = computerName;
        page.pcState = pcPageState();
        page.favourite = home.isFavourite(it);
        page.modeStyle = it.style;
        page.modeIcon = it.icon;
        page.modeLine = it.line;
        page.store = it.store;
        page.installed = it.installed;
        if (it.lastPlayed > 0) {
            page.lastPlayed = android.text.format.DateUtils.getRelativeTimeSpanString(it.lastPlayed,
                    System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
        }
        final Bitmap cover = coverOf(from);
        if (cover != null) {
            page.cover = new BitmapDrawable(getResources(), cover);
        }
        com.clue.ui.GamePage.open(this, launcherRoot, from, page, new com.clue.ui.GamePage.Callbacks() {
            @Override
            public void onPlay(com.clue.ui.GamePage.Item item) {
                playItem(it);
            }

            @Override
            public void onWake(com.clue.ui.GamePage.Item item) {
                wakePc();
            }

            @Override
            public void onFavourite(com.clue.ui.GamePage.Item item, boolean favourite) {
                setFavourite(it, favourite);
            }

            @Override
            public void onHide(com.clue.ui.GamePage.Item item) {
                hideItem(it);
            }

            @Override
            public void onCreateShortcut(com.clue.ui.GamePage.Item item) {
                if (computer == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                        || !shortcutHelper.createPinnedGameShortcut(computer, app, cover)) {
                    Toast.makeText(AppView.this, getResources().getString(R.string.unable_to_pin_shortcut), Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onStorePage(com.clue.ui.GamePage.Item item) {
                // Only offered with a host library API, which this client does not read yet
            }

            @Override
            public void onControllerSettings(com.clue.ui.GamePage.Item item) {
                com.clue.ui.ClueSettingsPage.startAt("controller");
                startActivity(new Intent(AppView.this, com.limelight.preferences.StreamSettings.class));
            }

            @Override
            public void onClosed(com.clue.ui.GamePage.Item item) {
            }
        });
    }

    private int pcPageState() {
        return !pcAsleep ? com.clue.ui.GamePage.PC_ONLINE
                : pcWaking ? com.clue.ui.GamePage.PC_WAKING : com.clue.ui.GamePage.PC_ASLEEP;
    }

    // The box art shown in a tile (or the hero's cover), when it has loaded
    private static Bitmap coverOf(View v) {
        if (v instanceof ImageView) {
            Drawable d = ((ImageView) v).getDrawable();
            return d != null && d.getClass() == BitmapDrawable.class && v.getVisibility() == View.VISIBLE
                    ? ((BitmapDrawable) d).getBitmap() : null;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch instanceof ImageView && ((ImageView) ch).getScaleType() == ImageView.ScaleType.CENTER_CROP) {
                    return coverOf(ch);
                }
            }
        }
        return null;
    }

    private void openSettings() {
        home.topBar().leave(com.clue.ui.TopBar.SETTINGS, null, false,
                () -> startActivityForResult(new Intent(this, com.limelight.preferences.StreamSettings.class), SETTINGS_REQUEST));
    }

    private static final int SETTINGS_REQUEST = 41;

    // CLUE: Settings left for Home or Library from its top bar: that tab is shown before onResume,
    // where the pill finishes its glide and the page rises
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SETTINGS_REQUEST && resultCode == RESULT_OK && data != null && home != null) {
            home.showTab(data.getIntExtra(com.limelight.preferences.StreamSettings.EXTRA_TAB, com.clue.ui.TopBar.HOME));
        }
    }

    // Search (X or the top bar's button): a step-out with Search and the recent searches
    private void openSearchMenu(View anchor) {
        List<com.clue.ui.LauncherHome.MenuRow> rows = new ArrayList<>();
        rows.add(new com.clue.ui.LauncherHome.MenuRow(R.drawable.clue_ic_search, getString(R.string.clue_search_row),
                getString(R.string.clue_search_row_sub), this::showSearch));
        for (String q : recentSearches()) {
            rows.add(new com.clue.ui.LauncherHome.MenuRow(R.drawable.clue_ic_history, q,
                    getString(R.string.clue_search_recent), () -> home.setQuery(q)));
        }
        home.menu(anchor, rows, 330);
    }

    private List<String> recentSearches() {
        List<String> out = new ArrayList<>();
        for (String q : launcherPrefs.getString("searches", "").split("\n")) {
            if (!q.isEmpty()) {
                out.add(q);
            }
        }
        return out;
    }

    private void rememberSearch(String q) {
        q = q.trim();
        if (q.isEmpty()) {
            return;
        }
        List<String> list = recentSearches();
        list.remove(q);
        list.add(0, q);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size() && i < 3; i++) {
            sb.append(i > 0 ? "\n" : "").append(list.get(i));
        }
        launcherPrefs.edit().putString("searches", sb.toString()).apply();
    }

    private void showSearch() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(R.string.launcher_search_hint);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setText(home.query());
        input.setSelection(input.getText().length());

        FrameLayout container = new FrameLayout(this);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(input);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.launcher_search)
                .setView(container)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.launcher_search_clear, (d, which) -> home.setQuery(""))
                .create();

        // Results replace the Library as you type
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                home.setQuery(s.toString());
            }
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            dialog.dismiss();
            return true;
        });
        dialog.setOnDismissListener(d -> {
            rememberSearch(home.query());
            home.focusContent();
        });

        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        input.requestFocus();
    }

    // The PC chip's menu: this PC, the other saved PCs (switch, wake or pair), sleep, Manage PCs
    private void openHostMenu(View chip) {
        List<ComputerDetails> computers;
        com.limelight.computers.ComputerDatabaseManager db = new com.limelight.computers.ComputerDatabaseManager(this);
        try {
            computers = db.getAllComputers();
        }
        finally {
            db.close();
        }
        List<com.clue.ui.LauncherHome.MenuRow> rows = new ArrayList<>();
        rows.add(new com.clue.ui.LauncherHome.MenuRow(R.drawable.clue_ic_monitor, computerName,
                getString(pcAsleep ? (pcWaking ? R.string.clue_waking_pc : R.string.clue_pc_asleep_wake) : R.string.clue_pc_online_this,
                        computerName), true, () -> {
                    if (pcAsleep) {
                        wakePc();
                    }
                }));
        for (ComputerDetails saved : computers) {
            if (saved.uuid == null || saved.uuid.equalsIgnoreCase(uuidString)) {
                continue;
            }
            ComputerDetails live = managerBinder != null ? managerBinder.getComputer(saved.uuid) : null;
            final ComputerDetails pc = live != null ? live : saved;
            boolean online = pc.state == ComputerDetails.State.ONLINE;
            boolean paired = pc.pairState == PairingManager.PairState.PAIRED;
            int sub;
            Runnable action;
            if (online && paired) {
                sub = R.string.clue_pc_online_other;
                action = () -> switchTo(pc);
            }
            else if (online) {
                sub = R.string.clue_pc_not_paired;
                action = () -> handToHome(pc, false);
            }
            else if (pc.macAddress != null && paired) {
                sub = R.string.clue_pc_asleep_wake;
                action = () -> HostPicker.wake(AppView.this, pc, () -> {
                    if (managerBinder != null) {
                        managerBinder.invalidateStateForComputer(pc.uuid);
                    }
                });
            }
            else {
                sub = paired ? R.string.clue_pc_offline : R.string.clue_pc_offline_unpaired;
                action = () -> handToHome(pc, false);
            }
            rows.add(new com.clue.ui.LauncherHome.MenuRow(R.drawable.clue_ic_monitor, pc.name, getString(sub), action));
        }
        if (sleepPermitted && !pcAsleep) {
            rows.add(new com.clue.ui.LauncherHome.MenuRow(R.drawable.clue_ic_sleep, getString(R.string.launcher_sleep_pc),
                    null, () -> launcherRoot.post(this::confirmSleep)));
        }
        // CLUE: the way back to hidden games (the old host menu's "View all apps")
        if (showHiddenApps || !hiddenAppIds.isEmpty()) {
            rows.add(new com.clue.ui.LauncherHome.MenuRow(R.drawable.clue_ic_lock,
                    getString(R.string.clue_show_hidden),
                    getResources().getQuantityString(R.plurals.clue_hidden_count, hiddenAppIds.size(), hiddenAppIds.size()),
                    showHiddenApps, () -> launcherRoot.post(this::toggleShowHidden)));
        }
        rows.add(new com.clue.ui.LauncherHome.MenuRow(R.drawable.clue_ic_computer, getString(R.string.clue_manage_pcs), null,
                this::openManagePcs));
        home.menu(chip, rows, 310);
    }

    // Reopens this library with hidden games listed (or not), in place
    private void toggleShowHidden() {
        Intent i = new Intent(getIntent());
        i.putExtra(SHOW_HIDDEN_APPS_EXTRA, !showHiddenApps);
        finish();
        overridePendingTransition(0, 0);
        startActivity(i);
        overridePendingTransition(0, 0);
    }

    private void switchTo(ComputerDetails picked) {
        Intent i = new Intent(AppView.this, AppView.class);
        i.putExtra(NAME_EXTRA, picked.name);
        i.putExtra(UUID_EXTRA, picked.uuid);
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    // Manage PCs: the PCs page (pair, wake, sleep, priority order), hosted by PcView
    private void openManagePcs() {
        PcView.openManagePcs(this);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // CLUE: an open step-out (sleep confirm, PC menu, item menus) takes Back and the first key
        if (com.clue.ui.StepOut.dispatchKey(launcherRoot, event)) {
            return true;
        }
        // CLUE: an open game page takes the controller until it closes
        if (com.clue.ui.GamePage.dispatchKey(launcherRoot, event)) {
            return true;
        }
        if (home != null && home.handleKey(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // CLUE: full-screen launcher
        if (hasFocus) {
            com.limelight.ui.ClueScreen.applyImmersive(this);
        }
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
