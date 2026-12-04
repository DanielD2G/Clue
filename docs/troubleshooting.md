# Troubleshooting Clue

Short fixes for the problems people actually hit. If none of these help, [open an issue](https://github.com/DanielD2G/Clue/issues) and include what you see on screen and your tablet model.

- [My PC does not show up](#my-pc-does-not-show-up)
- [Pairing fails](#pairing-fails)
- [Clue cannot connect, or the stream drops](#clue-cannot-connect-or-the-stream-drops)
- [My PC shows up as NVIDIA GameStream](#my-pc-shows-up-as-nvidia-gamestream)
- [The picture stutters](#the-picture-stutters)
- [The panel stays at 120 Hz or drops to 60 Hz](#the-panel-stays-at-120-hz-or-drops-to-60-hz)
- [It feels slower than it should](#it-feels-slower-than-it-should)
- [Sending a useful bug report](#sending-a-useful-bug-report)

## My PC does not show up

Clue finds hosts on your local network on its own (mDNS). If your PC is missing from the host picker:

1. Check that ClueHost is running on the PC: the `ClueHostService` Windows service should be running, and the desktop app (`C:\ClueHost\cluehost-app.exe`) shows the host status under **Logs** and **Maintenance**. The web UI at https://localhost:57990 should open too.
2. Check that the tablet and the PC are on the **same network**. A guest network, a second router or a VPN on the tablet keeps them apart.
3. Turn off **client isolation** (also called AP isolation) on your Wi-Fi if your router has it.
4. Add the PC by hand: host picker → **Add PC** → the PC's local IP address (`ipconfig` on the PC shows it).

## Pairing fails

- Type the PIN on the PC while Clue is still showing it, on the **Pair** page of the ClueHost desktop app, together with a name for the tablet. Without the desktop app, the web UI does the same at **https://localhost:57990/pair** (**Devices → Pair**).
- If the tablet was paired before (for example after reinstalling Clue with a new signing key), remove the old device under **Devices** in ClueHost and pair again.
- Installing a Clue update over the existing app keeps the pairing. Uninstalling Clue loses it.

## Clue cannot connect, or the stream drops

A ClueHost installed with `tools/clue/install.sh` uses base port 57989, so it does not clash with Vibepollo on 47989. These are its ports:

| Protocol | Ports |
|---|---|
| TCP | 57984 (HTTPS), 57989 (HTTP), 57990 (web UI), 58010 (RTSP) |
| UDP | 57998 (video), 57999 (control), 58000 (audio) |

If you changed `port` in ClueHost's config, every port moves with it by the same amount.

When a connection fails, Clue lists the ports it found blocked, but it names them by the standard Moonlight numbers, 10000 lower than ClueHost's: **TCP 47984, 47989, 48010** and **UDP 47998, 47999, 48000** stand for 57984, 57989, 58010, 57998, 57999 and 58000. Clue may also list **UDP 48010**, a standard Moonlight port that ClueHost does not use.

- ClueHost's setup script allows the program through the Windows firewall on **Private** networks only. Make sure Windows sees your network as Private (**Settings → Network & internet → your connection → Private network**).
- If you use a third-party firewall, allow ClueHost there too.
- If a firewall or antivirus asked a question when ClueHost first started, make sure it was allowed.
- Streaming outside your home network is not something Clue is tuned or tested for.

## My PC shows up as NVIDIA GameStream

NVIDIA retired GameStream, and Clue does not support it or any host other than ClueHost. Install [ClueHost](https://github.com/DanielD2G/ClueHost#readme) on that PC, pair again, and remove the old GameStream entry from the host picker.

## The picture stutters

- Keep **Settings → Video frame pacing** on **Clue adaptive (recommended)**. It holds each frame just long enough to land on a clean vsync.
- Put the tablet on **5 GHz** Wi-Fi, close to the router, and connect the PC by cable. Other downloads or streams on the same network show up as late frames.
- Keep the **frame rate equal to your panel's refresh rate** (the default). A rate the panel cannot divide evenly forces repeated frames.
- Leave **Enable system equalizer support** off unless you need it: audio effects add latency.

## The panel stays at 120 Hz or drops to 60 Hz

This is mostly a Lenovo Legion Tab issue. Lenovo's game mode caps apps listed as games at 120 Hz, and that system cap overrides what Clue asks for.

1. Use the **standard** APK (not the `game` one).
2. In **Legion Space**, remove Clue from the game list or game booster.
3. In **Settings → Display → Refresh rate**, add Clue to **Applications that use high refresh rate**.

Clue's default frame rate follows the highest refresh rate the system lets it use. If you pick 165 fps by hand while the system holds Clue at 144 Hz, Android has no clean divisor and drops the panel to **60 Hz**. Pick 144, or lift the cap with the steps above.

On Xiaomi/POCO tablets, the `game` APK lets Game Turbo treat Clue as a game.

## It feels slower than it should

- Leave the bitrate near the default (80 Mbps). Clue goes up to 300 Mbps, but past what your Wi-Fi carries comfortably, the network queue grows and so does latency.
- Keep the codec on **Automatic** (HEVC). AV1 decodes more slowly on the tablets Clue has been measured on.
- Turn on the frame meter (**Settings → Advanced → Show performance stats while streaming**). It shows where the time goes: network, decode, time to screen and input-to-send, as p50 and p99.

## Sending a useful bug report

With **performance traces** on (**Settings → Clue**, on by default), Clue saves the timing of every frame and input of a session on the tablet, in `Android/data/com.clue.client/files/traces/`. Nothing is uploaded. To attach a session to an issue, copy its folder to your PC over USB debugging:

```bash
adb pull /sdcard/Android/data/com.clue.client/files/traces/
```

The [privacy policy](privacy.md) lists exactly what a trace contains.
