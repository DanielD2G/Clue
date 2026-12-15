package com.limelight.nvstream;

import android.app.ActivityManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.IpPrefix;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.os.Build;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.Semaphore;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import org.xmlpull.v1.XmlPullParserException;

import com.limelight.LimeLog;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;

public class NvConnection {
    // Context parameters
    private LimelightCryptoProvider cryptoProvider;
    private String uniqueId;
    private ConnectionContext context;
    private static Semaphore connectionAllowed = new Semaphore(1);
    private final boolean isMonkey;
    private final Context appContext;

    // CLUE: automatic reconnect. A reconnect only resumes the app that was streaming; it never
    // launches or quits one. notResumable says the last start found nothing to resume.
    private volatile boolean resumeOnly;
    private volatile boolean notResumable;
    // CLUE: the last start's launch got the host's replace prompt (com.clue.net.ReplaceConfirmation)
    private volatile boolean replacePrompted;

    public NvConnection(Context appContext, ComputerDetails.AddressTuple host, int httpsPort, String uniqueId, StreamConfiguration config, LimelightCryptoProvider cryptoProvider, X509Certificate serverCert)
    {
        this.appContext = appContext;
        this.cryptoProvider = cryptoProvider;
        this.uniqueId = uniqueId;

        this.context = new ConnectionContext();
        this.context.serverAddress = host;
        this.context.httpsPort = httpsPort;
        this.context.streamConfig = config;
        this.context.serverCert = serverCert;

        // This is unique per connection
        this.context.riKey = generateRiAesKey();
        this.context.riKeyId = generateRiKeyId();

        this.isMonkey = ActivityManager.isUserAMonkey();
    }
    
    private static SecretKey generateRiAesKey() {
        try {
            KeyGenerator keyGen = KeyGenerator.getInstance("AES");

            // RI keys are 128 bits
            keyGen.init(128);

            return keyGen.generateKey();
        } catch (NoSuchAlgorithmException e) {
            e.printStackTrace();
            throw new RuntimeException(e);
        }
    }
    
    private static int generateRiKeyId() {
        return new SecureRandom().nextInt();
    }

    /**
     * CLUE: readies this connection for an automatic reconnect after stop(): a new RI key (an
     * encrypted session must never reuse one) and resume-only starts.
     */
    public void prepareForReconnect() {
        context.riKey = generateRiAesKey();
        context.riKeyId = generateRiKeyId();
        resumeOnly = true;
        notResumable = false;
    }

    /**
     * CLUE: the last start stopped because the host asks to confirm closing the game another device
     * plays (com.clue.net.ReplaceConfirmation). The listener got stageFailed with error 0.
     */
    public boolean wasReplacePrompted() {
        return replacePrompted;
    }

    /** CLUE: the next start's launch is the user's yes to closing the other device's game. */
    public void confirmReplace() {
        replacePrompted = false;
        context.confirmReplace = true;
    }

    /** CLUE: the last start of a reconnect found the app no longer running on the host. */
    public boolean wasNotResumable() {
        return notResumable;
    }

    /** CLUE: the serverinfo read when the stream started listed RustHostLastFailure (Rubylight). */
    public boolean hostReportsFailures() {
        return context.hostReportsFailures;
    }

    /**
     * CLUE: what the host advertised for the stream being started: its DESCRIBE answer (valid from
     * the RTSP handshake on, so from connectionStarted) and its serverinfo.
     */
    public com.clue.net.HostCapabilities readHostCapabilities() {
        // CLUE: with the keyboard layout (0x553E) version from serverinfo
        return readStreamCapabilities().withKeyboardLayoutVersion(context.keyboardLayoutVersion)
                .withTextInputVersion(context.textInputVersion); // CLUE: and TextInputVersion (0x553B)
    }

    private com.clue.net.HostCapabilities readStreamCapabilities() {
        return com.clue.net.HostCapabilities.of(MoonBridge.getHostControlMessages(),
                context.fecControlVersion, MoonBridge.hostSupportsCaptureTiming(),
                MoonBridge.clueMicNegotiated()); // CLUE: the microphone stream, when asked for and offered
    }

    /** CLUE: the serverinfo answer of the stream being started, or null before the first start. */
    public String serverInfo() {
        return context.serverInfo;
    }

    public void stop() {
        // Interrupt any pending connection. This is thread-safe.
        MoonBridge.interruptConnection();

        // Moonlight-core is not thread-safe with respect to connection start and stop, so
        // we must not invoke that functionality in parallel.
        synchronized (MoonBridge.class) {
            MoonBridge.stopConnection();
            MoonBridge.cleanupBridge();
        }

        // Now a pending connection can be processed
        connectionAllowed.release();
    }

    private InetAddress resolveServerAddress() throws IOException {
        // Try to find an address that works for this host
        InetAddress[] addrs = InetAddress.getAllByName(context.serverAddress.address);
        for (InetAddress addr : addrs) {
            try (Socket s = new Socket()) {
                s.setSoLinger(true, 0);
                s.connect(new InetSocketAddress(addr, context.serverAddress.port), 1000);
                return addr;
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        // If we made it here, we didn't manage to find a working address. If DNS returned any
        // address, we'll use the first available address and hope for the best.
        if (addrs.length > 0) {
            return addrs[0];
        }
        else {
            throw new IOException("No addresses found for "+context.serverAddress);
        }
    }

    private int detectServerConnectionType() {
        ConnectivityManager connMgr = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network activeNetwork = connMgr.getActiveNetwork();
        if (activeNetwork != null) {
            NetworkCapabilities netCaps = connMgr.getNetworkCapabilities(activeNetwork);
            if (netCaps != null) {
                if (netCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                        !netCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                    // VPNs are treated as remote connections
                    return StreamConfiguration.STREAM_CFG_REMOTE;
                }
                else if (netCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    // Cellular is always treated as remote to avoid any possible
                    // issues with 464XLAT or similar technologies.
                    return StreamConfiguration.STREAM_CFG_REMOTE;
                }
            }

            // Check if the server address is on-link
            LinkProperties linkProperties = connMgr.getLinkProperties(activeNetwork);
            if (linkProperties != null) {
                InetAddress serverAddress;
                try {
                    serverAddress = resolveServerAddress();
                } catch (IOException e) {
                    e.printStackTrace();

                    // We can't decide without being able to resolve the server address
                    return StreamConfiguration.STREAM_CFG_AUTO;
                }

                // If the address is in the NAT64 prefix, always treat it as remote
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    IpPrefix nat64Prefix = linkProperties.getNat64Prefix();
                    if (nat64Prefix != null && nat64Prefix.contains(serverAddress)) {
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                    }
                }

                for (RouteInfo route : linkProperties.getRoutes()) {
                    // Skip non-unicast routes (which are all we get prior to Android 13)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && route.getType() != RouteInfo.RTN_UNICAST) {
                        continue;
                    }

                    // Find the first route that matches this address
                    if (route.matches(serverAddress)) {
                        // If there's no gateway, this is an on-link destination
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            // We want to use hasGateway() because getGateway() doesn't adhere
                            // to documented behavior of returning null for on-link addresses.
                            if (!route.hasGateway()) {
                                return StreamConfiguration.STREAM_CFG_LOCAL;
                            }
                        }
                        else {
                            // getGateway() is documented to return null for on-link destinations,
                            // but it actually returns the unspecified address (0.0.0.0 or ::).
                            InetAddress gateway = route.getGateway();
                            if (gateway == null || gateway.isAnyLocalAddress()) {
                                return StreamConfiguration.STREAM_CFG_LOCAL;
                            }
                        }

                        // We _should_ stop after the first matching route, but for some reason
                        // Android doesn't always report IPv6 routes in descending order of
                        // specificity and metric. To handle that case, we enumerate all matching
                        // routes, assuming that an on-link route will always be preferred.
                    }
                }
            }
        }

        // If we can't determine the connection type, let moonlight-common-c decide.
        return StreamConfiguration.STREAM_CFG_AUTO;
    }
    
    private boolean startApp() throws XmlPullParserException, IOException
    {
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);

        replacePrompted = false; // CLUE: set again below if this launch gets the prompt
        String serverInfo = h.getServerInfo(true);
        
        context.serverAppVersion = h.getServerVersion(serverInfo);
        if (context.serverAppVersion == null) {
            context.connListener.displayMessage("Server version malformed");
            return false;
        }

        // May be missing for older servers
        context.serverGfeVersion = h.getGfeVersion(serverInfo);
                
        if (h.getPairState(serverInfo) != PairingManager.PairState.PAIRED) {
            notResumable = resumeOnly; // CLUE: retrying cannot fix this
            context.connListener.displayMessage("Device not paired with computer");
            return false;
        }

        context.serverCodecModeSupport = (int)h.getServerCodecModeSupport(serverInfo);
        // CLUE: Rubylight takes this device's keyboard layout (0x553E), 0 when absent
        context.keyboardLayoutVersion = h.getKeyboardLayoutVersion(serverInfo);

        // CLUE: Rubylight extensions announced in serverinfo (com.clue.net.HostCapabilities)
        context.fecControlVersion = h.getFecControlVersion(serverInfo);
        context.replaceConfirmation = com.clue.net.ReplaceConfirmation.supported(h.getNativeApiVersion(serverInfo));
        context.hostDisplayParameters = com.clue.net.HostDisplayChoice.launchParameters(
                h.hostDisplayAdvertised(serverInfo), context.streamConfig.getHostDisplay(),
                context.streamConfig.getDisplayScale());
        context.hostReportsFailures = com.clue.net.HostSession.listsLastFailure(serverInfo);
        context.serverInfo = serverInfo; // CLUE: kept for com.clue.net (serverInfo())
        context.textInputVersion = h.getTextInputVersion(serverInfo);

        context.negotiatedHdr = (context.streamConfig.getSupportedVideoFormats() & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0;
        if ((context.serverCodecModeSupport & 0x20200) == 0 && context.negotiatedHdr) {
            context.connListener.displayTransientMessage("Your PC GPU does not support streaming HDR. The stream will be SDR.");
            context.negotiatedHdr = false;
        }

        // CLUE: Rubylight Dolby Vision and HLG (com.clue.hdr.HdrFormats). Nothing changes unless a
        // setting asked for one: the wanted mask is 0 then, and so is the format.
        context.hdrFormat = 0;
        context.hdrFormatUnavailable = false;
        int clueHdrWanted = context.streamConfig.getHdrFormatsWanted();
        if (context.negotiatedHdr && clueHdrWanted != 0) {
            int hostFormats = h.getHdrFormats(serverInfo);
            context.hdrFormat = com.clue.hdr.HdrFormats.pick(clueHdrWanted, hostFormats);
            LimeLog.info("Rubylight HDR formats: wanted " + clueHdrWanted + ", host offers " + hostFormats +
                    ", asking for " + com.clue.hdr.HdrFormats.name(context.hdrFormat));
            if (context.hdrFormat == 0 && context.streamConfig.isHdrOnlyThroughFormat()) {
                // This screen shows no HDR10: without the format the stream is SDR
                context.connListener.displayTransientMessage("This PC does not offer Dolby Vision or HLG. The stream will be SDR.");
                context.negotiatedHdr = false;
                context.hdrFormatUnavailable = true;
            }
        }

        //
        // Decide on negotiated stream parameters now
        //
        
        // Check for a supported stream resolution
        // CLUE: upstream first rejected above-4K streams on GFE hosts without the 0x200 codec bit
        if ((context.streamConfig.getWidth() > 4096 || context.streamConfig.getHeight() > 4096) &&
                (context.streamConfig.getSupportedVideoFormats() & ~MoonBridge.VIDEO_FORMAT_MASK_H264) == 0) {
            context.connListener.displayMessage("Your streaming device must support HEVC or AV1 to stream at resolutions above 4K.");
            return false;
        }
        // CLUE: upstream then dropped 4K to 1080p on GFE 2.x hosts (no GfeVersion 3.x)
        else {
            // Take what the client wanted
            context.negotiatedWidth = context.streamConfig.getWidth();
            context.negotiatedHeight = context.streamConfig.getHeight();
        }

        // We will perform some connection type detection if the caller asked for it
        if (context.streamConfig.getRemote() == StreamConfiguration.STREAM_CFG_AUTO) {
            context.negotiatedRemoteStreaming = detectServerConnectionType();
            context.negotiatedPacketSize =
                    context.negotiatedRemoteStreaming == StreamConfiguration.STREAM_CFG_REMOTE ?
                            1024 : context.streamConfig.getMaxPacketSize();
        }
        else {
            context.negotiatedRemoteStreaming = context.streamConfig.getRemote();
            context.negotiatedPacketSize = context.streamConfig.getMaxPacketSize();
        }
        
        //
        // Video stream format will be decided during the RTSP handshake
        //
        
        NvApp app = context.streamConfig.getApp();
        
        // If the client did not provide an exact app ID, do a lookup with the applist
        if (!context.streamConfig.getApp().isInitialized()) {
            LimeLog.info("Using deprecated app lookup method - Please specify an app ID in your StreamConfiguration instead");
            app = h.getAppByName(context.streamConfig.getApp().getAppName());
            if (app == null) {
                context.connListener.displayMessage("The app " + context.streamConfig.getApp().getAppName() + " is not in GFE app list");
                return false;
            }
        }
        
        // CLUE: a reconnect resumes the app it was streaming and nothing else
        if (resumeOnly && h.getCurrentGame(serverInfo) != app.getAppId()) {
            LimeLog.warning("Reconnect: app " + app.getAppId() + " is no longer running (current " +
                    h.getCurrentGame(serverInfo) + ")");
            notResumable = true;
            return false;
        }

        // If there's a game running, resume it
        if (h.getCurrentGame(serverInfo) != 0) {
            try {
                if (h.getCurrentGame(serverInfo) == app.getAppId()) {
                    if (!h.launchApp(context, "resume", app.getAppId(), context.negotiatedHdr)) {
                        context.connListener.displayMessage("Failed to resume existing session");
                        return false;
                    }
                } else {
                    return quitAndLaunch(h, context);
                }
            } catch (HostHttpResponseException e) {
                if (e.getErrorCode() == 470) {
                    // This is the error you get when you try to resume a session that's not yours.
                    // Because this is fairly common, we'll display a more detailed message.
                    context.connListener.displayMessage("This session wasn't started by this device," +
                            " so it cannot be resumed. End streaming on the original " +
                            "device or the PC itself and try again. (Error code: "+e.getErrorCode()+")");
                    return false;
                }
                else if (e.getErrorCode() == 525) {
                    context.connListener.displayMessage("The application is minimized. Resume it on the PC manually or " +
                            "quit the session and start streaming again.");
                    return false;
                } else {
                    throw e;
                }
            }
            
            LimeLog.info("Resumed existing game session");
            return true;
        }
        else {
            return launchNotRunningApp(h, context);
        }
    }

    protected boolean quitAndLaunch(NvHTTP h, ConnectionContext context) throws IOException,
            XmlPullParserException {
        try {
            if (!h.quitApp()) {
                context.connListener.displayMessage("Failed to quit previous session! You must quit it manually");
                return false;
            } 
        } catch (HostHttpResponseException e) {
            if (e.getErrorCode() == 599) {
                context.connListener.displayMessage("This session wasn't started by this device," +
                        " so it cannot be quit. End streaming on the original " +
                        "device or the PC itself. (Error code: "+e.getErrorCode()+")");
                return false;
            }
            else {
                throw e;
            }
        }

        return launchNotRunningApp(h, context);
    }
    
    private boolean launchNotRunningApp(NvHTTP h, ConnectionContext context)
            throws IOException, XmlPullParserException {
        // Launch the app since it's not running
        boolean launched;
        try {
            launched = h.launchApp(context, "launch", context.streamConfig.getApp().getAppId(), context.negotiatedHdr);
        } catch (HostHttpResponseException e) {
            // CLUE: another device plays a game here; the listener asks the user (replacePrompted)
            if (com.clue.net.ReplaceConfirmation.isPrompt(context.replaceConfirmation, e.getErrorCode())) {
                LimeLog.info("Launch: the host asks to confirm closing the running game");
                replacePrompted = true;
                return false;
            }
            throw e;
        } finally {
            context.confirmReplace = false; // CLUE: a yes answers one launch only
        }
        if (!launched) {
            context.connListener.displayMessage("Failed to launch application");
            return false;
        }
        
        LimeLog.info("Launched new game session");
        
        return true;
    }

    public void start(final AudioRenderer audioRenderer, final VideoDecoderRenderer videoDecoderRenderer, final NvConnectionListener connectionListener)
    {
        new Thread(new Runnable() {
            public void run() {
                context.connListener = connectionListener;
                context.videoCapabilities = videoDecoderRenderer.getCapabilities();

                String appName = context.streamConfig.getApp().getAppName();

                context.connListener.stageStarting(appName);

                try {
                    if (!startApp()) {
                        context.connListener.stageFailed(appName, 0, 0);
                        return;
                    }
                    context.connListener.stageComplete(appName);
                } catch (HostHttpResponseException e) {
                    e.printStackTrace();
                    context.connListener.displayMessage(e.getMessage());
                    context.connListener.stageFailed(appName, 0, e.getErrorCode());
                    return;
                } catch (XmlPullParserException | IOException e) {
                    e.printStackTrace();
                    context.connListener.displayMessage(e.getMessage());
                    context.connListener.stageFailed(appName, MoonBridge.ML_PORT_FLAG_TCP_47984 | MoonBridge.ML_PORT_FLAG_TCP_47989, 0);
                    return;
                }

                ByteBuffer ib = ByteBuffer.allocate(16);
                ib.putInt(context.riKeyId);

                // Acquire the connection semaphore to ensure we only have one
                // connection going at once.
                try {
                    connectionAllowed.acquire();
                } catch (InterruptedException e) {
                    context.connListener.displayMessage(e.getMessage());
                    context.connListener.stageFailed(appName, 0, 0);
                    return;
                }

                // Moonlight-core is not thread-safe with respect to connection start and stop, so
                // we must not invoke that functionality in parallel.
                synchronized (MoonBridge.class) {
                    MoonBridge.setupBridge(videoDecoderRenderer, audioRenderer, connectionListener);
                    // CLUE: the microphone stream is set up only when asked for and offered
                    MoonBridge.clueMicSetRequested(context.streamConfig.getMicrophone());
                    // CLUE: every connection says what it wants; 0 leaves the ANNOUNCE as it was
                    MoonBridge.setRequestedHdrFormat(context.hdrFormat);
                    // CLUE: an SDR fallback for a screen without HDR10 also drops the 10-bit formats
                    int clueVideoFormats = context.streamConfig.getSupportedVideoFormats();
                    if (context.hdrFormatUnavailable) {
                        clueVideoFormats &= ~MoonBridge.VIDEO_FORMAT_MASK_10BIT;
                    }
                    int ret = MoonBridge.startConnection(context.serverAddress.address,
                            context.serverAppVersion, context.serverGfeVersion, context.rtspSessionUrl,
                            context.serverCodecModeSupport,
                            context.negotiatedWidth, context.negotiatedHeight,
                            context.streamConfig.getRefreshRate(), context.streamConfig.getBitrate(),
                            context.negotiatedPacketSize, context.negotiatedRemoteStreaming,
                            context.streamConfig.getAudioConfiguration().toInt(),
                            clueVideoFormats, // CLUE: see above
                            context.streamConfig.getClientRefreshRateX100(),
                            context.riKey.getEncoded(), ib.array(),
                            context.videoCapabilities,
                            context.streamConfig.getColorSpace(),
                            context.streamConfig.getColorRange());
                    if (ret != 0) {
                        // LiStartConnection() failed, so the caller is not expected
                        // to stop the connection themselves. We need to release their
                        // semaphore count for them.
                        connectionAllowed.release();
                        return;
                    }
                }
            }
        }).start();
    }
    
    public void sendMouseMove(final short deltaX, final short deltaY)
    {
        if (!isMonkey) {
            MoonBridge.sendMouseMove(deltaX, deltaY);
            com.clue.trace.TraceSession.inputSent(); // CLUE
        }
    }

    public void sendMousePosition(short x, short y, short referenceWidth, short referenceHeight)
    {
        if (!isMonkey) {
            MoonBridge.sendMousePosition(x, y, referenceWidth, referenceHeight);
            com.clue.trace.TraceSession.inputSent(); // CLUE
        }
    }

    public void sendMouseMoveAsMousePosition(short deltaX, short deltaY, short referenceWidth, short referenceHeight)
    {
        if (!isMonkey) {
            MoonBridge.sendMouseMoveAsMousePosition(deltaX, deltaY, referenceWidth, referenceHeight);
            com.clue.trace.TraceSession.inputSent(); // CLUE
        }
    }

    public void sendMouseButtonDown(final byte mouseButton)
    {
        if (!isMonkey) {
            MoonBridge.sendMouseButton(MouseButtonPacket.PRESS_EVENT, mouseButton);
            com.clue.trace.TraceSession.inputSent(); // CLUE
        }
    }
    
    public void sendMouseButtonUp(final byte mouseButton)
    {
        if (!isMonkey) {
            MoonBridge.sendMouseButton(MouseButtonPacket.RELEASE_EVENT, mouseButton);
            com.clue.trace.TraceSession.inputSent(); // CLUE
        }
    }
    
    public void sendControllerInput(final short controllerNumber,
            final short activeGamepadMask, final int buttonFlags,
            final byte leftTrigger, final byte rightTrigger,
            final short leftStickX, final short leftStickY,
            final short rightStickX, final short rightStickY)
    {
        if (!isMonkey) {
            MoonBridge.sendMultiControllerInput(controllerNumber, activeGamepadMask, buttonFlags,
                    leftTrigger, rightTrigger, leftStickX, leftStickY, rightStickX, rightStickY);
        }
    }

    public void sendKeyboardInput(final short keyMap, final byte keyDirection, final byte modifier, final byte flags) {
        if (!isMonkey) {
            MoonBridge.sendKeyboardInput(keyMap, keyDirection, modifier, flags);
            com.clue.trace.TraceSession.inputSent(); // CLUE
        }
    }
    
    public void sendMouseScroll(final byte scrollClicks) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResScroll((short)(scrollClicks * 120)); // WHEEL_DELTA
        }
    }

    public void sendMouseHScroll(final byte scrollClicks) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResHScroll((short)(scrollClicks * 120)); // WHEEL_DELTA
        }
    }

    public void sendMouseHighResScroll(final short scrollAmount) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResScroll(scrollAmount);
            com.clue.trace.TraceSession.inputSent(); // CLUE
        }
    }

    public void sendMouseHighResHScroll(final short scrollAmount) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResHScroll(scrollAmount);
            com.clue.trace.TraceSession.inputSent(); // CLUE
        }
    }

    public int sendTouchEvent(byte eventType, int pointerId, float x, float y, float pressureOrDistance,
                              float contactAreaMajor, float contactAreaMinor, short rotation) {
        if (!isMonkey) {
            int clueRet = MoonBridge.sendTouchEvent(eventType, pointerId, x, y, pressureOrDistance,
                    contactAreaMajor, contactAreaMinor, rotation);
            com.clue.trace.TraceSession.inputSent(); // CLUE
            return clueRet;
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendPenEvent(byte eventType, byte toolType, byte penButtons, float x, float y,
                            float pressureOrDistance, float contactAreaMajor, float contactAreaMinor,
                            short rotation, byte tilt) {
        if (!isMonkey) {
            int clueRet = MoonBridge.sendPenEvent(eventType, toolType, penButtons, x, y, pressureOrDistance,
                    contactAreaMajor, contactAreaMinor, rotation, tilt);
            com.clue.trace.TraceSession.inputSent(); // CLUE
            return clueRet;
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendControllerArrivalEvent(byte controllerNumber, short activeGamepadMask, byte type,
                                          int supportedButtonFlags, short capabilities) {
        return MoonBridge.sendControllerArrivalEvent(controllerNumber, activeGamepadMask, type, supportedButtonFlags, capabilities);
    }

    public int sendControllerTouchEvent(byte controllerNumber, byte eventType, int pointerId,
                                        float x, float y, float pressure) {
        if (!isMonkey) {
            return MoonBridge.sendControllerTouchEvent(controllerNumber, eventType, pointerId, x, y, pressure);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendControllerMotionEvent(byte controllerNumber, byte motionType,
                                         float x, float y, float z) {
        if (!isMonkey) {
            return MoonBridge.sendControllerMotionEvent(controllerNumber, motionType, x, y, z);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public void sendControllerBatteryEvent(byte controllerNumber, byte batteryState, byte batteryPercentage) {
        MoonBridge.sendControllerBatteryEvent(controllerNumber, batteryState, batteryPercentage);
    }

    public void sendUtf8Text(final String text) {
        if (!isMonkey) {
            MoonBridge.sendUtf8Text(text);
        }
    }

    // CLUE: Apollo server commands, ported from Artemis. Returns false if the host can't take it.
    public boolean sendExecServerCmd(final int cmdId) {
        if (!isMonkey) {
            return MoonBridge.sendExecServerCmd(cmdId) == 0;
        }
        return false;
    }

    public static String findExternalAddressForMdns(String stunHostname, int stunPort) {
        return MoonBridge.findExternalAddressIP4(stunHostname, stunPort);
    }
}
