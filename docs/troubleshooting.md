# Troubleshooting Clue

Short fixes for the problems people hit. If none of them helps, [open an issue](https://github.com/DanielD2G/Clue/issues) with what you see on screen, your tablet model and your host.

- [My PC does not show up](#my-pc-does-not-show-up)
- [Pairing fails](#pairing-fails)
- [Clue cannot connect, or the stream drops](#clue-cannot-connect-or-the-stream-drops)
- [My PC shows up as NVIDIA GameStream](#my-pc-shows-up-as-nvidia-gamestream)
- [The picture stutters](#the-picture-stutters)
- [The panel stays at 120 Hz or drops to 60 Hz](#the-panel-stays-at-120-hz-or-drops-to-60-hz)
- [It feels slower than it should](#it-feels-slower-than-it-should)
- [Sending a useful bug report](#sending-a-useful-bug-report)

## My PC does not show up

Clue finds hosts on your local network on its own, over mDNS. If your PC is missing from the host picker:

1. Check that the host is running on the PC.
   - **Rubylight:** the console at https://localhost:47990 opens, and its tray icon is there.
   - **ClueHost:** the `ClueHostService` Windows service is running, and the desktop app (`C:\ClueHost\cluehost-app.exe`) shows the host status under **Logs** and **Maintenance**.
2. Check that the tablet and the PC are on the same network. A guest network, a second router or a VPN on the tablet keeps them apart.
3. Turn off client isolation, also called AP isolation, on your Wi-Fi if your router has it.
4. Add the PC by hand: in the host picker, choose **Add PC** and type the PC's local IP address. `ipconfig` on the PC shows it.

## Pairing fails

- Type the PIN on the PC while Clue still shows it.
  - **Rubylight:** on the **Devices** page of the console at https://localhost:47990.
  - **ClueHost:** on the **Pair** page of the desktop app, with a name for the tablet. The web UI does the same at https://localhost:57990/pair.
- If the tablet was paired before, for example before a reinstall of Clue with a new signing key, remove the old device in the host's device list and pair again.
- Installing a Clue update over the existing app keeps the pairing. Uninstalling Clue loses it.

## Clue cannot connect, or the stream drops

The two hosts use different ports.

| Host | TCP | UDP |
|---|---|---|
| Rubylight | 47984 (HTTPS), 47989 (HTTP), 47990 (console), 48010 (RTSP) | 47998 (video), 47999 (control), 48000 (audio) |
| ClueHost, installed with `tools/clue/install.sh` | 57984 (HTTPS), 57989 (HTTP), 57990 (web UI), 58010 (RTSP) | 57998 (video), 57999 (control), 58000 (audio) |

ClueHost uses base port 57989 so it does not clash with a Vibepollo install on 47989. If you change `port` in ClueHost's config, every port moves by the same amount.

When a connection fails, Clue lists the ports it found blocked, by the standard Moonlight numbers: TCP 47984, 47989 and 48010, UDP 47998, 47999 and 48000. Those are Rubylight's real ports. On ClueHost, add 10000 to each. Clue may also list UDP 48010, a standard Moonlight port that neither host uses.

- Both hosts add a Windows firewall rule when they install. ClueHost's rule covers Private networks only, so make sure Windows sees your network as Private: in Windows Settings, open Network & internet, then your connection, and choose Private network.
- If you use a third-party firewall, allow the host there too.
- If a firewall or antivirus asked a question when the host first started, make sure it was allowed.
- Clue is not tuned or tested for streaming outside your home network.

## My PC shows up as NVIDIA GameStream

NVIDIA retired GameStream, and Clue does not support it. Install [Rubylight](https://github.com/RamazanKara/Rubylight) or [ClueHost](https://github.com/DanielD2G/ClueHost#readme) on that PC, pair again, and remove the old GameStream entry from the host picker.

## The picture stutters

- Put the tablet on 5 GHz Wi-Fi, close to the router, and connect the PC by cable. Other downloads or streams on the same network show up as late frames.
- Keep the frame rate equal to your panel's refresh rate, which is the default. A rate the panel cannot divide evenly forces repeated frames.

## The panel stays at 120 Hz or drops to 60 Hz

This happens mostly on the Lenovo Legion Tab. Lenovo's game mode caps apps listed as games at 120 Hz, and that system cap overrides what Clue asks for.

1. Use the standard APK, not the `game` one.
2. In Legion Space, remove Clue from the game list or game booster.
3. In Android Settings, under Display and Refresh rate, add Clue to **Applications that use high refresh rate**.

Clue's default frame rate follows the highest refresh rate the system lets it use. If you pick 165 fps by hand while the system holds Clue at 144 Hz, Android has no clean divisor and drops the panel to 60 Hz. Pick 144, or lift the cap with the steps above.

On Xiaomi and POCO tablets, the `game` APK lets Game Turbo treat Clue as a game.

## It feels slower than it should

- Leave the bitrate near the default of 80 Mbps. Clue goes up to 300 Mbps, but past what your Wi-Fi carries, the network queue grows and so does latency.
- Keep the codec on **Automatic** (HEVC). AV1 decodes more slowly on the tablets Clue has been measured on.
- Turn on the frame meter: in Settings, under Advanced, **Show performance stats while streaming**. It shows network, decode, time to screen and input-to-send, as p50 and p99.

## Sending a useful bug report

With **performance traces** on (in Settings under Clue, on by default), Clue saves the timing of every frame and input of a session on the tablet, in `Android/data/com.clue.client/files/traces/`. Nothing is uploaded. To attach a session to an issue, copy its folder to your PC over USB debugging:

```bash
adb pull /sdcard/Android/data/com.clue.client/files/traces/
```

The [privacy policy](privacy.md) lists what a trace contains.
