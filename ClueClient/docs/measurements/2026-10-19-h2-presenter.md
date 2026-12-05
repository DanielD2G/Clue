# H2 — Clue presenter vs Balanced (2026-10-19)

First measurement of the vsync-aligned presenter, the `clue` pacing mode, against upstream's Balanced pacer. Both run on the same build, with the decoder's `operating-rate` and qti keys active.

## Conditions

- The same as the [baseline](2026-10-19-baseline-clue-0.1.md): Vibepollo 2.0.1 in Desktop with `capture = ddx`, 2560×1600, 120 fps and 80 Mbps HEVC, and the same motion page.
- The host delivered between 120.1 and 120.2 fps.
- 4 alternated runs: Clue, Balanced, Balanced, Clue. In each one:
  - 120 s of cadence (`tools/cadence.sh`);
  - 30 s of real queue → present;
  - Clue trace for the decoder output → release wait.

## New metric: real presentation

`onFrameRendered` does not give the real presentation time. In the Balanced pacer it returns the `frameTime` of the vsync the frame was released with, which has already passed. That is why the trace's "to screen" cannot be compared across modes.

The real time comes from SurfaceFlinger's frametimeline. For each buffer of the video layer it is taken from **Actual End**, when the buffer was queued, to **Actual Present**.

From decoder output to screen:

- **Balanced:** output → release wait (trace) + queue → present (SurfaceFlinger).
- **Clue:** releases as soon as the frame comes out (~1 ms), so it is almost only its queue → present.

## Results

| Run | 1 vsync | Std. dev. | Output → release p50 | Queue → present p50 / p99 | Output → screen p50 (approx.) |
|---|---|---|---|---|---|
| Clue #1 | 99.4 % | 0.65 ms | ~1 ms | 20.64 / 24.46 | ~21.6 ms |
| Balanced #1 | 99.8 % | 0.41 ms | 12.65 | 13.94 / 14.67 | ~26.6 ms |
| Balanced #2 | 99.6 % | 0.98 ms | 13.27 | 13.84 / 14.69 | ~27.1 ms |
| Clue #2 | 99.4 % | 1.20 ms | 0.93 | 22.94 / 31.41 | ~23.9 ms |

- **Latency:** Clue lowers on average **~4.1 ms at p50** from decoder output to the real screen.
- **Cadence:** practically the same as Balanced, 99.4 % vs 99.7 %.
- **p99 tail:** better in Clue #1 and worse in Clue #2, about 3 ms more than Balanced. In that run the network had ~4 ms of variation and the PLL margin grew.

## Why it is not more

- **The SurfaceFlinger floor** on this device, from latch to presentation, is 12.33 ms (2 vsyncs minus 1/2).
- **Balanced** absorbs jitter with a whole frame of buffer (8.33 ms).
- **Clue** absorbs it with a measured margin of ~2–4 ms plus 1 ms of safety.
- **Maximum gain:** one frame minus that margin. The margin is set by the arrival jitter:
  - decode with p95 − p50 ≈ 3 ms;
  - network variation of 1 to 4 ms.

To go lower, that jitter has to be reduced. That is work for H5 (network) and for the evaluation of native AMediaCodec and ADPF, not for the policy.

## Decision

- **The plan's criterion is not met:** it asked for a ≥ 5 ms drop at p50, and the measurement gives ~4.1 ms.
- **`clue` is kept as the default anyway.** The project rules put latency first, cadence does not get worse by more than 1 point, and the spec (§8) defines those thresholds as provisional.
- **Accepted risk:** the p99 tail can go up about 3 ms with a noisy network.
- **How to roll back:** just pick "Balanced" in Settings → Frame pacing.

## Tools

The queue → present sampling uses SurfaceFlinger's frametimeline, like `tools/cadence.sh`. Moving it into `tools/` is still pending.
