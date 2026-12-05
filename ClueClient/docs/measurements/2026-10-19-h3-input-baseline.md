# H3 — input baseline (2026-10-19)

## Conditions

- **Clue:** H3 build with Tasks 1 and 2 and "Clue adaptive" pacing, on the POCO Pad with a wall charger.
- **Host:** Vibepollo 2.0.1 in Desktop, with `capture = ddx`.
  - Stream measured on the tablet's clock: 120.055 fps.
  - Panel: 119.998 Hz, which gives a beat of ~17 s.
- **Host page:** `tools/host/gamepad-photon.html` full screen in Chrome, in an isolated profile.
- **Test:** `tools/photon.sh 100 clue`, 2 runs.
  - Synthetic gamepad 0, A every 400 ms.
  - 2 unmeasured warm-up presses: Chrome only exposes the gamepad to the page after its first press.

## Results

| Segment | p50 | p95 | p99 | Source |
|---|---|---|---|---|
| Gamepad event → packet on the air (Clue) | 0.34 ms | 0.46 ms | 0.75 ms | `inputwire.csv`, 206 packets, 0 negative |
| Button → frame queued on the tablet | 33.1–33.2 ms | 45.8–47.2 ms | 48.2–49.5 ms | `photon.sh`, 100/100 detected in each run |
| Queued frame → on screen | 20.1 ms | — | 28.4 ms | `measure.sh` (SurfaceFlinger) |
| Decode | 10.5 ms | 12.0 ms | 17.3 ms | trace |
| **Button → photon (sum of p50s)** | **~53 ms** | | | |

- **Real photon:** `PixelCopy` on a `SurfaceView` reads the last **queued** buffer. The real photon is computed by adding queue → present to it.
- **Remainder:** ~22 ms are left between the air and the queued frame, not counting decode. That time is the outbound network, the host (the page reads the gamepad in `requestAnimationFrame`, Chrome composites, capture and encode, ~2.3 ms of host processing) and the return network.

## What it means for H3

- **Sending in Clue:** Clue's segment is already below 1 ms. Tasks 4 (thread priority) and 6 (immediate send) can gain at most ~0.3 ms. That is less than the run-to-run variation of button → frame (±0.1 ms at p50, ±1.5 ms at p95), so they cannot be validated with this measurement.
- **Packet loss:** Task 5 (unreliable state with redundancy) changes nothing without loss, because today there is 0 % packet loss. Its value is in the p99 with Wi-Fi loss: a lost reliable packet waits for the ENet retransmission, which takes one RTT or more.
- **Where the big segments are:** host and network (~22 ms), presenter plus SurfaceFlinger (~20 ms) and decode (~10.5 ms).
