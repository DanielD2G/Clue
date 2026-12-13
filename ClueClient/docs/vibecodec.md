# VibeCodec on the Legion Tab

Use [VibeCodec at 53811f6](https://github.com/DanielD2G/VibeCodec/tree/53811f6ab9ff65efeb6e22edb2b2c3591127190c) and the `codex/vibecodec-support` branches of Clue and the host. The Windows adapter is built in the ClueHost checkout and works with either host. Keep Clue, ClueHost, ClueLight and VibeCodec in sibling directories.

Run these commands in PowerShell from the directory containing the checkouts. Use the regular build prerequisites for the host and Clue, plus MSYS2 UCRT64 at `C:\msys64`, GCC with C++20 support, Ninja, CMake, Python 3.10+ and a Vulkan-capable RTX.

```powershell
git clone https://github.com/DanielD2G/VibeCodec.git
git -C VibeCodec checkout --detach 53811f6ab9ff65efeb6e22edb2b2c3591127190c
.\ClueHost\tools\clue\vibecodec\build.ps1 -Codec .\VibeCodec
.\Clue\ClueClient\tools\build-vbc2.ps1 -Codec .\VibeCodec
adb install -r .\Clue\ClueClient\app\build\outputs\apk\debug\app-debug.apk
```

The Windows script runs a 165-frame D3D11 capture-texture test with a forced refresh and an independent NV12 decoder. Place the complete `ClueHost\build\vibecodec` directory (DLL and shaders) next to the test host executable **before** startup. Treat the directory as executable code. Use a trusted build and the same permissions as the host installation. No service changes are required by the scripts.

## First paired stream

1. Use one test host at a time. Keep the usual host stopped while testing a host that shares its ports or drivers. Enable AV1 support on the RTX. Use SDR capture and disable HDR on the Windows display.
2. Open **Clue (VBC2)** on the Legion Tab TB323FU with Android 13 or newer. Pair the separate debug app with the test host. Allow 165 Hz for this package in the tablet's display settings.
3. In **Settings → Stream → Video codec**, choose **VibeCodec (VBC2)**. The entry requires a paired PC advertising VBC2 v1 and AV1 Main8. It applies 3040 × 1904, 165 FPS, 300 Mbps and SDR for this PC while selected, leaving saved settings and per-game overrides intact. Start with Desktop. Avoid live profile changes.
4. Look for **VibeCodec (VBC2) active** after the first frame. For diagnostics, check `adb logcat -s ClueVBC2` for `First paired VBC2 frame presented` and the host log for `VBC2 encoder active`. AV1 in a generic overlay only describes the packet framing. Check picture updates, controller input, audio, recovery after loss and disconnect.
5. Choose **Automatic** or another codec to return to ordinary streaming. Setting 300 Mbps alone never enables VBC2. If the host stops offering the selected codec, Clue asks you to choose another codec before launching.

## Frame meter and display

The full meter and the quick menu label the negotiated stream **VBC2**. The paired client draws to an EGL back buffer, waits for the GL fence and posts one complete frame with swap interval zero. When Android selects a lower refresh rate, Clue decodes the reference chain at the source rate and posts the newest available picture at the display rate. The final picture is posted even if the host goes idle. The standalone TCP diagnostic still uses a single front buffer.

The meter counts successful posts. In the paired VBC2 frame trace, decode output marks Vulkan completion, release marks GL completion and present marks the return from the EGL swap. These timestamps do not measure panel scanout. The first one-second sample is logged under **ClueVBC2** even when per-frame tracing is disabled.

## Wire contract and limits

A paired host with the adapter advertises `ClueVbc2Version=1` alongside its AV1 Main8 transport capability. Only the matching debug client requests `a=x-clue-vbc2:1` in RTSP ANNOUNCE. Version 1 uses the existing whole-picture AV1 packetizer for its exact lengths, frame types, FEC, and negotiated encryption. The payload is a complete VBC2 record. An independent palette or intra record resets the reference after loss. A stock AV1 request still receives AV1.

The codec uses a fixed 300 Mbps link model. Real RTP overhead, retransmissions and dynamic rate changes have not been validated against that model. Native 8-bit BGRA/RGBA captures are supported. A separately composited hardware pointer may be absent. This is a paired streaming experiment. Timing from the separate TCP benchmark does not measure this path.
