# 2026-11-13 — Presenter: keep-if-ready and more margin (Legion TB323FU)

**Client:** Lenovo Legion Tab TB323FU, panel at 165 Hz. **Host:** Vibepollo, "Clue Bitrate Test", HEVC 150 Mbps at 165 fps (P1), capturing from the Sunshine Virtual Display at 660 Hz.
**Network:** PrismPulse (Puppis S1, channel 149 at 80 MHz) in every run.
**Protocol:** `tools/sweep.sh 120 "forceh265 150000 165"` with `CLUE_PRESENT=<variant>`, 3 interleaved rounds in rotated order (base, ready, ready-margin / ready, ready-margin, base / ready-margin, base, ready). Data in `traces/present-ab/`.

## Variants (`am start --es clue_present <name>`)

| Variant | Safety | Margin | keepIfReady |
|---|---|---|---|
| `base` (what there was) | 0.5 ms | 95th percentile | no |
| `ready` | 0.5 ms | 95th percentile | yes |
| `ready-margin` | 1.5 ms | 99th percentile | yes |

**keepIfReady:** if the host timestamp asks to move a frame to a later vsync, but the frame already came out of the decoder in time for its own vsync, it stays on that vsync.

## Why

- The traces from the router runs (`2026-11-13-router-ab-puppis-vs-home.md`) showed that 85% of the repeats *scheduled* by the presenter (472 of 558) were avoidable: the frame was ready with a median of 3–5 ms to spare for the previous vsync.
- The host marks about 1–3% of frames with the timestamp shifted by 0.25 vsync (interval pairs of 1.25 / 0.75), which is one tick of the 660 Hz virtual display.
- But those repeats are only part of the on-screen stutter: the rest are frames that come out of the decoder after their deadline, almost always because of late delivery from the host or the network. In the simulator (`tools/presenter-sim.sh`), keepIfReady alone lowered cadence errors by only 20–30%; with more margin, 30–73%. More margin **without** keepIfReady made it worse.

## Result on the tablet (real cadence, SurfaceFlinger)

| Run | 1-vsync intervals | 2-vsync intervals | sd | Complete→screen p50 / p95 / p99 | queue→present p50 |
|---|---|---|---|---|---|
| base-1 | 98.2% | 1.8% | 1.30 ms | 17.64 / 20.93 / 21.82 | 16.89 |
| base-2 | 98.9% | 1.1% | 0.83 ms | 16.14 / 19.21 / 20.40 | 14.93 |
| base-3 | 99.3% | 0.7% | 0.74 ms | 17.35 / 21.43 / 22.12 | 16.64 |
| ready-1 | 99.3% | 0.7% | 0.72 ms | 16.47 / 19.22 / 19.90 | 15.32 |
| ready-2 | 99.2% | 0.8% | 0.87 ms | 16.08 / 19.22 / 19.79 | 15.25 |
| ready-3 | 98.8% | 1.2% | 0.87 ms | 16.53 / 19.25 / 20.06 | 15.86 |
| ready-margin-1 | 99.9% | 0.1% | 0.20 ms | 18.28 / 21.06 / 22.30 | 17.19 |
| ready-margin-2 | 99.8% | 0.2% | 0.64 ms | 17.79 / 21.19 / 22.01 | 16.73 |
| ready-margin-3 | 99.8% | 0.2% | 0.72 ms | 18.58 / 22.29 / 23.10 | 18.36 |

(ms. PC → tablet ping during the 9 runs: p99 6.1–6.8 ms, over 20 ms in 0–0.05%. Temperature after each run: CPU 35–46 °C.)

| Variant | Irregular intervals (mean, range) | Complete→screen p50 (mean) |
|---|---|---|
| base | 1.2% (0.7–1.8%) | 17.0 ms |
| ready | 0.9% (0.7–1.2%) | 16.4 ms |
| ready-margin | **0.17% (0.1–0.2%)** | 18.2 ms |

## Reading

- **`ready-margin` cuts stutter about 7 times** compared with `base` (0.17% vs 1.2%), and the ranges do not overlap in any of the three rounds. It costs **about 1.2 ms** of latency at the median.
- **`ready` alone cannot be told apart from `base`** with three runs: the ranges overlap. Latency is the same or slightly lower.
- Temperature does not explain the run-to-run variation.

## Limits

- Three 120 s runs per variant, a single network and a single content (noise at 150 Mbps).
- "More margin without keepIfReady" was not measured on the tablet; only the simulator indicates that it is worse.
- Not measured on the POCO Pad or on the home Wi-Fi, where there are more frames late because of the network.
- The default was validated with a single extra run (see below).

## Decision

`ready-margin` is the default presenter since 2026-11-13 (`PresentPolicy.DEFAULT_VARIANT`). `--es clue_present base` goes back to the previous policy for comparison, and `--es clue_present default` clears a variant saved by a measurement script.

Verification with the app with no saved variant (`traces/20261113-144142`, the trace records `present=ready-margin`): 99.8% of 1-vsync intervals, sd 0.34 ms, complete→screen p50 18.88 ms.
