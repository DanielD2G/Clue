package com.limelight.nvstream;

import com.limelight.nvstream.http.ComputerDetails;

import java.security.cert.X509Certificate;

import javax.crypto.SecretKey;

public class ConnectionContext {
    public ComputerDetails.AddressTuple serverAddress;
    public int httpsPort;
    public X509Certificate serverCert;
    public StreamConfiguration streamConfig;
    public NvConnectionListener connListener;
    public SecretKey riKey;
    public int riKeyId;
    
    // This is the version quad from the appversion tag of /serverinfo
    public String serverAppVersion;
    public String serverGfeVersion;
    public int serverCodecModeSupport;

    // This is the sessionUrl0 tag from /resume and /launch
    public String rtspSessionUrl;
    
    public int negotiatedWidth, negotiatedHeight;
    public boolean negotiatedHdr;

    public int negotiatedRemoteStreaming;
    public int negotiatedPacketSize;

    public int videoCapabilities;

    // CLUE: serverinfo KeyboardLayoutVersion (Rubylight keyboard layout, 0x553E), 0 when absent
    public int keyboardLayoutVersion;

    // CLUE: serverinfo FecControlVersion (Rubylight), 0 when absent
    public int fecControlVersion;

    // CLUE: the host takes rlConfirmReplace (com.clue.net.ReplaceConfirmation), and whether the
    // next launch is the user's yes to closing the game another device plays
    public boolean replaceConfirmation;
    public boolean confirmReplace;
    // CLUE: the display choice's launch parameters (com.clue.net.HostDisplayChoice), "" when none
    public String hostDisplayParameters = "";

    // CLUE: serverinfo lists RustHostLastFailure (Rubylight): a failure dialog may ask for the reason
    public boolean hostReportsFailures;

    // CLUE: the paired serverinfo answer read before the launch, for the host fields that
    // com.clue.net reads itself (com.clue.net.ServerInfoXml); null before the first start
    public String serverInfo;

    // CLUE: serverinfo TextInputVersion (Rubylight text field notices, 0x553B), 0 when absent
    public int textInputVersion;

    // CLUE: the Rubylight HDR format to ask for (com.clue.hdr.HdrFormats.pick), 0 for none, and
    // whether the stream fell back to SDR because the host offers none of the formats it needed
    public int hdrFormat;
    public boolean hdrFormatUnavailable;
}
