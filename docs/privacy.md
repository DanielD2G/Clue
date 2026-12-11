# Clue privacy policy

*Last updated: 2026-12-11. Applies to Clue 0.1.0.*

Clue is an open-source game streaming client. It has no accounts, no ads, no analytics and no crash reporting, and the project runs no servers of its own. This page describes everything the app sends over the network or keeps on your device, so you can check it against [the source code](https://github.com/DanielD2G/Clue).

## What stays on your device

| Data | Why | Where |
|---|---|---|
| The PCs you add: name, addresses, ID and the MAC address used to wake them | To find and reconnect to your PCs | App storage |
| A client certificate and key, created on first use | To pair with your PCs and encrypt the connection | App storage |
| Box art and app lists from your PCs | To show the Library | App cache |
| Your settings | To keep your choices between sessions | App storage |
| **Performance traces** (on by default, **Settings**, then **Clue**) | To measure latency and cadence | `Android/data/com.clue.client/files/traces/` |

A performance trace holds timing data only: for each video frame, when it arrived, was decoded and was shown; for each input event, its type (controller, mouse, keyboard or touch) and when it was sent; plus audio counters. It does **not** record which keys or buttons you pressed, the video, or the audio. Traces never leave the tablet unless you copy them off yourself. Turning the switch off stops new traces; uninstalling Clue deletes all of the above.

## What goes to your PCs

Clue talks to the PCs you pair with on your local network: it sends your controller, touch, mouse and keyboard input and your stream settings, and receives video, audio and app lists. When the host supports them, Clue also sends timing reports: how early each frame was ready before the display refresh (Rubylight phase lock), how much video it lost each second (Rubylight FEC reports), and its clock for the frame timing exchange (ClueHost capture timing). The device name the host shows is the one set on the host when pairing. When you use **Upload Clipboard** in the Quick Menu, Clue sends your tablet's clipboard text to the PC; **Fetch Clipboard** brings the PC's clipboard back. Waking a PC sends Wake-on-LAN packets to every address Clue knows for it (including the saved public address) and to your local broadcast address.

## What goes to third-party servers

Clue inherits two network checks from Moonlight. Both use servers run by the Moonlight project, not by Clue, and the [Moonlight privacy policy](https://moonlight-stream.org/privacy.html) covers them. Like any server you connect to, they see your public IP address.

| Server | When Clue contacts it | What for |
|---|---|---|
| `stun.moonlight-stream.org` (STUN, UDP 3478) | When it finds a new PC on your local network | Learns your network's public address and saves it as the PC's remote address |
| `android.conntest.moonlight-stream.org` | When a connection fails, when adding a PC by hand fails, or when you run **Test network** on a PC | Checks whether your network blocks the ports streaming needs |

## Help pages

The help buttons in Clue open pages of this repository on GitHub, in your browser (or in a built-in web view on Android TV devices). [GitHub's privacy statement](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement) applies to those pages.

## Questions

Open an issue at [github.com/DanielD2G/Clue/issues](https://github.com/DanielD2G/Clue/issues).
