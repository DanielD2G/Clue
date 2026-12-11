package com.limelight;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.UnknownHostException;

import com.limelight.binding.PlatformBinding;
import com.limelight.binding.crypto.AndroidCryptoProvider;
import com.limelight.computers.ComputerManagerListener;
import com.limelight.computers.ComputerManagerService;
import com.limelight.grid.PcGridAdapter;
import com.limelight.grid.assets.DiskAssetLoader;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.nvstream.wol.WakeOnLanSender;
import com.limelight.preferences.AddComputerManually;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamSettings;
import com.clue.launcher.CoverCarousel;
import com.clue.launcher.ClueRail;
import com.clue.launcher.HostPicker;
import com.clue.launcher.LauncherUi;
import com.limelight.utils.Dialog;
import com.limelight.utils.HelpLauncher;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.UiHelper;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.preference.PreferenceManager;
import android.view.ContextMenu;
import android.graphics.drawable.Drawable;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.View.OnClickListener;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.AdapterView.OnItemClickListener;
import android.widget.RelativeLayout;
import android.widget.Toast;
import android.widget.AdapterView.AdapterContextMenuInfo;

import org.xmlpull.v1.XmlPullParserException;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class PcView extends Activity { // CLUE: the launcher carousel replaces the AdapterFragment grid
    // CLUE: console-style launcher (Computers tab)
    private LauncherUi launcherUi;
    private CoverCarousel carousel;
    private int lastSelection;
    private PcGridAdapter pcGridAdapter;
    private ShortcutHelper shortcutHelper;
    private ComputerManagerService.ComputerManagerBinder managerBinder;
    private boolean freezeUpdates, runningPolling, inForeground, completeOnCreateCalled;
    private boolean autoOpenLastHost; // CLUE
    private boolean forwardingToLibrary; // CLUE: this screen is opening the library on start
    public static final String EXTRA_HOST_UUID = "com.clue.HostUuid";
    public static final String EXTRA_HOST_OPTIONS = "com.clue.HostOptions";
    // A host action handed over from the Library (AppView), run once that host is listed
    private String pendingHostUuid;
    private boolean pendingHostOptions;
    // CLUE: a shortcut to a sleeping PC opens the host picker on it (one tap there wakes it)
    public static final String EXTRA_SHOW_HOST_PICKER = "com.clue.ShowHostPicker";
    private String pickerForUuid;
    // CLUE: the PCs page ("Manage PCs"); it lives here, with the PC actions. Another screen opens
    // it with openManagePcs(); B then goes back to the last host's library.
    public static final String EXTRA_MANAGE_PCS = "com.clue.ManagePcs";
    // With EXTRA_MANAGE_PCS: pair this PC on the page; leaving the page never opens this PC's
    // library (it failed: removed, or no longer paired)
    public static final String EXTRA_PAIR_PC = "com.clue.PairPc";
    public static final String EXTRA_AVOID_PC = "com.clue.AvoidPc";
    private boolean pendingManagePcs;
    private String pendingPairUuid, pendingAvoidUuid;
    private String pcsAvoid; // CLUE: see EXTRA_AVOID_PC
    private com.clue.launcher.PcsPage pcsPage;
    private boolean pcsExternal, pcsPicked;
    private boolean pcsRoot; // CLUE: the PCs page is the screen itself (LauncherRoute)
    private final java.util.ArrayList<View> pcsHidden = new java.util.ArrayList<>();
    private final java.util.HashSet<String> pcsCanSleep = new java.util.HashSet<>();
    // CLUE: the pairing PIN dialog, while pairing runs
    private android.app.AlertDialog pairDialog;
    // The PC that shortcut found offline: shown as such until this list hears its state
    private String shortcutOfflineUuid;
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

                    // Now make the binder visible
                    managerBinder = localBinder;

                    // Start updates
                    startComputerUpdates();

                    // Force a keypair to be generated early to avoid discovery delays
                    new AndroidCryptoProvider(PcView.this).getClientCertificate();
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

        // Only reinitialize views if completeOnCreate() was called
        // before this callback. If it was not, completeOnCreate() will
        // handle initializing views with the config change accounted for.
        // This is not prone to races because both callbacks are invoked
        // in the main thread.
        if (completeOnCreateCalled) {
            // CLUE: the new content view drops the PCs page; it opens again the same way
            boolean hadPage = pcsPage != null, external = pcsExternal, asScreen = pcsRoot;
            pcsPage = null;
            pcsHidden.clear();

            // Reinitialize views just in case orientation changed
            initializeViews();

            if (hadPage) {
                openPcsPage(findViewById(R.id.launcher_host), external, asScreen);
            }
        }
    }

    private final static int PAIR_ID = 2;
    private final static int WOL_ID = 4;
    private final static int DELETE_ID = 5;
    private final static int RESUME_ID = 6;
    private final static int QUIT_ID = 7;
    private final static int VIEW_DETAILS_ID = 8;
    private final static int FULL_APP_LIST_ID = 9;
    private final static int TEST_NETWORK_ID = 10;
    private final static int GAMESTREAM_EOL_ID = 11;

    private void initializeViews() {
        setContentView(R.layout.activity_launcher); // CLUE

        UiHelper.notifyNewRootView(this);
        com.clue.launcher.ClueScreen.applyImmersive(this); // CLUE: full screen from the first frame

        // Allow floating expanded PiP overlays while browsing PCs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setShouldDockBigOverlays(false);
        }

        // CLUE: write reference-hardware defaults (native resolution, 80 Mbps) first
        PreferenceConfiguration.applyClueFirstRunDefaults(this);
        // CLUE: then the knobs measurement scripts pass at launch (am start extras: pacing, presenter,
        // AAudio, async decode, bitrate, codec, fps, photon test, input drops)
        com.clue.measure.MeasurementKnobs.storeFromIntent(this, getIntent());

        // Set default preferences if we've never been run
        PreferenceManager.setDefaultValues(this, R.xml.preferences, false);

        // Set the correct layout for the PC grid
        pcGridAdapter.updateLayoutWithPreferences(this, PreferenceConfiguration.readPreferences(this));

        // CLUE: console-style launcher. Settings is a tab now; add PC and help sit in the top bar.
        // CLUE: PcView is the Library with no host open yet (there is no Computers page): the
        // computers are listed in the host picker at the top right, which also adds, pairs and
        // manages them. The tile row stays as the selection model, hidden.
        launcherUi = new LauncherUi(this, LauncherUi.TAB_LIBRARY, new LauncherUi.Host() {
            @Override
            public void onTabRequested(int tab) {
                if (tab == LauncherUi.TAB_LIBRARY) {
                    openSelectedLibrary();
                }
            }
        });
        launcherUi.setAction(R.id.action_search, false, null);
        launcherUi.setHint(R.id.hint_x, R.id.hint_x_label, null, null);
        launcherUi.setHint(R.id.hint_b, R.id.hint_b_label, null, null);
        launcherUi.setHint(R.id.hint_y, R.id.hint_y_label, getString(R.string.launcher_hint_options), new OnClickListener() {
            @Override
            public void onClick(View v) {
                openSelectedOptions();
            }
        });

        // CLUE: adding a PC is in the host picker (the hero's add button is gone with the hero)
        // CLUE: Help lives in the shared rail now; ClueRail wires it (and hides it on Fire TV)

        // CLUE: host picker, top right; the label fills in once the last host is polled
        HostPicker.setLabel(this, null);
        findViewById(R.id.launcher_host).setOnClickListener(v -> showHostPicker());

        // CLUE: the carousel replaces the upstream AdapterFragment grid
        carousel = launcherUi.getCarousel();
        carousel.setListener(new CoverCarousel.Listener() {
            @Override
            public void onSelectionChanged(int position) {
                if (position >= 0) {
                    lastSelection = position;
                }
                updateSelectionInfo();
            }

            @Override
            public void onItemActivated(int position) {
                activateComputer(position);
            }

            @Override
            public void onItemOptions(int position) {
                openSelectedOptions();
            }

            @Override
            public void onSelectedCoverChanged(int position, Drawable cover) {
            }

            @Override
            public void onMetricsChanged(CoverCarousel c) {
            }
        });
        registerForContextMenu(carousel);
        // CLUE: tile subtitle (address) and status badge
        carousel.setTileBinder(new CoverCarousel.TileBinder() {
            @Override
            public void bindTile(int position, View tile) {
                ComputerDetails details = ((ComputerObject) pcGridAdapter.getItem(position)).details;
                int badge;
                boolean muted = false;
                if (details.state == ComputerDetails.State.UNKNOWN) {
                    badge = R.string.launcher_chip_checking;
                    muted = true;
                }
                else if (details.state == ComputerDetails.State.OFFLINE) {
                    badge = R.string.launcher_chip_offline;
                    muted = true;
                }
                else if (details.pairState != PairState.PAIRED) {
                    badge = R.string.launcher_chip_unpaired;
                }
                else {
                    badge = details.runningGameId != 0 ? R.string.launcher_chip_in_game : R.string.launcher_chip_online;
                }
                String sub = details.activeAddress != null ? details.activeAddress.address :
                        details.state == ComputerDetails.State.OFFLINE ? getString(R.string.clue_home_sub_unreachable) : null;
                LauncherUi.bindTile(tile, null, sub, getString(badge), muted);
            }
        });
        carousel.setAdapter(pcGridAdapter);
        carousel.setSelection(lastSelection, false);
        // CLUE: the tile row is hidden; the host chip is the way in
        carousel.setVisibility(View.GONE);
        ClueRail.setNextFocusRight(this, R.id.launcher_host);
        findViewById(R.id.launcher_host).requestFocus();

        updateEmptyState();
        pcGridAdapter.notifyDataSetChanged();

        // CLUE: this old screen never shows; PcView opens a library or the PCs page instead
        // (LauncherRoute). Its views stay laid out, invisible: the host picker and the host menus
        // still anchor to the chip.
        android.view.ViewGroup root = findViewById(R.id.launcher_root);
        for (int i = 0; i < root.getChildCount(); i++) {
            root.getChildAt(i).setVisibility(View.INVISIBLE);
        }
    }

    // CLUE: launcher helpers
    private void updateEmptyState() {
        boolean none = pcGridAdapter.getCount() == 0;
        launcherUi.setEmpty(getString(none ? R.string.launcher_searching : R.string.launcher_home_choose), none);
    }

    private void updateSelectionInfo() {
        // CLUE: this page only asks for a host (A opens the picker)
        launcherUi.setHint(R.id.hint_y, R.id.hint_y_label, null, null);
        launcherUi.setHint(R.id.hint_a, R.id.hint_a_label, getString(R.string.launcher_host_choose), v -> showHostPicker());
    }

    private void activateComputer(int position) {
        if (position < 0) {
            return;
        }
        openPc(((ComputerObject) pcGridAdapter.getItem(position)).details);
    }

    // CLUE: what picking a PC opens (LauncherRoute.pick): a paired PC's own library whatever its
    // state (asleep or offline, it shows that state over its cached games), else the PCs page,
    // pairing it there when it answers. True when a library opened.
    private boolean openPc(ComputerDetails d) {
        boolean online = d.state == ComputerDetails.State.ONLINE;
        boolean paired = online ? d.pairState == PairState.PAIRED : d.serverCert != null;
        switch (com.clue.launcher.LauncherRoute.pick(online, paired)) {
            case com.clue.launcher.LauncherRoute.LIBRARY:
                if (online) {
                    doAppList(d, false, false);
                    return managerBinder != null;
                }
                return openLibraryNow(d.uuid);
            case com.clue.launcher.LauncherRoute.PAIR:
                openPcsPage(findViewById(R.id.launcher_host), true);
                doPair(d);
                return false;
            default:
                openPcsPage(findViewById(R.id.launcher_host), true);
                return false;
        }
    }

    private void openSelectedOptions() {
        if (carousel.getSelection() >= 0) {
            openHostMenu(carousel.getSelection());
        }
    }

    private void openSelectedLibrary() {
        // CLUE: the Library tab is the last paired host's library, asleep or offline too (it shows
        // that state); with no paired PC, the PCs page is the screen
        if (!openLibraryNow(com.clue.launcher.LauncherRoute.libraryHost(HostPicker.getLastHost(this), pairedPcIds()))) {
            showPcsPageIfEmpty();
        }
    }

    // CLUE: the Settings rail's Library entry comes back here asking for the Library tab
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.getIntExtra(com.limelight.preferences.StreamSettings.EXTRA_LAUNCHER_TAB, -1)
                == com.clue.launcher.LauncherUi.TAB_LIBRARY) {
            openSelectedLibrary();
        }
        // CLUE: a host action from the Library's picker
        takeHostAction(intent);
        if (pendingHostUuid != null && completeOnCreateCalled) {
            runPendingHostAction();
        }
        runPendingManagePcs(); // CLUE
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // CLUE: once the user starts navigating, don't jump to the last host's library on them
        autoOpenLastHost = false;
        // CLUE: an open step-out (host picker, menus) takes Back and the first key
        if (com.clue.ui.StepOut.dispatchKey(findViewById(R.id.launcher_root), event)) {
            return true;
        }
        // CLUE: then the PCs page, while it is open (B, Y, and LB/RB stop there)
        if (com.clue.launcher.PcsPage.dispatchKey(findViewById(R.id.launcher_root), event)) {
            return true;
        }
        // CLUE: shoulder buttons switch launcher tabs
        if (launcherUi != null && launcherUi.handleKeyEvent(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        autoOpenLastHost = false; // CLUE: same as for keys
        return super.dispatchTouchEvent(event);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // CLUE: full-screen launcher
        if (hasFocus && launcherUi != null) {
            launcherUi.applyImmersive();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Assume we're in the foreground when created to avoid a race
        // between binding to CMS and onResume()
        inForeground = true;

        // CLUE: this screen is a router (LauncherRoute). A start that asks for no PC task goes
        // straight to a paired PC's library, whatever the intent's action: launcher shortcuts and
        // recreated tasks come without ACTION_MAIN. The library fills from its cached app list, so
        // nothing shows first; with no paired PC, onResume shows the PCs page.
        String libraryHost = com.clue.launcher.LauncherRoute.libraryHost(HostPicker.getLastHost(this), pairedPcIds());
        int route = com.clue.launcher.LauncherRoute.start(savedInstanceState != null, hasPcTask(getIntent()), libraryHost);
        autoOpenLastHost = route == com.clue.launcher.LauncherRoute.LIBRARY;
        takeHostAction(getIntent());

        if (autoOpenLastHost && openLibraryNow(libraryHost)) {
            autoOpenLastHost = false;
            forwardingToLibrary = true;
            com.clue.launcher.ClueScreen.holdFirstFrame(this, 1500,
                    () -> !forwardingToLibrary, null);
        }

        // Create a GLSurfaceView to fetch GLRenderer unless we have
        // a cached result already.
        final GlPreferences glPrefs = GlPreferences.readPreferences(this);
        if (!glPrefs.savedFingerprint.equals(Build.FINGERPRINT) || glPrefs.glRenderer.isEmpty()) {
            GLSurfaceView surfaceView = new GLSurfaceView(this);
            surfaceView.setRenderer(new GLSurfaceView.Renderer() {
                @Override
                public void onSurfaceCreated(GL10 gl10, EGLConfig eglConfig) {
                    // Save the GLRenderer string so we don't need to do this next time
                    glPrefs.glRenderer = gl10.glGetString(GL10.GL_RENDERER);
                    glPrefs.savedFingerprint = Build.FINGERPRINT;
                    glPrefs.writePreferences();

                    LimeLog.info("Fetched GL Renderer: " + glPrefs.glRenderer);

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            completeOnCreate();
                        }
                    });
                }

                @Override
                public void onSurfaceChanged(GL10 gl10, int i, int i1) {
                }

                @Override
                public void onDrawFrame(GL10 gl10) {
                }
            });
            setContentView(surfaceView);
        }
        else {
            LimeLog.info("Cached GL Renderer: " + glPrefs.glRenderer);
            completeOnCreate();
        }
    }

    private void completeOnCreate() {
        completeOnCreateCalled = true;

        shortcutHelper = new ShortcutHelper(this);

        UiHelper.setLocale(this);

        // Bind to the computer manager service
        bindService(new Intent(PcView.this, ComputerManagerService.class), serviceConnection,
                Service.BIND_AUTO_CREATE);

        pcGridAdapter = new PcGridAdapter(this, PreferenceConfiguration.readPreferences(this));

        initializeViews();
        showPcsPageIfEmpty(); // CLUE: when there is no library to forward to
    }

    private void startComputerUpdates() {
        // Only allow polling to start if we're bound to CMS, polling is not already running,
        // and our activity is in the foreground.
        if (managerBinder != null && !runningPolling && inForeground) {
            freezeUpdates = false;
            managerBinder.startPolling(new ComputerManagerListener() {
                @Override
                public void notifyComputerUpdated(final ComputerDetails details) {
                    if (!freezeUpdates) {
                        PcView.this.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                updateComputer(details);
                            }
                        });

                        // Add a launcher shortcut for this PC (off the main thread to prevent ANRs)
                        if (details.pairState == PairState.PAIRED) {
                            shortcutHelper.createAppViewShortcutForOnlineHost(details);
                        }
                    }
                }
            });
            runningPolling = true;
        }
    }

    private void stopComputerUpdates(boolean wait) {
        if (managerBinder != null) {
            if (!runningPolling) {
                return;
            }

            freezeUpdates = true;

            managerBinder.stopPolling();

            if (wait) {
                managerBinder.waitForPollingStopped();
            }

            runningPolling = false;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        if (managerBinder != null) {
            unbindService(serviceConnection);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        com.clue.launcher.ClueRail.onResume(this); // CLUE: the rail finishes its glide; a page opened from it fades in

        // Display a decoder crash notification if we've returned after a crash
        UiHelper.showDecoderCrashDialog(this);

        inForeground = true;
        startComputerUpdates();
        runPendingManagePcs(); // CLUE
        showPcsPageIfEmpty(); // CLUE
    }

    // CLUE: this screen in front with nothing on it (no PC paired yet, or the library closed
    // under it) shows the PCs page as the screen itself; B there leaves Clue
    private void showPcsPageIfEmpty() {
        if (!completeOnCreateCalled || !inForeground || forwardingToLibrary || pendingManagePcs || isFinishing()
                || com.clue.launcher.PcsPage.find(findViewById(R.id.launcher_root)) != null) {
            return;
        }
        openPcsPage(findViewById(R.id.launcher_host), true, true);
    }

    // CLUE: Back where nothing is left to close leaves Clue, like the home screen's apps
    private void leaveClue() {
        moveTaskToBack(true);
    }

    @Override
    protected void onPause() {
        super.onPause();

        inForeground = false;
        stopComputerUpdates(false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        forwardingToLibrary = false; // CLUE: the library is in front now

        Dialog.closeDialogs();
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
        if (menuInfo == null) {
            return; // CLUE: nothing selected in the launcher carousel
        }

        stopComputerUpdates(false);

        // Call superclass
        super.onCreateContextMenu(menu, v, menuInfo);
                
        AdapterContextMenuInfo info = (AdapterContextMenuInfo) menuInfo;
        ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(info.position);

        // Add a header with PC status details
        menu.clearHeader();
        String headerTitle = computer.details.name + " - ";
        switch (computer.details.state)
        {
            case ONLINE:
                headerTitle += getResources().getString(R.string.pcview_menu_header_online);
                break;
            case OFFLINE:
                menu.setHeaderIcon(R.drawable.ic_pc_offline);
                headerTitle += getResources().getString(R.string.pcview_menu_header_offline);
                break;
            case UNKNOWN:
                headerTitle += getResources().getString(R.string.pcview_menu_header_unknown);
                break;
        }

        menu.setHeaderTitle(headerTitle);

        // Inflate the context menu
        if (computer.details.state == ComputerDetails.State.OFFLINE ||
            computer.details.state == ComputerDetails.State.UNKNOWN) {
            menu.add(Menu.NONE, WOL_ID, 1, getResources().getString(R.string.pcview_menu_send_wol));
            menu.add(Menu.NONE, GAMESTREAM_EOL_ID, 2, getResources().getString(R.string.pcview_menu_eol));
        }
        else if (computer.details.pairState != PairState.PAIRED) {
            menu.add(Menu.NONE, PAIR_ID, 1, getResources().getString(R.string.pcview_menu_pair_pc));
        }
        else {
            if (computer.details.runningGameId != 0) {
                menu.add(Menu.NONE, RESUME_ID, 1, getResources().getString(R.string.applist_menu_resume));
                menu.add(Menu.NONE, QUIT_ID, 2, getResources().getString(R.string.applist_menu_quit));
            }

            menu.add(Menu.NONE, FULL_APP_LIST_ID, 4, getResources().getString(R.string.pcview_menu_app_list));
        }

        menu.add(Menu.NONE, TEST_NETWORK_ID, 5, getResources().getString(R.string.pcview_menu_test_network));
        menu.add(Menu.NONE, DELETE_ID, 6, getResources().getString(R.string.pcview_menu_delete_pc));
        menu.add(Menu.NONE, VIEW_DETAILS_ID, 7,  getResources().getString(R.string.pcview_menu_details));
    }

    @Override
    public void onContextMenuClosed(Menu menu) {
        // For some reason, this gets called again _after_ onPause() is called on this activity.
        // startComputerUpdates() manages this and won't actual start polling until the activity
        // returns to the foreground.
        startComputerUpdates();
    }

    private void doPair(final ComputerDetails computer) {
        if (computer.state == ComputerDetails.State.OFFLINE || computer.activeAddress == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.pair_pc_offline), Toast.LENGTH_SHORT).show();
            return;
        }
        if (managerBinder == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
            return;
        }

        Toast.makeText(PcView.this, getResources().getString(R.string.pairing), Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                NvHTTP httpConn;
                String message;
                boolean success = false;
                try {
                    // Stop updates and wait while pairing
                    stopComputerUpdates(true);

                    httpConn = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(computer),
                            computer.httpsPort, managerBinder.getUniqueId(), computer.serverCert,
                            PlatformBinding.getCryptoProvider(PcView.this));
                    if (httpConn.getPairState() == PairState.PAIRED) {
                        // Don't display any toast, but open the app list
                        message = null;
                        success = true;
                    }
                    else {
                        final String pinStr = PairingManager.generatePinString();

                        // CLUE: the PIN in the redesign's pairing dialog (PCs page), closed when pairing ends
                        runOnUiThread(() -> {
                            if (!isFinishing()) {
                                pairDialog = com.clue.launcher.PcsPage.showPairing(PcView.this, computer.name, pinStr);
                            }
                        });

                        PairingManager pm = httpConn.getPairingManager();

                        PairState pairState = pm.pair(httpConn.getServerInfo(true), pinStr);
                        if (pairState == PairState.PIN_WRONG) {
                            message = getResources().getString(R.string.pair_incorrect_pin);
                        }
                        else if (pairState == PairState.FAILED) {
                            if (computer.runningGameId != 0) {
                                message = getResources().getString(R.string.pair_pc_ingame);
                            }
                            else {
                                message = getResources().getString(R.string.pair_fail);
                            }
                        }
                        else if (pairState == PairState.ALREADY_IN_PROGRESS) {
                            message = getResources().getString(R.string.pair_already_in_progress);
                        }
                        else if (pairState == PairState.PAIRED) {
                            // Just navigate to the app view without displaying a toast
                            message = null;
                            success = true;

                            // Pin this certificate for later HTTPS use
                            managerBinder.getComputer(computer.uuid).serverCert = pm.getPairedCert();

                            // Invalidate reachability information after pairing to force
                            // a refresh before reading pair state again
                            managerBinder.invalidateStateForComputer(computer.uuid);
                        }
                        else {
                            // Should be no other values
                            message = null;
                        }
                    }
                } catch (UnknownHostException e) {
                    message = getResources().getString(R.string.error_unknown_host);
                } catch (FileNotFoundException e) {
                    message = getResources().getString(R.string.error_404);
                } catch (XmlPullParserException | IOException e) {
                    e.printStackTrace();
                    message = e.getMessage();
                }

                Dialog.closeDialogs();

                final String toastMessage = message;
                final boolean toastSuccess = success;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        // CLUE: pairing ended, so the PIN is no longer needed
                        if (pairDialog != null) {
                            if (pairDialog.isShowing()) {
                                pairDialog.dismiss();
                            }
                            pairDialog = null;
                        }
                        if (toastMessage != null) {
                            Toast.makeText(PcView.this, toastMessage, Toast.LENGTH_LONG).show();
                        }

                        if (toastSuccess) {
                            // Open the app list after a successful pairing attempt
                            doAppList(computer, true, false);
                        }
                        else {
                            // Start polling again if we're still in the foreground
                            startComputerUpdates();
                        }
                    }
                });
            }
        }).start();
    }

    private void doWakeOnLan(final ComputerDetails computer) {
        if (computer.state == ComputerDetails.State.ONLINE) {
            Toast.makeText(PcView.this, getResources().getString(R.string.wol_pc_online), Toast.LENGTH_SHORT).show();
            return;
        }

        if (computer.macAddress == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.wol_no_mac), Toast.LENGTH_SHORT).show();
            return;
        }

        // CLUE: one Wake-on-LAN, then "Waking…" (shared with the host picker) and a poll right away
        HostPicker.wake(this, computer, () -> {
            if (managerBinder != null) {
                managerBinder.invalidateStateForComputer(computer.uuid);
            }
            updateSelectionInfo();
        });
    }

    private void doAppList(ComputerDetails computer, boolean newlyPaired, boolean showHiddenGames) {
        if (computer.state == ComputerDetails.State.OFFLINE) {
            Toast.makeText(PcView.this, getResources().getString(R.string.error_pc_offline), Toast.LENGTH_SHORT).show();
            return;
        }
        if (managerBinder == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
            return;
        }

        Intent i = new Intent(this, AppView.class);
        i.putExtra(AppView.NAME_EXTRA, computer.name);
        i.putExtra(AppView.UUID_EXTRA, computer.uuid);
        i.putExtra(AppView.NEW_PAIR_EXTRA, newlyPaired);
        i.putExtra(AppView.SHOW_HIDDEN_APPS_EXTRA, showHiddenGames);
        startActivity(i);
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        AdapterContextMenuInfo info = (AdapterContextMenuInfo) item.getMenuInfo();
        final ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(info.position);
        switch (item.getItemId()) {
            case PAIR_ID:
                doPair(computer.details);
                return true;

            case WOL_ID:
                doWakeOnLan(computer.details);
                return true;

            case DELETE_ID:
                if (ActivityManager.isUserAMonkey()) {
                    LimeLog.info("Ignoring delete PC request from monkey");
                    return true;
                }
                UiHelper.displayDeletePcConfirmationDialog(this, computer.details, new Runnable() {
                    @Override
                    public void run() {
                        if (managerBinder == null) {
                            Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                            return;
                        }
                        removeComputer(computer.details);
                    }
                }, null);
                return true;

            case FULL_APP_LIST_ID:
                doAppList(computer.details, false, true);
                return true;

            case RESUME_ID:
                if (managerBinder == null) {
                    Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                    return true;
                }

                ServerHelper.doStart(this, new NvApp("app", computer.details.runningGameId, false), computer.details, managerBinder);
                return true;

            case QUIT_ID:
                if (managerBinder == null) {
                    Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                    return true;
                }

                // Display a confirmation dialog first
                UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
                    @Override
                    public void run() {
                        ServerHelper.doQuit(PcView.this, computer.details,
                                new NvApp("app", 0, false), managerBinder, null);
                    }
                }, null);
                return true;

            case VIEW_DETAILS_ID:
                Dialog.displayDialog(PcView.this, getResources().getString(R.string.title_details), computer.details.toString(), false);
                return true;

            case TEST_NETWORK_ID:
                ServerHelper.doNetworkTest(PcView.this);
                return true;

            case GAMESTREAM_EOL_ID:
                HelpLauncher.launchGameStreamEolFaq(PcView.this);
                return true;

            default:
                return super.onContextItemSelected(item);
        }
    }
    
    private void removeComputer(ComputerDetails details) {
        managerBinder.removeComputer(details);

        new DiskAssetLoader(this).deleteAssetsForComputer(details.uuid);

        // Delete hidden games preference value
        getSharedPreferences(AppView.HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE)
                .edit()
                .remove(details.uuid)
                .apply();

        // CLUE: and its place in the PC order, its per-game settings, and its card on the PCs page
        com.clue.launcher.PcPriority.forget(this, details.uuid);
        com.clue.defaults.GameOverrides.forgetPc(this, details.uuid);
        if (pcsPage != null) {
            pcsPage.remove(details.uuid);
        }

        for (int i = 0; i < pcGridAdapter.getCount(); i++) {
            ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(i);

            if (details.equals(computer.details)) {
                // Disable or delete shortcuts referencing this PC
                shortcutHelper.disableComputerShortcut(details,
                        getResources().getString(R.string.scut_deleted_pc));

                pcGridAdapter.removeComputer(computer);
                pcGridAdapter.notifyDataSetChanged();

                // Show the "Discovery in progress" view if needed
                updateEmptyState(); // CLUE

                break;
            }
        }
    }
    
    private void updateComputer(ComputerDetails details) {
        ComputerObject existingEntry = null;

        for (int i = 0; i < pcGridAdapter.getCount(); i++) {
            ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(i);

            // Check if this is the same computer
            if (details.uuid.equals(computer.details.uuid)) {
                existingEntry = computer;
                break;
            }
        }

        if (existingEntry != null) {
            // Replace the information in the existing entry
            existingEntry.details = details;
        }
        else {
            // Add a new entry
            pcGridAdapter.addComputer(new ComputerObject(details));

            // Remove the "Discovery in progress" view
            updateEmptyState(); // CLUE
        }

        // Notify the view that the data has changed
        pcGridAdapter.notifyDataSetChanged();

        if (details.uuid.equals(pendingHostUuid) && details.state != ComputerDetails.State.UNKNOWN) {
            runPendingHostAction();
        }

        // CLUE: the PCs page follows every PC's state
        if (pcsPage != null) {
            pcsPage.update(toPcsModel(details));
        }

        // CLUE: the picker a shortcut asked for, once its PC has been checked
        if (details.uuid.equals(pickerForUuid) && inForeground) {
            // The shortcut has just found it offline; the first poll here can take a while to say so
            pickerForUuid = null;
            shortcutOfflineUuid = details.uuid;
            final String focusUuid = details.uuid;
            // CLUE: the highest-priority PC that is online takes over with a short toast; the
            // picker only opens when no PC is online (a sleeping PC is never woken by itself)
            ComputerDetails other = com.clue.launcher.PcPriority.pickOnline(this, knownComputers());
            if (other != null && !other.uuid.equals(details.uuid)) {
                ComputerDetails gone = new ComputerDetails(details);
                gone.state = ComputerDetails.State.OFFLINE;
                com.clue.launcher.PcPriority.toastOnNextScreen(this, com.clue.launcher.PcPriority.switchToast(this, other, gone));
                onHostPicked(other);
            } else {
                findViewById(R.id.launcher_host).post(() -> showHostPicker(focusUuid));
            }
        }

        // CLUE: host picker label, and the start-up jump to the last host
        if (details.uuid.equals(HostPicker.getLastHost(this))) {
            HostPicker.setLabel(this, details.name);
            if (autoOpenLastHost && details.state != ComputerDetails.State.UNKNOWN) {
                autoOpenLastHost = false;
                if (inForeground && details.state == ComputerDetails.State.ONLINE
                        && details.pairState == PairState.PAIRED) {
                    doAppList(details, false, false);
                }
            }
        }
    }

    // CLUE: the stored PCs this client is paired with (it has their certificate), in priority order
    private java.util.List<String> pairedPcIds() {
        java.util.List<ComputerDetails> paired = new java.util.ArrayList<>();
        com.limelight.computers.ComputerDatabaseManager db = new com.limelight.computers.ComputerDatabaseManager(this);
        try {
            for (ComputerDetails d : db.getAllComputers()) {
                if (d.uuid != null && d.serverCert != null) {
                    paired.add(d);
                }
            }
        } finally {
            db.close();
        }
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (ComputerDetails d : com.clue.launcher.PcPriority.sort(this, paired)) {
            ids.add(d.uuid);
        }
        return ids;
    }

    // CLUE: whether another screen sent a PC task here (see takeHostAction)
    private static boolean hasPcTask(Intent intent) {
        return intent != null && (intent.getStringExtra(EXTRA_HOST_UUID) != null
                || intent.getStringExtra(EXTRA_SHOW_HOST_PICKER) != null
                || intent.getBooleanExtra(EXTRA_MANAGE_PCS, false));
    }

    // CLUE: opens a PC's library at once, if that PC is known and paired
    private boolean openLibraryNow(String uuid) {
        if (uuid == null) {
            return false;
        }
        ComputerDetails last;
        com.limelight.computers.ComputerDatabaseManager db = new com.limelight.computers.ComputerDatabaseManager(this);
        try {
            last = db.getComputerByUUID(uuid);
        } finally {
            db.close();
        }
        if (last == null || last.serverCert == null) {
            return false;
        }
        Intent i = new Intent(this, AppView.class);
        i.putExtra(AppView.NAME_EXTRA, last.name);
        i.putExtra(AppView.UUID_EXTRA, last.uuid);
        i.putExtra(AppView.NEW_PAIR_EXTRA, false);
        i.putExtra(AppView.SHOW_HIDDEN_APPS_EXTRA, false);
        i.putExtra(AppView.FROM_LAUNCH_EXTRA, true);
        startActivity(i);
        overridePendingTransition(0, 0);
        return true;
    }

    // CLUE: every known computer, for the host picker
    private java.util.List<ComputerDetails> knownComputers() {
        java.util.ArrayList<ComputerDetails> list = new java.util.ArrayList<>();
        for (int i = 0; i < pcGridAdapter.getCount(); i++) {
            ComputerDetails details = ((ComputerObject) pcGridAdapter.getItem(i)).details;
            // The service may already know a PC's state that this list hasn't been told (it only
            // reports changes, e.g. a PC a shortcut just found asleep)
            ComputerDetails live = managerBinder != null ? managerBinder.getComputer(details.uuid) : null;
            if (live != null && details.state == ComputerDetails.State.UNKNOWN) {
                details = live;
            }
            if (details.state == ComputerDetails.State.UNKNOWN && details.uuid.equals(shortcutOfflineUuid)) {
                details = new ComputerDetails(details);
                details.state = ComputerDetails.State.OFFLINE;
            }
            list.add(details);
        }
        return list;
    }

    // CLUE: the host picker (top right chip): every computer, plus Add PC
    private void showHostPicker() {
        showHostPicker(HostPicker.getLastHost(this));
    }

    private void showHostPicker(String focusUuid) {
        HostPicker.show(this, knownComputers(), focusUuid, new HostPicker.Listener() {
            @Override
            public void onWakeHost(ComputerDetails computer) {
                doWakeOnLan(computer);
            }

            @Override
            public void onHostPicked(ComputerDetails computer) {
                PcView.this.onHostPicked(computer);
            }

            @Override
            public void onHostOptions(ComputerDetails computer) {
                int i = indexOf(computer.uuid);
                if (i >= 0) {
                    carousel.setSelection(i, false);
                    openHostMenu(i);
                }
            }

            @Override
            public void onAddHost() {
                startActivity(new Intent(PcView.this, AddComputerManually.class));
            }

            @Override
            public boolean canManagePcs() {
                return true;
            }

            @Override
            public void onManagePcs() {
                openPcsPage(findViewById(R.id.launcher_host), false);
            }
        });
    }

    // ---------- CLUE: the PCs page ("Manage PCs") ----------

    /**
     * Opens the PCs page from another screen (the launcher's PC chip menu). It lives here, with the
     * PC actions; B on it goes back to the last host's library, picking a PC opens that PC's.
     */
    public static void openManagePcs(Activity from) {
        openManagePcs(from, null, null);
    }

    /**
     * {@link #openManagePcs(Activity)}, pairing {@code pairUuid} there (an online PC that is not
     * paired); leaving the page never opens {@code avoidUuid}'s library (the PC whose library just
     * failed). Either may be null.
     */
    public static void openManagePcs(Activity from, String pairUuid, String avoidUuid) {
        Intent i = new Intent(from, PcView.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra(EXTRA_MANAGE_PCS, true);
        i.putExtra(EXTRA_PAIR_PC, pairUuid);
        i.putExtra(EXTRA_AVOID_PC, avoidUuid);
        from.startActivity(i);
        from.overridePendingTransition(0, 0);
    }

    private void runPendingManagePcs() {
        if (!pendingManagePcs || !completeOnCreateCalled || !inForeground) {
            return;
        }
        pendingManagePcs = false;
        if (pcsPage != null && pcsRoot) {
            // CLUE: the page came up as the screen itself first (this activity was recreated under
            // the library that sent this): it becomes the regular page, so leaving it opens a library
            pcsRoot = false;
            pcsPage.setOnBack(null);
        } else {
            openPcsPage(findViewById(R.id.launcher_host), true);
        }
        pcsAvoid = pendingAvoidUuid;
        pendingAvoidUuid = null;
        String pair = pendingPairUuid;
        pendingPairUuid = null;
        if (pair != null) {
            // The live state (the launcher just saw it online), else the stored entry
            ComputerDetails d = managerBinder != null ? managerBinder.getComputer(pair) : null;
            if (d == null) {
                d = findComputer(pair);
            }
            if (d != null) {
                doPair(d);
            }
        }
    }

    // Every PC this screen knows, plus the stored ones it has not heard from yet
    private java.util.List<ComputerDetails> managedComputers() {
        java.util.List<ComputerDetails> list = knownComputers();
        com.limelight.computers.ComputerDatabaseManager db = new com.limelight.computers.ComputerDatabaseManager(this);
        try {
            for (ComputerDetails stored : db.getAllComputers()) {
                boolean listed = false;
                for (ComputerDetails d : list) {
                    listed |= d.uuid.equals(stored.uuid);
                }
                if (!listed) {
                    list.add(stored);
                }
            }
        } finally {
            db.close();
        }
        return list;
    }

    private ComputerDetails findComputer(String uuid) {
        for (ComputerDetails d : managedComputers()) {
            if (d.uuid.equals(uuid)) {
                return d;
            }
        }
        return null;
    }

    private com.clue.launcher.PcsPage.Pc toPcsModel(ComputerDetails d) {
        com.clue.launcher.PcsPage.Pc p = new com.clue.launcher.PcsPage.Pc();
        p.id = d.uuid;
        p.name = d.name;
        ComputerDetails.AddressTuple a = d.activeAddress != null ? d.activeAddress : d.localAddress != null ? d.localAddress
                : d.manualAddress != null ? d.manualAddress : d.remoteAddress != null ? d.remoteAddress : d.ipv6Address;
        p.address = a != null ? a.address : null;
        // Offline, pairing is only known from the last time: a PC with a pinned certificate was paired
        p.paired = d.pairState == PairState.PAIRED || (d.state != ComputerDetails.State.ONLINE && d.serverCert != null);
        if (HostPicker.isWaking(d)) {
            p.state = com.clue.launcher.PcsPage.WAKING;
        } else if (d.state == ComputerDetails.State.ONLINE) {
            p.state = com.clue.launcher.PcsPage.ONLINE;
        } else if (d.state == ComputerDetails.State.OFFLINE) {
            p.state = d.macAddress != null ? com.clue.launcher.PcsPage.ASLEEP : com.clue.launcher.PcsPage.OFFLINE;
        } else {
            p.state = com.clue.launcher.PcsPage.CHECKING;
        }
        p.inGame = d.runningGameId != 0;
        p.canSleep = pcsCanSleep.contains(d.uuid);
        return p;
    }

    private void openPcsPage(View from, boolean external) {
        openPcsPage(from, external, false);
    }

    // CLUE: {@code asScreen}: the page is this screen itself (nothing to go back to), so B leaves Clue
    private void openPcsPage(View from, boolean external, boolean asScreen) {
        android.widget.FrameLayout root = findViewById(R.id.launcher_root);
        if (com.clue.launcher.PcsPage.find(root) != null) {
            return;
        }
        java.util.List<ComputerDetails> computers = com.clue.launcher.PcPriority.sort(this, managedComputers());
        java.util.List<com.clue.launcher.PcsPage.Pc> pcs = new java.util.ArrayList<>();
        for (ComputerDetails d : computers) {
            pcs.add(toPcsModel(d));
        }
        pcsExternal = external;
        pcsRoot = asScreen;
        pcsPicked = false;
        pcsPage = com.clue.launcher.PcsPage.open(this, root, from, pcs, HostPicker.getLastHost(this), new com.clue.launcher.PcsPage.Callbacks() {
            @Override
            public void onUse(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                // CLUE: when the pick opened no library, closing goes to the last host's (onClosed)
                pcsPicked = d != null && openPc(d);
            }

            @Override
            public void onWake(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                if (d != null) {
                    doWakeOnLan(d);
                }
            }

            @Override
            public void onPair(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                if (d != null) {
                    doPair(d);
                }
            }

            @Override
            public void onSleep(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                if (d != null) {
                    com.clue.launcher.PcPower.sleep(PcView.this, managerBinder, d, ok -> {
                        if (ok && managerBinder != null) {
                            managerBinder.invalidateStateForComputer(d.uuid);
                        }
                    });
                }
            }

            @Override
            public void onRemove(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                if (d == null) {
                    return;
                }
                if (managerBinder == null) {
                    Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                    return;
                }
                removeComputer(d);
            }

            @Override
            public void onAdd(String address) {
                Intent i = new Intent(PcView.this, AddComputerManually.class);
                i.putExtra(AddComputerManually.EXTRA_ADDRESS, address);
                startActivity(i);
            }

            @Override
            public void onOrderChanged(java.util.List<String> ids) {
                com.clue.launcher.PcPriority.setOrder(PcView.this, ids);
            }

            @Override
            public void onClosed() {
                pcsPage = null;
                for (View v : pcsHidden) {
                    v.setVisibility(View.VISIBLE);
                }
                pcsHidden.clear();
                // CLUE: closing always goes to a library: the picked PC's, else the last paired
                // host's (never the one whose library just failed); with none, the page comes back
                // as the screen itself
                boolean toLibrary = pcsPicked;
                if (!pcsPicked && !pcsRoot) {
                    toLibrary = openLibraryNow(com.clue.launcher.LauncherRoute.libraryHost(
                            HostPicker.getLastHost(PcView.this), pairedPcIds(), pcsAvoid));
                }
                pcsRoot = false;
                pcsAvoid = null;
                if (!toLibrary) {
                    findViewById(R.id.launcher_root).post(PcView.this::showPcsPageIfEmpty);
                }
            }
        });
        if (asScreen) {
            pcsPage.setOnBack(this::leaveClue);
        }
        // Opened from another screen, this screen's own home stays out of sight under the page
        if (external) {
            for (int i = 0; i < root.getChildCount(); i++) {
                View v = root.getChildAt(i);
                if (v != pcsPage && v.getVisibility() == View.VISIBLE) {
                    v.setVisibility(View.INVISIBLE);
                    pcsHidden.add(v);
                }
            }
        }
        // Which online PCs accept "Put PC to sleep" from here
        for (final ComputerDetails d : computers) {
            if (com.clue.launcher.PcPriority.isReady(d)) {
                com.clue.launcher.PcPower.querySleep(this, managerBinder, d, ok -> {
                    if (ok) {
                        pcsCanSleep.add(d.uuid);
                    } else {
                        pcsCanSleep.remove(d.uuid);
                    }
                    if (pcsPage != null) {
                        ComputerDetails now = findComputer(d.uuid);
                        if (now != null) {
                            pcsPage.update(toPcsModel(now));
                        }
                    }
                });
            }
        }
    }

    private int indexOf(String uuid) {
        for (int i = 0; uuid != null && i < pcGridAdapter.getCount(); i++) {
            if (uuid.equals(((ComputerObject) pcGridAdapter.getItem(i)).details.uuid)) {
                return i;
            }
        }
        return -1;
    }

    // CLUE: a host's options (wake, pair, details, delete...) as a step-out grown from the chip
    private void openHostMenu(int position) {
        if (position < 0 || position >= pcGridAdapter.getCount()) {
            return;
        }
        com.clue.ui.ClueMenus.open(this, findViewById(R.id.launcher_root), findViewById(R.id.launcher_host),
                10 * getResources().getDisplayMetrics().density, carousel,
                new AdapterContextMenuInfo(carousel, position, pcGridAdapter.getItemId(position)),
                true, DELETE_ID, QUIT_ID);
    }

    // CLUE: runs a host action handed over by AppView once that host is listed
    private void runPendingHostAction() {
        int i = indexOf(pendingHostUuid);
        if (i < 0 || !inForeground) {
            return;
        }
        boolean options = pendingHostOptions;
        pendingHostUuid = null;
        carousel.setSelection(i, false);
        if (options) {
            openHostMenu(i);
        }
        else {
            activateComputer(i);
        }
    }

    private void takeHostAction(Intent intent) {
        if (intent != null && intent.getStringExtra(EXTRA_HOST_UUID) != null) {
            pendingHostUuid = intent.getStringExtra(EXTRA_HOST_UUID);
            pendingHostOptions = intent.getBooleanExtra(EXTRA_HOST_OPTIONS, false);
            intent.removeExtra(EXTRA_HOST_UUID);
        }
        if (intent != null && intent.getStringExtra(EXTRA_SHOW_HOST_PICKER) != null) {
            pickerForUuid = intent.getStringExtra(EXTRA_SHOW_HOST_PICKER);
            intent.removeExtra(EXTRA_SHOW_HOST_PICKER);
            // The picker is what was asked for, not the last host's library
            autoOpenLastHost = false;
        }
        // CLUE: the PCs page, asked for by another screen
        if (intent != null && intent.getBooleanExtra(EXTRA_MANAGE_PCS, false)) {
            intent.removeExtra(EXTRA_MANAGE_PCS);
            pendingManagePcs = true;
            pendingPairUuid = intent.getStringExtra(EXTRA_PAIR_PC);
            pendingAvoidUuid = intent.getStringExtra(EXTRA_AVOID_PC);
            intent.removeExtra(EXTRA_PAIR_PC);
            intent.removeExtra(EXTRA_AVOID_PC);
            autoOpenLastHost = false;
        }
    }

    // CLUE: picking a host acts like pressing A on its tile (open the library, pair, or options)
    private void onHostPicked(ComputerDetails picked) {
        for (int i = 0; i < pcGridAdapter.getCount(); i++) {
            if (picked.uuid.equals(((ComputerObject) pcGridAdapter.getItem(i)).details.uuid)) {
                carousel.setSelection(i, true);
                activateComputer(i);
                return;
            }
        }
    }

    public static class ComputerObject {
        public ComputerDetails details;

        public ComputerObject(ComputerDetails details) {
            if (details == null) {
                throw new IllegalArgumentException("details must not be null");
            }
            this.details = details;
        }

        @Override
        public String toString() {
            return details.name;
        }
    }
}
