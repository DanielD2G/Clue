# VibeCodec on the Legion Tab

Use [VibeCodec at 86613f1](https://github.com/DanielD2G/VibeCodec/tree/86613f15947c156e0eb4b7b8b77e8dd089d0e498) and the `codex/vibecodec-support` branches of Clue and the host. The Windows adapter is built in the ClueHost checkout and works with either host. Keep Clue, ClueHost, ClueLight and VibeCodec in sibling directories.

Run these commands in PowerShell from the directory containing the checkouts. Use the regular build prerequisites for the host and Clue, plus MSYS2 UCRT64 at `C:\msys64`, GCC with C++20 support, Ninja, CMake, Python 3.10+ and a Vulkan-capable RTX.

```powershell
git clone https://github.com/DanielD2G/VibeCodec.git
git -C VibeCodec checkout --detach 86613f15947c156e0eb4b7b8b77e8dd089d0e498
.\ClueHost\tools\clue\vibecodec\build.ps1 -Codec .\VibeCodec
.\Clue\ClueClient\tools\build-vbc2.ps1 -Codec .\VibeCodec
adb install -r .\Clue\ClueClient\app\build\outputs\apk\debug\app-debug.apk
```

The Windows script runs a 165-frame D3D11 capture-texture test with a forced refresh and an independent NV12 decoder. Place the complete `ClueHost\build\vibecodec` directory (DLL and shaders) next to the test host executable **before** startup. Treat the directory as executable code. Use a trusted build and the same permissions as the host installation. No service changes are required by the scripts.

## First paired stream

1. Use one test host at a time. Keep the usual host stopped while testing a host that shares its ports or drivers. Enable AV1 support on the RTX. Use SDR capture and disable HDR on the Windows display.
2. Open **Clue (VBC2)** on the Legion Tab TB323FU with Android 13 or newer. Pair the separate debug app with the test host. Allow the desired refresh rate for this package in the tablet's display settings.
3. In **Settings → Stream → Video codec**, choose **VibeCodec (VBC2)**. Set resolution, FPS and bitrate as usual. Clue respects per-game overrides. Start with Desktop and reconnect to change profiles.
4. Confirm **VibeCodec (VBC2) active** after the first frame. The frame meter identifies VBC2 and the ClueVBC2 log shows the negotiated profile. Check audio, controls, recovery after packet loss and disconnect.
5. Choose **Automatic** or a different codec to return to ordinary streaming. Changing the bitrate alone keeps VBC2 selected. A missing or outdated adapter stops launch until the user chooses another codec or restores the matching host.

## Profile limits

Use 8-bit SDR, even dimensions starting at 320 × 180, up to 4096 pixels per axis and 8192 tiles of 32 × 32. The allowed range is 24–240 FPS and 10–300 Mbps, subject to a resolution-dependent minimum. At 3040 × 1904 and 165 FPS the minimum is 83 Mbps on the whole-Mbps slider. That floor only ensures recovery fits. For more detail per pixel try 2560 × 1600 at 120 FPS and 300 Mbps. Actual device throughput requires a paired test.

## Frame meter and display

The full meter and the quick menu label the negotiated stream **VBC2**. The paired client draws to an EGL back buffer, waits for the GL fence and posts one complete frame with swap interval zero. When Android selects a lower refresh rate, Clue decodes the reference chain at the source rate and posts the newest available picture at the display rate. The final picture is posted even if the host goes idle. The standalone TCP diagnostic still uses a single front buffer.

The meter counts successful posts. In the paired VBC2 frame trace, decode output marks Vulkan completion, release marks GL completion and present marks the return from the EGL swap. These timestamps do not measure panel scanout. The first one-second sample is logged under **ClueVBC2** even when per-frame tracing is disabled.

## Wire contract and limits

A paired host with the matching adapter advertises `ClueVbc2Version=2` alongside AV1 Main8. The opt-in debug client requests `a=x-clue-vbc2:2` in RTSP ANNOUNCE. Both sides reject mismatched profiles and previous versions. The existing AV1 packetizer transports opaque VBF2 records with the negotiated FEC and encryption. An independent picture resets the reference after loss. A stock AV1 request still receives AV1.

The [streaming specification](https://github.com/DanielD2G/VibeCodec/blob/86613f15947c156e0eb4b7b8b77e8dd089d0e498/STREAM.md) documents the rate model and offline checks. Actual network overhead, retransmissions and real-time performance need verification. Use native 8-bit BGRA/RGBA capture. A separately composited hardware pointer may be absent. Standalone TCP measurements cover a different path.
