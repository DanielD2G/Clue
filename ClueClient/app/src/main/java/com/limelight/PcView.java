package com.limelight;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.UnknownHostException;

import com.limelight.binding.PlatformBinding;
import com.limelight.binding.crypto.AndroidCryptoProvider;
import com.limelight.computers.ComputerManagerListener;
import com.limelight.computers.ComputerManagerService;
import com.limelight.grid.assets.DiskAssetLoader;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.nvstream.wol.WakeOnLanSender;
import com.limelight.preferences.AddComputerManually;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamSettings;
import com.clue.launcher.HostPicker;
import com.limelight.utils.Dialog;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.UiHelper;

import android.app.Activity;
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
import android.view.KeyEvent;

import org.xmlpull.v1.XmlPullParserException;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class PcView extends Activity { // CLUE: a router with no screen of its own (LauncherRoute)
    // CLUE: every PC the service has reported, for the PCs page (replaces the upstream PC grid)
    private final java.util.ArrayList<ComputerDetails> computers = new java.util.ArrayList<>();
    private ShortcutHelper shortcutHelper;
    private ComputerManagerService.ComputerManagerBinder managerBinder;
    private boolean freezeUpdates, runningPolling, inForeground, completeOnCreateCalled;
    private boolean autoOpenLastHost; // CLUE
    private boolean forwardingToLibrary; // CLUE: this screen is opening the library on start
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
    // CLUE: Send a file / Get a file on the PCs page (Rubylight file transfer, com.clue.files)
    private final com.clue.files.PcFiles pcFiles = new com.clue.files.PcFiles(this, false);
    private boolean pcsPicked;
    private boolean pcsRoot; // CLUE: the PCs page is the screen itself (LauncherRoute)
    private final java.util.HashSet<String> pcsCanSleep = new java.util.HashSet<>();
    // CLUE: the pairing PIN dialog, while pairing runs
    private android.app.AlertDialog pairDialog;
    // CLUE: a pairing is running (UI thread)
    private boolean pairingInProgress;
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
                    // CLUE: on the UI thread, where onPause stops them: started from here it could
                    // pass the foreground check, then replace the library's listener after this
                    // screen had already paused, and the library got no more PC updates
                    runOnUiThread(PcView.this::startComputerUpdates);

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
            boolean hadPage = pcsPage != null, asScreen = pcsRoot;
            pcsPage = null;

            // Reinitialize views just in case orientation changed
            initializeViews();

            if (hadPage) {
                openPcsPage(asScreen);
            }
        }
    }

    private void initializeViews() {
        // CLUE: this screen has no view of its own (LauncherRoute): the PCs page opens over an empty
        // root, built in code like AppView's
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setId(R.id.launcher_root);
        root.setBackgroundResource(R.drawable.launcher_bg_default);
        setContentView(root);
        com.clue.ui.FocusRoom.install(root); // CLUE: focus rings are never cut by a container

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
        // CLUE: debug builds only, in memory: show the streaming-app update UI with a simulated answer
        com.clue.net.HostUpdateSimulation.readFrom(getIntent());

        // Set default preferences if we've never been run
        PreferenceManager.setDefaultValues(this, R.xml.preferences, false);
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
                openPcsPage(false);
                doPair(d);
                return false;
            default:
                openPcsPage(false);
                return false;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // CLUE: the PCs page, asked for by another screen
        takeManagePcs(intent);
        runPendingManagePcs();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // CLUE: once the user starts navigating, don't jump to the last host's library on them
        autoOpenLastHost = false;
        // CLUE: an open step-out (the PCs page's menus) takes Back and the first key
        if (com.clue.ui.StepOut.dispatchKey(findViewById(R.id.launcher_root), event)) {
            return true;
        }
        // CLUE: a step-out holding the focus takes every key itself; the PCs page behind it would
        // close on B instead of the menu
        if (com.clue.ui.StepOut.isOpen(findViewById(R.id.launcher_root))) {
            return super.dispatchKeyEvent(event);
        }
        // CLUE: then the PCs page, while it is open (B, Y, and LB/RB stop there)
        if (com.clue.launcher.PcsPage.dispatchKey(findViewById(R.id.launcher_root), event)) {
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
        if (hasFocus && completeOnCreateCalled) {
            com.clue.launcher.ClueScreen.applyImmersive(this);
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
        takeManagePcs(getIntent());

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
        pcFiles.closeDialogs(); // CLUE: no leaked windows when Android destroys the page

        if (managerBinder != null) {
            unbindService(serviceConnection);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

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
        openPcsPage(true);
    }

    // CLUE: Back where nothing is left to close leaves Clue, like the home screen's apps
    private void leaveClue() {
        moveTaskToBack(true);
    }

    // CLUE: B, Back or the back button on the PCs page. It closes onto a library when there is one
    // to go to; with none (no PC paired, only the one whose library just failed, or only PCs that
    // answer that this device is not paired) the page is the screen itself, so Back leaves Clue
    // instead of closing the page onto this screen, which has nothing of its own.
    private void pcsBack() {
        if (pcsPage == null) {
            return;
        }
        if (!pcsRoot && pcsLibraryHost() != null) {
            pcsPage.close();
            return;
        }
        pcsRoot = true;
        leaveClue();
    }

    // CLUE: the library leaving the PCs page opens: the last host's, else the first paired PC's, never
    // the one whose library just failed nor one that answers that this device is not paired (its
    // library would only send the user back here)
    private String pcsLibraryHost() {
        java.util.List<String> ids = pairedPcIds();
        if (managerBinder != null) {
            for (java.util.Iterator<String> i = ids.iterator(); i.hasNext(); ) {
                ComputerDetails live = managerBinder.getComputer(i.next());
                if (live != null && live.state == ComputerDetails.State.ONLINE && live.pairState == PairState.NOT_PAIRED) {
                    i.remove();
                }
            }
        }
        return com.clue.launcher.LauncherRoute.libraryHost(HostPicker.getLastHost(this), ids, pcsAvoid);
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
        // CLUE: Send a file's, Get a file's and Shared folders' dialogs go with a page that is
        // leaving. Only then: the file pickers and Home stop it too, and a running transfer's
        // dialog (its progress and Cancel) must still be there when the user comes back.
        if (isFinishing()) {
            pcFiles.closeDialogs();
        }
    }

    private void doPair(final ComputerDetails computer) {
        if (computer.state == ComputerDetails.State.OFFLINE || computer.activeAddress == null) {
            com.clue.ui.ClueToast.note(PcView.this, R.string.pair_pc_offline); // CLUE: a Clue toast
            return;
        }
        if (managerBinder == null) {
            com.clue.ui.ClueToast.note(PcView.this, R.string.error_manager_not_running); // CLUE: a Clue toast
            return;
        }
        // CLUE: one pairing at a time. The PIN dialog shows only after a round trip to the PC, so a
        // second A (or Y > Pair) started another pairing with its own PIN and a dialog over the first.
        if (pairingInProgress) {
            // CLUE: its PIN dialog was closed (Close only hides it: the PC still waits for the PIN), so
            // A brings the same PIN back instead of doing nothing until the pairing times out
            if (pairDialog != null && !pairDialog.isShowing()) {
                pairDialog.show();
            }
            return;
        }
        pairingInProgress = true;

        com.clue.ui.ClueToast.note(PcView.this, R.string.pairing); // CLUE: a Clue toast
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
                        pairingInProgress = false; // CLUE
                        // CLUE: pairing ended, so the PIN is no longer needed
                        if (pairDialog != null) {
                            if (pairDialog.isShowing()) {
                                pairDialog.dismiss();
                            }
                            pairDialog = null;
                        }
                        if (toastMessage != null) {
                            // CLUE: a Clue toast
                            if (toastSuccess) {
                                com.clue.ui.ClueToast.done(PcView.this, toastMessage);
                            } else {
                                com.clue.ui.ClueToast.note(PcView.this, toastMessage);
                            }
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
            com.clue.ui.ClueToast.note(PcView.this, R.string.wol_pc_online); // CLUE: a Clue toast
            return;
        }

        if (computer.macAddress == null) {
            com.clue.ui.ClueToast.note(PcView.this, R.string.wol_no_mac); // CLUE: a Clue toast
            return;
        }

        // CLUE: one Wake-on-LAN, then "Waking…" (shared with the Library's PC menu) and a poll right away
        HostPicker.wake(this, computer, () -> {
            if (managerBinder != null) {
                managerBinder.invalidateStateForComputer(computer.uuid);
            }
        });
    }

    private void doAppList(ComputerDetails computer, boolean newlyPaired, boolean showHiddenGames) {
        if (computer.state == ComputerDetails.State.OFFLINE) {
            com.clue.ui.ClueToast.note(PcView.this, R.string.error_pc_offline); // CLUE: a Clue toast
            return;
        }
        if (managerBinder == null) {
            com.clue.ui.ClueToast.note(PcView.this, R.string.error_manager_not_running); // CLUE: a Clue toast
            return;
        }

        Intent i = new Intent(this, AppView.class);
        i.putExtra(AppView.NAME_EXTRA, computer.name);
        i.putExtra(AppView.UUID_EXTRA, computer.uuid);
        i.putExtra(AppView.NEW_PAIR_EXTRA, newlyPaired);
        i.putExtra(AppView.SHOW_HIDDEN_APPS_EXTRA, showHiddenGames);
        startActivity(i);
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

        for (int i = 0; i < computers.size(); i++) {
            if (details.equals(computers.get(i))) {
                // Disable or delete shortcuts referencing this PC
                shortcutHelper.disableComputerShortcut(details,
                        getResources().getString(R.string.scut_deleted_pc));

                computers.remove(i);
                break;
            }
        }
    }

    private void updateComputer(ComputerDetails details) {
        boolean listed = false;
        for (int i = 0; i < computers.size(); i++) {
            // Check if this is the same computer
            if (details.uuid.equals(computers.get(i).uuid)) {
                // Replace the information in the existing entry
                computers.set(i, details);
                listed = true;
                break;
            }
        }
        if (!listed) {
            computers.add(details);
        }

        // CLUE: the PCs page follows every PC's state
        if (pcsPage != null) {
            pcsPage.update(toPcsModel(details));
            // and asks a PC that just became ready what it offers; one that went away is asked again
            // when it comes back
            if (!com.clue.launcher.PcPriority.isReady(details)) {
                pcsProbed.remove(details.uuid);
            } else if (managerBinder != null && pcsProbed.add(details.uuid)) {
                probePc(details);
            }
        }

        // CLUE: the start-up jump to the last host
        if (details.uuid.equals(HostPicker.getLastHost(this))) {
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

    // CLUE: whether another screen sent a PC task here (see takeManagePcs)
    private static boolean hasPcTask(Intent intent) {
        return intent != null && intent.getBooleanExtra(EXTRA_MANAGE_PCS, false);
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

    // CLUE: every computer the service has reported
    private java.util.List<ComputerDetails> knownComputers() {
        java.util.ArrayList<ComputerDetails> list = new java.util.ArrayList<>();
        for (ComputerDetails details : computers) {
            // The service may already know a PC's state that this list hasn't been told (it only
            // reports changes, e.g. a PC a shortcut just found asleep)
            ComputerDetails live = managerBinder != null ? managerBinder.getComputer(details.uuid) : null;
            if (live != null && details.state == ComputerDetails.State.UNKNOWN) {
                details = live;
            }
            list.add(details);
        }
        return list;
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
        } else {
            openPcsPage(false);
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
        // CLUE: Restart, Shut down and Hibernate, where the host's native API offers them
        p.power = com.clue.launcher.NativePcActions.offered(d.uuid);
        // CLUE: the PC's streaming-app update, when the host offers this device one
        com.clue.net.HostUpdate update = com.clue.net.HostUpdate.known(d.uuid);
        p.updateLine = com.clue.launcher.HostUpdateDialogs.line(this, update);
        p.updateSub = update != null ? com.clue.launcher.HostUpdateDialogs.menuSub(this, update) : null;
        // CLUE: file transfer, where the host advertised it (com.clue.net.NativeFeatures)
        p.canSendFiles = com.clue.files.PcFiles.canSend(d.uuid);
        p.canGetFiles = com.clue.files.PcFiles.canGet(d.uuid, false);
        p.canBrowseFolders = com.clue.files.PcFiles.canBrowse(d.uuid, false);
        return p;
    }

    // CLUE: {@code asScreen}: the page is this screen itself (nothing to go back to), so B leaves Clue
    private void openPcsPage(boolean asScreen) {
        android.widget.FrameLayout root = findViewById(R.id.launcher_root);
        if (com.clue.launcher.PcsPage.find(root) != null) {
            return;
        }
        java.util.List<ComputerDetails> sorted = com.clue.launcher.PcPriority.sort(this, managedComputers());
        java.util.List<com.clue.launcher.PcsPage.Pc> pcs = new java.util.ArrayList<>();
        for (ComputerDetails d : sorted) {
            pcs.add(toPcsModel(d));
        }
        pcsRoot = asScreen;
        pcsPicked = false;
        // This screen has no view to give the focus back to: the page falls back to the one it took
        pcsPage = com.clue.launcher.PcsPage.open(this, root, null, pcs, HostPicker.getLastHost(this), new com.clue.launcher.PcsPage.Callbacks() {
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
                            // CLUE: asleep now on every screen, though it still answers for a few seconds
                            HostPicker.clearWaking(d.uuid); // CLUE: not waking any more
                            managerBinder.markLeaving(d.uuid);
                        }
                    });
                }
            }

            // CLUE: Restart, Shut down or Hibernate through the host's native API, after a confirmation
            @Override
            public void onPower(com.clue.launcher.PcsPage.Pc pc, com.clue.net.NativePower.Action action) {
                ComputerDetails d = findComputer(pc.id);
                if (d != null) {
                    com.clue.launcher.NativePcActions.run(PcView.this, managerBinder, d, action, a -> {
                        if (managerBinder == null) {
                            return;
                        }
                        // CLUE: Shut down and Hibernate take it away (offline now, everywhere); a restart
                        // comes back, so its state is only polled again
                        if (a != com.clue.net.NativePower.Action.RESTART) {
                            HostPicker.clearWaking(d.uuid); // CLUE: not waking any more
                            managerBinder.markLeaving(d.uuid);
                        } else {
                            managerBinder.invalidateStateForComputer(d.uuid);
                        }
                    });
                }
            }

            @Override
            public void onUpdate(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                if (d != null) {
                    com.clue.launcher.HostUpdateDialogs.open(PcView.this, managerBinder, d, d.runningGameId != 0,
                            com.clue.launcher.HostUpdateDialogs.runningName(PcView.this, d),
                            PcView.this::refreshPcsCard);
                }
            }

            // CLUE: file transfer with the PC, through Android's document picker
            @Override
            public void onSendFile(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                if (d != null) {
                    pcFiles.send(d.uuid, com.clue.files.PcFiles.connector(PcView.this, managerBinder, d));
                }
            }

            @Override
            public void onBrowseFolders(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                if (d != null) {
                    pcFiles.browse(d.uuid, com.clue.files.PcFiles.connector(PcView.this, managerBinder, d));
                }
            }

            @Override
            public void onGetFile(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                if (d != null) {
                    pcFiles.get(d.uuid, com.clue.files.PcFiles.connector(PcView.this, managerBinder, d));
                }
            }

            @Override
            public void onRemove(com.clue.launcher.PcsPage.Pc pc) {
                ComputerDetails d = findComputer(pc.id);
                if (d == null) {
                    return;
                }
                if (managerBinder == null) {
                    com.clue.ui.ClueToast.note(PcView.this, R.string.error_manager_not_running); // CLUE: a Clue toast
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
                // CLUE: closing always goes to a library: the picked PC's, else the last paired
                // host's (never the one whose library just failed); with none, the page comes back
                // as the screen itself
                boolean toLibrary = pcsPicked;
                if (!pcsPicked && !pcsRoot) {
                    toLibrary = openLibraryNow(pcsLibraryHost());
                }
                pcsRoot = false;
                pcsAvoid = null;
                if (!toLibrary) {
                    // CLUE: no library is coming: a forward to one that never took over (its PC turned
                    // out unpaired before this screen stopped) must not keep the page away, which
                    // left this empty screen
                    forwardingToLibrary = false;
                    findViewById(R.id.launcher_root).post(PcView.this::showPcsPageIfEmpty);
                }
            }
        });
        pcsPage.setOnBack(this::pcsBack); // CLUE

        // Which online PCs accept "Put PC to sleep" from here (asked again each time the page opens)
        pcsProbed.clear();
        for (final ComputerDetails d : sorted) {
            if (com.clue.launcher.PcPriority.isReady(d) && pcsProbed.add(d.uuid)) {
                probePc(d);
            }
        }
    }

    // CLUE: the PCs asked what they offer (Sleep, power actions, update) while the PCs page is open;
    // a PC that becomes ready later (woken, paired, or found after a cold start) is asked then
    private final java.util.Set<String> pcsProbed = new java.util.HashSet<>();

    private void probePc(final ComputerDetails d) {
        com.clue.launcher.PcPower.querySleep(this, managerBinder, d, ok -> {
            if (ok) {
                pcsCanSleep.add(d.uuid);
            } else {
                pcsCanSleep.remove(d.uuid);
            }
            refreshPcsCard(d.uuid);
        });
        // CLUE: and whether its host offers this device an update
        com.clue.launcher.HostUpdateDialogs.check(this, managerBinder, d, true, this::refreshPcsCard);
        // CLUE: and the native API's power actions and wake targets (stored for Wake)
        com.clue.launcher.NativePcActions.refresh(this, managerBinder, d, offered -> refreshPcsCard(d.uuid));
    }

    // CLUE: the document picker's answer for Send a file / Get a file (com.clue.files.PcFiles)
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (!pcFiles.onActivityResult(requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    // CLUE: repaints one PC's card on the PCs page, when it is open
    private void refreshPcsCard(String uuid) {
        if (pcsPage != null) {
            ComputerDetails now = findComputer(uuid);
            if (now != null) {
                pcsPage.update(toPcsModel(now));
            }
        }
    }

    // CLUE: the PCs page, asked for by another screen
    private void takeManagePcs(Intent intent) {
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
}
