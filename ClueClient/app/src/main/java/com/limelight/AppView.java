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
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.preferences.PreferenceConfiguration;
import com.clue.launcher.HostPicker;
import com.clue.net.LaunchModes;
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
    private com.clue.launcher.LauncherHome home;
    private FrameLayout launcherRoot;
    // CLUE: the PC is unreachable (asleep or off), and a wake was sent
    private boolean pcAsleep, pcWaking;
    // CLUE: not known yet whether the PC is on: from opening until the service first says (Home
    // shows "Checking…" instead of showing a sleeping PC online)
    private boolean pcChecking = true;
    private boolean sleepPermitted;
    private com.clue.launcher.LauncherStore store; // CLUE: what the launcher keeps for this PC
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
    // CLUE: counts the service's answers (online or offline), so a reset it answers at once shows nothing
    private volatile int pcAnswers;
    private static final int CHECKING_AFTER_MS = 400;
    // CLUE: Sleep and the native power actions were asked while the PC was online and reachable.
    // Asked too early (a cold start, before the first poll finds the PC's address) the question
    // fails, so the first online update asks again.
    private volatile boolean powerAskedOnline;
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
                        // CLUE: the PC was removed: the PCs page
                        runOnUiThread(() -> toPcsPage(uuidString));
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
                        runOnUiThread(() -> toPcsPage(uuidString)); // CLUE: as above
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
                    // CLUE: on the UI thread, after the cached list above (also posted there), where
                    // onPause stops them; from this thread they could start after a pause and stay on
                    runOnUiThread(AppView.this::startComputerUpdates);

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
                    powerAskedOnline = false; // CLUE: ask again once it answers
                    pcAnswers++; // CLUE: an answer (see the UNKNOWN case below)
                    AppView.this.runOnUiThread(() -> setPcAsleep(true));
                    return;
                }

                if (details.state == ComputerDetails.State.UNKNOWN) {
                    // CLUE: its state was reset (back after 30 s away, or the network changed):
                    // "Checking…" until it answers, instead of the state from before. Only if it
                    // hasn't answered in CHECKING_AFTER_MS: an online PC answers at once, and
                    // flashing "Checking…" on every return from a stream would be noise.
                    final int answers = pcAnswers;
                    launcherRoot.postDelayed(() -> {
                        if (pcAnswers == answers && !isFinishing()) {
                            setPcChecking();
                        }
                    }, CHECKING_AFTER_MS);
                } else {
                    pcAnswers++; // a lost increment between two polling threads only delays "Checking…"
                }

                // CLUE: a PC on its way to sleep or off is reported offline by the service itself
                // (ComputerManagerBinder.markLeaving), for every screen
                if (details.state == ComputerDetails.State.ONLINE) {
                    seenOnline = true; // CLUE
                    AppView.this.runOnUiThread(() -> {
                        setPcAsleep(false);
                        refreshHostLibrary(); // the host is reachable now
                        refreshHostUpdate(); // CLUE
                        if (!powerAskedOnline) {
                            refreshSleepAction(); // CLUE: the earlier question had no address yet
                        }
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
                            toPcsPage(uuidString); // CLUE: where it can be paired again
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

        // CLUE: the system back (gesture or button) never finishes the launcher, which would
        // uncover PcView; pages and menus register their own callbacks above this one
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::launcherBack);
        }

        shortcutHelper = new ShortcutHelper(this);

        UiHelper.setLocale(this);

        // CLUE: the redesigned launcher is built in code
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

        // CLUE: favourites, play history, searches and hidden apps, in the same files as before
        store = new com.clue.launcher.LauncherStore(getSharedPreferences(LAUNCHER_PREFS, MODE_PRIVATE),
                getSharedPreferences(HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE), uuidString);
        hiddenAppIds.addAll(store.hiddenAppIds());

        String computerName = getIntent().getStringExtra(NAME_EXTRA);

        setTitle(computerName);
        setupLauncher(computerName); // CLUE
        // CLUE: full screen from the first frame, so the layout never shifts when the bars go; and
        // no first frame until the cached library is in (at most 700 ms), so a start never shows an
        // empty Home that then fills in
        com.clue.launcher.ClueScreen.applyImmersive(this);
        home.setInstant(true);
        com.clue.launcher.ClueScreen.holdFirstFrame(this, 700,
                () -> launcherReady, () -> home.setInstant(false));

        // CLUE: this is now the last host; the chip in the top bar switches to another one
        HostPicker.setLastHost(this, uuidString);

        // Bind to the computer manager service
        bindService(new Intent(this, ComputerManagerService.class), serviceConnection,
                Service.BIND_AUTO_CREATE);
    }

    // CLUE: Rubylight renumbers a game when its cover changes (the id is a CRC32 of UUID and cover); its
    // UUID stays. Moves what this device saved under the old id to the new one (AppIdMoves) before
    // the grid below drops the old app and adds the new one.
    private void clueFollowRenumberedApps(List<NvApp> apps) {
        if (uuidString == null) {
            return;
        }
        android.content.SharedPreferences launcherPrefs = getSharedPreferences(LAUNCHER_PREFS, MODE_PRIVATE);
        java.util.Map<String, Integer> known = com.clue.launcher.AppIdMoves.known(launcherPrefs, uuidString);
        java.util.Map<Integer, Integer> moves = com.clue.launcher.AppIdMoves.moves(known, apps);
        if (!moves.isEmpty()) {
            com.limelight.LimeLog.info("Apps renumbered by the host (old id to new id): " + moves);
            store.moveApps(moves);
            com.clue.defaults.GameOverrides.moveApps(this, uuidString, moves);
            hiddenAppIds.clear();
            hiddenAppIds.addAll(store.hiddenAppIds());
            appGridAdapter.updateHiddenApps(hiddenAppIds, false);
        }
        com.clue.launcher.AppIdMoves.remember(launcherPrefs, uuidString, known, apps);
    }

    private void updateHiddenApps(boolean hideImmediately) {
        store.saveHiddenAppIds(hiddenAppIds); // CLUE: LauncherStore writes the HiddenApps file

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
        // CLUE: an open game page shows the main settings, which Settings may have just changed
        if (launcherRoot != null) {
            com.clue.launcher.GamePage page = com.clue.launcher.GamePage.find(launcherRoot);
            if (page != null) {
                page.refreshMain();
            }
        }

        // Display a decoder crash notification if we've returned after a crash
        UiHelper.showDecoderCrashDialog(this);

        inForeground = true;
        startComputerUpdates();
        refreshSleepAction(); // CLUE
        refreshHostLibrary(); // CLUE
        refreshHostUpdate(); // CLUE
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

                    // Look through our current app list to tag the running app
                for (int i = 0; i < appGridAdapter.getCount(); i++) {
                    AppObject existingApp = (AppObject) appGridAdapter.getItem(i);

                    // There can only be one or zero apps running.
                    if (existingApp.isRunning &&
                            existingApp.app.getAppId() == details.runningGameId) {
                        // This app was running and still is, so we're done now
                        break; // CLUE: and Home is refreshed below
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

                // CLUE: Home once, with the running state of both the modes and the games: the
                // adapter's change rebuilds it, else refreshHome does (a running mode shows on its
                // card and in the hero). It used to rebuild before the loop and again after it.
                if (updated) {
                    appGridAdapter.notifyDataSetChanged();
                }
                else {
                    refreshHome();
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
                com.clue.launcher.LauncherItems.Modes split = com.clue.launcher.LauncherItems.split(fullAppList);
                List<NvApp> appList = split.apps;
                clueFollowRenumberedApps(appList); // CLUE: a game the host renumbered keeps its state
                desktopMode = split.desktop;
                secondScreenMode = split.secondScreen;
                mirrorMode = split.mirror;
                xboxMode = split.xbox;

                // First handle app updates and additions
                for (NvApp app : appList) {
                    boolean foundExistingApp = false;

                    // Try to update an existing app in the list first
                    // CLUE: among all apps: the shown list leaves hidden ones out, so a hidden app
                    // was added again on every list change
                    for (AppObject existingApp : appGridAdapter.allApps()) {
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
                // CLUE: hidden apps included (allApps is a copy, so removing while walking it is safe)
                for (AppObject existingApp : appGridAdapter.allApps()) {
                    boolean foundExistingApp = false;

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
                    }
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

    // CLUE: this library can't go on (its PC was removed, or is no longer paired): the PCs page
    // takes over, and leaving it opens another PC's library, never this one again
    private void toPcsPage(String failedUuid) {
        if (isFinishing()) {
            return;
        }
        PcView.openManagePcs(this, null, failedUuid);
        finish();
    }

    // CLUE: whether this PC can be woken from here (it has a wake address); when it can't, its
    // offline Home says so instead of offering Wake
    private boolean pcCanWake() {
        return computer == null || computer.macAddress != null;
    }

    private NvHTTP newHostConnection() throws IOException {
        return new NvHTTP(ServerHelper.getCurrentAddressFromComputer(computer), computer.httpsPort,
                managerBinder.getUniqueId(), computer.serverCert, PlatformBinding.getCryptoProvider(this));
    }

    // CLUE: "put the PC to sleep", from the PC chip's menu in the top bar. PcPower runs the host's
    // paired-client sleep protocol (Vibepollo/ClueHost, power-actions v1).
    private void refreshSleepAction() {
        if (computer == null || managerBinder == null || home == null) {
            return;
        }
        // Counts only when the PC is online with an address; otherwise the next online update asks again
        powerAskedOnline = computer.state == ComputerDetails.State.ONLINE && computer.activeAddress != null;
        com.clue.launcher.PcPower.querySleep(this, managerBinder, computer, ok -> {
            sleepPermitted = ok;
            updatePowerButton();
        });
        // CLUE: Restart, Shut down and Hibernate from the native API, and the PC's wake targets for Wake
        com.clue.launcher.NativePcActions.refresh(this, managerBinder, computer, offered -> updatePowerButton());
    }

    // CLUE: whether the PC's streaming app has an update this device may install (Rubylight's native
    // API, with Host control): asked off the UI thread once per launch, after the library shows.
    // Nothing shows for hosts without it, or when the answer is missing.
    private void refreshHostUpdate() {
        if (computer == null || managerBinder == null || home == null) {
            return;
        }
        showHostUpdate();
        com.clue.launcher.HostUpdateDialogs.check(this, managerBinder, computer, false, uuid -> showHostUpdate());
    }

    private void showHostUpdate() {
        if (computer == null || home == null) {
            return;
        }
        com.clue.net.HostUpdate u = com.clue.net.HostUpdate.known(computer.uuid);
        home.setHostUpdate(com.clue.launcher.HostUpdateDialogs.button(this, u), com.clue.launcher.HostUpdateDialogs.line(this, u));
    }

    // CLUE: what the host's own library says about each game (Rubylight's native API): its store,
    // whether it is installed, its own cover, and when it was last played, so Continue also lists
    // games started on the PC or from another client. Empty for hosts without the native API.
    private com.clue.net.NativeLibrary hostLibrary = com.clue.net.NativeLibrary.EMPTY;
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
            com.clue.net.NativeLibrary library;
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
                        com.clue.net.NativeLibrary.Game g = library.get(app.getUuid());
                        if (g != null && BuildConfig.DEBUG) {
                            LimeLog.info("Host library: " + app.getAppName() + " store=" + g.storeSource
                                    + " installed=" + g.installed + " cover=" + g.coverPath);
                        }
                    }
                }
                com.clue.net.NativeCovers.update(computer.uuid, uuids, library);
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
        // CLUE: from the power button, or the PC chip when the button is hidden
        View power = home.topBar().power();
        final View button = power.getVisibility() == View.VISIBLE ? power : home.topBar().host();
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
        // Quit first when an app is retained for Resume, and wait while the host tears it down
        com.clue.launcher.PcPower.sleep(this, managerBinder, computer, quitRunningApp, true, (message, accepted) -> {
            Toast.makeText(AppView.this, message, Toast.LENGTH_LONG).show();
            if (accepted) {
                pcLeaving(); // the launcher shows it asleep, with Wake
            }
        });
    }

    // CLUE: the redesigned launcher (design/mockups/option-1-v2-topbar.html). LauncherHome lays out
    // and animates Home and Library; this activity feeds it the host's modes and apps and runs the
    // actions. LauncherStore keeps the local favourites, history and searches (in ClueLauncher).
    private static final String LAUNCHER_PREFS = "ClueLauncher";

    private void setupLauncher(String computerName) {
        this.computerName = computerName;
        home = new com.clue.launcher.LauncherHome(this, launcherRoot, new com.clue.launcher.LauncherHome.Host() {
            @Override
            public void bindArt(com.clue.launcher.LauncherHome.Item it, ImageView art, TextView fallback) {
                if (appGridAdapter != null && it.payload instanceof AppObject) {
                    appGridAdapter.loadArt(((AppObject) it.payload).app, art, fallback);
                }
            }

            @Override
            public void play(com.clue.launcher.LauncherHome.Item it) {
                playItem(it);
            }

            @Override
            public void openPage(com.clue.launcher.LauncherHome.Item it, View from) {
                openItemPage(it, from);
            }

            @Override
            public void setFavourite(com.clue.launcher.LauncherHome.Item it, boolean favourite) {
                AppView.this.setFavourite(it, favourite);
            }

            @Override
            public void hide(com.clue.launcher.LauncherHome.Item it) {
                hideItem(it);
            }

            @Override
            public void quit(com.clue.launcher.LauncherHome.Item it) {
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
            public void powerMenu(View button) {
                openPowerMenu(button);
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

            @Override
            public void updateHost() {
                if (computer != null) {
                    int running = computer.runningGameId;
                    com.clue.launcher.HostUpdateDialogs.open(AppView.this, managerBinder, computer, running != 0,
                            running != 0 ? runningAppName(running) : null, uuid -> showHostUpdate());
                }
            }
        });
        home.setPc(computerName, false, false, true, pcChecking); // CLUE: checking until the PC answers
    }

    private void setFavourite(com.clue.launcher.LauncherHome.Item it, boolean favourite) {
        store.setFavourite(it.key(), favourite);
        refreshHome();
    }

    private void hideItem(com.clue.launcher.LauncherHome.Item it) {
        if (appGridAdapter != null && it.kind == com.clue.launcher.LauncherHome.KIND_APP) {
            if (it.hidden) {
                hiddenAppIds.remove(it.id);
            }
            else {
                hiddenAppIds.add(it.id);
            }
            updateHiddenApps(true);
        }
    }

    private static NvApp appOf(com.clue.launcher.LauncherHome.Item it) {
        return it.payload instanceof AppObject ? ((AppObject) it.payload).app : (NvApp) it.payload;
    }

    // Rebuilds what the launcher shows from the host's list, the favourites and the history;
    // LauncherItems builds the lists
    private void refreshHome() {
        if (home == null || isFinishing()) {
            return;
        }
        List<com.clue.launcher.LauncherHome.Item> modes = com.clue.launcher.LauncherItems.modes(
                desktopMode, xboxMode, secondScreenMode, mirrorMode, lastRunningAppId, this::getString);
        java.util.Map<String, Long> played = store.history();
        List<com.clue.launcher.LauncherHome.Item> library = new ArrayList<>();
        if (appGridAdapter != null) {
            for (int i = 0; i < appGridAdapter.getCount(); i++) {
                AppObject app = (AppObject) appGridAdapter.getItem(i);
                library.add(com.clue.launcher.LauncherItems.libraryItem(app.app, app, app.isRunning, app.isHidden,
                        hostLibrary.get(app.app.getUuid()), played));
            }
        }
        List<com.clue.launcher.LauncherHome.Item> recent = com.clue.launcher.LauncherItems.continueShelf(library);
        home.setItems(modes, recent, library, store.favourites());
    }

    // CLUE: the host accepted Sleep, Shut down or Hibernate: show the PC asleep now. The service keeps
    // it offline, here and on every other screen, while it still answers on its way down.
    private void pcLeaving() {
        if (managerBinder != null) {
            HostPicker.clearWaking(uuidString); // CLUE: not waking any more
            managerBinder.markLeaving(uuidString);
        }
        setPcAsleep(true);
    }

    private void setPcAsleep(boolean asleep) {
        if (home == null) {
            return;
        }
        boolean wasWaking = pcWaking;
        if (!asleep) {
            pcWaking = false;
        }
        else {
            // CLUE: "Waking…" ends when the wake failed or nothing answered in 90 s (HostPicker), so
            // Wake can be pressed again instead of staying stuck
            pcWaking = pcWaking && computer != null && HostPicker.isWaking(computer);
            if (blockingLoadSpinner != null) {
                // CLUE: no cached library and the PC doesn't answer: the list can't arrive, so show
                // its unreachable Home (Wake, or why it can't be woken) instead of waiting on it
                blockingLoadSpinner.dismiss();
                blockingLoadSpinner = null;
            }
        }
        boolean wasChecking = pcChecking;
        pcChecking = false; // CLUE: the service has said
        if (asleep != pcAsleep || !asleep || wasWaking != pcWaking || wasChecking) {
            pcAsleep = asleep;
            home.setPc(computerName, pcAsleep, pcWaking, pcCanWake(), false);
            updatePowerButton(); // CLUE: no power actions for a PC that is asleep
        }
        updatePageState();
    }

    // CLUE: the service reset the PC's state (it just started, or the network changed): Home says
    // "Checking…" until the PC answers or a poll fails. A wake in progress keeps showing "Waking…".
    private void setPcChecking() {
        if (home == null || pcChecking || pcWaking) {
            return;
        }
        pcChecking = true;
        pcAsleep = false;
        home.setPc(computerName, false, false, pcCanWake(), true);
        updatePowerButton();
        updatePageState();
    }

    private void updatePageState() {
        com.clue.launcher.GamePage page = com.clue.launcher.GamePage.find(launcherRoot);
        if (page != null) {
            int before = page.pcState();
            int now = pcPageState();
            page.setPcState(now);
            // CLUE: the session actions are asked while the PC answers; asked when the page opened on
            // a sleeping PC, they came only after reopening it, and stayed offered once it slept
            if (now != before) {
                if (now == com.clue.launcher.GamePage.PC_ONLINE) {
                    loadSessionActions(page, page.item().appId);
                } else {
                    page.setSessionActions(null);
                }
            }
        }
    }

    private void wakePc() {
        if (computer == null || pcWaking) {
            return;
        }
        if (!pcCanWake()) {
            // CLUE: say why instead of sending a wake that can't arrive
            Toast.makeText(this, getString(R.string.clue_pc_cant_wake, computerName), Toast.LENGTH_LONG).show();
            return;
        }
        pcWaking = true; // CLUE: the wake resets its state in the service, so its next answer counts
        home.setPc(computerName, pcAsleep, true, true);
        updatePageState();
        HostPicker.wake(this, computer, () -> {
            if (managerBinder != null) {
                managerBinder.invalidateStateForComputer(uuidString);
            }
        });
    }

    // Starts (or resumes) an item; another running app is quit first, after asking
    private void playItem(com.clue.launcher.LauncherHome.Item it) {
        if (pcChecking) {
            return; // CLUE: nothing to start until the PC answers; Home says "Checking…"
        }
        if (pcAsleep) {
            wakePc();
            return;
        }
        final NvApp app = appOf(it);
        if (app == null || computer == null || managerBinder == null) {
            return;
        }
        Runnable start = () -> {
            if (it.kind == com.clue.launcher.LauncherHome.KIND_APP) {
                store.recordPlayed(it.key());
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
    private void openItemPage(com.clue.launcher.LauncherHome.Item it, View from) {
        if (com.clue.launcher.GamePage.find(launcherRoot) != null) {
            return;
        }
        final NvApp app = appOf(it);
        if (app == null) {
            return;
        }
        com.clue.launcher.GamePage.Item page = new com.clue.launcher.GamePage.Item();
        page.kind = it.kind == com.clue.launcher.LauncherHome.KIND_MODE ? com.clue.launcher.GamePage.KIND_MODE : com.clue.launcher.GamePage.KIND_GAME;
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
        // CLUE: the PC takes a per-launch display choice and scale (com.clue.net.HostDisplayChoice)
        page.hostDisplay = computer != null && computer.hostDisplayChoice;
        if (it.lastPlayed > 0) {
            page.lastPlayed = android.text.format.DateUtils.getRelativeTimeSpanString(it.lastPlayed,
                    System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString();
        }
        final Bitmap cover = coverOf(from);
        if (cover != null) {
            page.cover = new BitmapDrawable(getResources(), cover);
        }
        final com.clue.launcher.GamePage opened = com.clue.launcher.GamePage.open(this, launcherRoot, from, page, new com.clue.launcher.GamePage.Callbacks() {
            // CLUE: Rubylight's session actions (End session, Close game, Continue here)
            @Override
            public void onSessionAction(com.clue.launcher.GamePage.Item item, String action) {
                runSessionAction(it, action);
            }

            @Override
            public void onPlay(com.clue.launcher.GamePage.Item item) {
                playItem(it);
            }

            @Override
            public void onWake(com.clue.launcher.GamePage.Item item) {
                wakePc();
            }

            @Override
            public void onFavourite(com.clue.launcher.GamePage.Item item, boolean favourite) {
                setFavourite(it, favourite);
            }

            @Override
            public void onHide(com.clue.launcher.GamePage.Item item) {
                hideItem(it);
            }

            @Override
            public void onCreateShortcut(com.clue.launcher.GamePage.Item item) {
                if (computer == null || !shortcutHelper.createPinnedGameShortcut(computer, app, cover)) {
                    Toast.makeText(AppView.this, getResources().getString(R.string.unable_to_pin_shortcut), Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onStorePage(com.clue.launcher.GamePage.Item item) {
                // Only offered with a host library API, which this client does not read yet
            }

            @Override
            public void onControllerSettings(com.clue.launcher.GamePage.Item item) {
                com.clue.settings.ClueSettingsPage.startAt("controller");
                startActivity(settingsIntent()); // CLUE: with the PC chip's state
            }

            @Override
            public void onClosed(com.clue.launcher.GamePage.Item item) {
                // CLUE: Home was rebuilt while the page was open, so its tile is a new view: focus
                // goes back to the same item there, not to the first button on screen
                if (from == null || !from.isAttachedToWindow()) {
                    home.focusContent();
                }
            }
        });
        loadSessionActions(opened, it.id);
    }

    // CLUE: what the host's session lets this device do with this item (com.clue.net.HostSession),
    // asked once when its page opens, off the UI thread. Hosts without the native API answer
    // nothing and the page offers nothing extra.
    private void loadSessionActions(final com.clue.launcher.GamePage opened, final int appId) {
        if (opened == null || computer == null || managerBinder == null || pcAsleep || pcChecking) {
            return;
        }
        new Thread(() -> {
            java.util.List<String> offers;
            try {
                final NvHTTP h = newHostConnection();
                com.clue.net.HostSession.Snapshot s = com.clue.net.HostSession.read(h::nativeApi);
                offers = com.clue.net.HostSession.offersFor(s.features, s.session, appId);
            } catch (IOException | RuntimeException e) {
                return;
            }
            final java.util.List<String> result = offers;
            runOnUiThread(() -> opened.setSessionActions(result));
        }, "clue-session-read").start();
    }

    // CLUE: runs a confirmed session action off the UI thread. Continue here then resumes the game
    // as Play does; End session and Close game refresh the PC's state.
    private void runSessionAction(final com.clue.launcher.LauncherHome.Item it, final String action) {
        if (computer == null || managerBinder == null) {
            return;
        }
        new Thread(() -> {
            com.clue.net.HostSession.Result r;
            try {
                final NvHTTP h = newHostConnection();
                r = com.clue.net.HostSession.run(h::nativeApi, action);
            } catch (IOException | RuntimeException e) {
                r = null;
            }
            final com.clue.net.HostSession.Result result = r;
            runOnUiThread(() -> {
                if (result != null && result.done) {
                    if (com.clue.net.HostSession.CONTINUE_HERE.equals(action)) {
                        playItem(it);
                        return;
                    }
                    Toast.makeText(AppView.this, getString(R.string.clue_gp_session_done), Toast.LENGTH_SHORT).show();
                } else {
                    String msg = result != null && result.message != null ? result.message
                            : getString(R.string.clue_gp_session_failed, computerName);
                    Toast.makeText(AppView.this, msg, Toast.LENGTH_LONG).show();
                }
                if (poller != null) {
                    poller.pollNow();
                }
            });
        }, "clue-session-action").start();
    }

    private int pcPageState() {
        return pcChecking ? com.clue.launcher.GamePage.PC_CHECKING // CLUE
                : !pcAsleep ? com.clue.launcher.GamePage.PC_ONLINE
                : pcWaking ? com.clue.launcher.GamePage.PC_WAKING
                : pcCanWake() ? com.clue.launcher.GamePage.PC_ASLEEP : com.clue.launcher.GamePage.PC_OFFLINE;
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
        home.topBar().leave(com.clue.launcher.TopBar.SETTINGS, null, false,
                () -> startActivityForResult(settingsIntent(), SETTINGS_REQUEST)); // CLUE: with the PC chip's state
    }

    private static final int SETTINGS_REQUEST = 41;

    // CLUE: Settings' PC chip shows this PC as the top bar does here; without these it always showed
    // the PC online
    private Intent settingsIntent() {
        return new Intent(this, com.limelight.preferences.StreamSettings.class)
                .putExtra(com.clue.settings.ClueSettingsPage.EXTRA_HOST_NAME, computerName)
                .putExtra(com.clue.settings.ClueSettingsPage.EXTRA_HOST_STATE, pcChecking ? com.clue.launcher.TopBar.HOST_CHECKING
                        : !pcAsleep ? com.clue.launcher.TopBar.HOST_ONLINE
                        : pcCanWake() ? com.clue.launcher.TopBar.HOST_ASLEEP : com.clue.launcher.TopBar.HOST_OFFLINE);
    }

    // CLUE: Settings left for Home or Library from its top bar: that tab is shown before onResume,
    // where the pill finishes its glide and the page rises
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SETTINGS_REQUEST && resultCode == RESULT_OK && data != null && home != null) {
            home.showTab(data.getIntExtra(com.limelight.preferences.StreamSettings.EXTRA_TAB, com.clue.launcher.TopBar.HOME));
        }
    }

    // Search (X or the top bar's button): a step-out with Search and the recent searches
    private void openSearchMenu(View anchor) {
        List<com.clue.launcher.LauncherHome.MenuRow> rows = new ArrayList<>();
        rows.add(new com.clue.launcher.LauncherHome.MenuRow(R.drawable.clue_ic_search, getString(R.string.clue_search_row),
                getString(R.string.clue_search_row_sub), this::showSearch));
        for (String q : store.recentSearches()) {
            rows.add(new com.clue.launcher.LauncherHome.MenuRow(R.drawable.clue_ic_history, q,
                    getString(R.string.clue_search_recent), () -> home.setQuery(q)));
        }
        home.menu(anchor, rows, 330);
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
            store.rememberSearch(home.query());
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
        List<com.clue.launcher.LauncherHome.MenuRow> rows = new ArrayList<>();
        rows.add(new com.clue.launcher.LauncherHome.MenuRow(R.drawable.clue_ic_monitor, computerName,
                getString(pcAsleep ? (!pcCanWake() ? R.string.clue_pc_offline_no_wake
                        : pcWaking ? R.string.clue_waking_pc : R.string.clue_pc_asleep_wake)
                        : pcChecking ? R.string.clue_chip_checking : R.string.clue_pc_online_this, // CLUE: checking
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
            // CLUE: an offline PC can't say; its stored certificate means this client paired with it
            boolean paired = online ? pc.pairState == PairingManager.PairState.PAIRED : pc.serverCert != null;
            int sub;
            Runnable action;
            if (online && paired) {
                sub = R.string.clue_pc_online_other;
                action = () -> switchTo(pc);
            }
            else if (online) {
                // CLUE: paired on the PCs page (its PIN dialog)
                sub = R.string.clue_pc_not_paired;
                action = () -> PcView.openManagePcs(AppView.this, pc.uuid, null);
            }
            else if (pc.macAddress != null && paired) {
                sub = R.string.clue_pc_asleep_wake;
                action = () -> HostPicker.wake(AppView.this, pc, () -> {
                    if (managerBinder != null) {
                        managerBinder.invalidateStateForComputer(pc.uuid);
                    }
                });
            }
            else if (paired) {
                // CLUE: no wake address: its own Home, offline, says why it can't be woken
                sub = R.string.clue_pc_offline;
                action = () -> switchTo(pc);
            }
            else {
                // CLUE: it can't be paired until it answers; the PCs page lists it
                sub = R.string.clue_pc_offline_unpaired;
                action = this::openManagePcs;
            }
            rows.add(new com.clue.launcher.LauncherHome.MenuRow(R.drawable.clue_ic_monitor, pc.name, getString(sub), action));
        }
        // CLUE: Sleep, Restart, Shut down and Hibernate live in the power button's menu (openPowerMenu)
        // CLUE: the way back to hidden games (the old host menu's "View all apps")
        if (showHiddenApps || !hiddenAppIds.isEmpty()) {
            rows.add(new com.clue.launcher.LauncherHome.MenuRow(R.drawable.clue_ic_lock,
                    getString(R.string.clue_show_hidden),
                    getResources().getQuantityString(R.plurals.clue_hidden_count, hiddenAppIds.size(), hiddenAppIds.size()),
                    showHiddenApps, () -> launcherRoot.post(this::toggleShowHidden)));
        }
        rows.add(new com.clue.launcher.LauncherHome.MenuRow(R.drawable.clue_ic_computer, getString(R.string.clue_manage_pcs), null,
                this::openManagePcs));
        home.menu(chip, rows, 310);
    }

    // CLUE: the power button's rows: Sleep (power-actions v1), then Restart, Shut down and Hibernate
    // from the native API; each confirms before it is sent. Empty while the PC is asleep.
    private List<com.clue.launcher.LauncherHome.MenuRow> powerRows() {
        List<com.clue.launcher.LauncherHome.MenuRow> rows = new ArrayList<>();
        if (pcAsleep || pcChecking || computer == null) { // CLUE: nor before it answers
            return rows;
        }
        if (sleepPermitted) {
            rows.add(new com.clue.launcher.LauncherHome.MenuRow(R.drawable.clue_ic_sleep, getString(R.string.launcher_sleep_pc),
                    null, () -> launcherRoot.post(this::confirmSleep)));
        }
        for (final com.clue.net.NativePower.Action a : com.clue.launcher.NativePcActions.offered(computer.uuid)) {
            rows.add(new com.clue.launcher.LauncherHome.MenuRow(com.clue.launcher.NativePcActions.icon(a),
                    com.clue.launcher.NativePcActions.label(this, a), null,
                    () -> launcherRoot.post(() -> com.clue.launcher.NativePcActions.run(this, managerBinder, computer, a,
                            done -> {
                                if (done != com.clue.net.NativePower.Action.RESTART) {
                                    pcLeaving(); // show it asleep, with Wake
                                }
                            }))));
        }
        return rows;
    }

    private void openPowerMenu(View button) {
        List<com.clue.launcher.LauncherHome.MenuRow> rows = powerRows();
        if (!rows.isEmpty()) {
            home.menu(button, rows, 280);
        }
    }

    // CLUE: the power button shows while the PC offers this device at least one action
    private void updatePowerButton() {
        if (home != null) {
            home.topBar().setPowerShown(!powerRows().isEmpty());
        }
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
        boolean back = event.getKeyCode() == KeyEvent.KEYCODE_BACK || event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_B;
        if (back && event.getAction() == KeyEvent.ACTION_DOWN) {
            backPressUnclaimed = false; // CLUE: a new press (see below)
        }
        // CLUE: an open step-out (sleep confirm, PC menu, item menus) takes Back and the first key
        if (com.clue.ui.StepOut.dispatchKey(launcherRoot, event)) {
            return true;
        }
        // CLUE: an open game page takes the controller until it closes
        if (com.clue.launcher.GamePage.dispatchKey(launcherRoot, event)) {
            return true;
        }
        // CLUE: on API 33+ only the Back key's press comes here; its release goes to the back
        // callbacks (launcherBack, pages, menus). Acting on the press too would take two steps
        // for one Back (Library -> Home on the press, then leave on the release).
        if (Build.VERSION.SDK_INT >= 33 && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            return true;
        }
        if (home != null && home.handleKey(event)) {
            return true;
        }
        // CLUE: a Back or B press that the launcher left alone from its start (Home, from its own
        // tab) leaves Clue; finishing would uncover PcView, which has no screen of its own. The
        // release of a press whose start went from Library to Home is not a new Back.
        if (back) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                backPressUnclaimed = true;
            } else if (event.getAction() == KeyEvent.ACTION_UP && backPressUnclaimed && !event.isCanceled()) {
                backPressUnclaimed = false;
                launcherBack();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean backPressUnclaimed; // CLUE: the current Back/B press began with nothing taking it

    // CLUE: Back with no page or menu open: the Library tab goes to Home, Home leaves Clue
    private void launcherBack() {
        if (home != null && home.tab() != com.clue.launcher.TopBar.HOME) {
            home.goTab(com.clue.launcher.TopBar.HOME, false);
            return;
        }
        moveTaskToBack(true);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // CLUE: full-screen launcher
        if (hasFocus) {
            com.clue.launcher.ClueScreen.applyImmersive(this);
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
