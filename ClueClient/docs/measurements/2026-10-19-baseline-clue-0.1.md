# Baseline — Clue 0.1 vs Artemis (2026-10-19)

First measurement with the H1 instrumentation. It is the reference every change from H2 onward is measured against.

## Conditions

- **Host:** Vibepollo 2.0.1 in Desktop mode, with the default encoder and `capture = ddx`.
  - With WGC capture (`sunshine_wgc_capture.exe`) the host sent about 33 fps, so DXGI was forced.
  - The P4 + AQ + split preset from the previous configuration is not active in this measurement.
- **Stream:** 2560×1600 at 120 fps, 80 Mbps HEVC; the host delivered 120.02 fps.
- **Clients:**
  - Clue 0.1.0 (release, Task 3 defaults, Balanced pacing, trace on);
  - Artemis (`com.limelight.noir`) with 120 fps, 80 Mbps, ULL off and Balanced pacing.
- **Content:** a full-screen synthetic motion page (bars, noise and frame counter), the same in every run.
- **Runs:** 120 s each, alternated: Clue, Artemis, Artemis, Clue.

## Real cadence (SurfaceFlinger, `tools/cadence.sh 120`)

| Run | 1 vsync | 2 vsync | 3 vsync | 4+ vsync | Std. dev. |
|---|---|---|---|---|---|
| Clue #1 | 92.5 % | 7.5 % | 0.0 % | 0.0 % | 2.19 ms |
| Artemis #1 | 88.8 % | 11.2 % | 0.0 % | 0.0 % | 2.63 ms |
| Artemis #2 | 90.6 % | 9.3 % | 0.0 % | 0.1 % | — |
| Clue #2 | 89.7 % | 10.2 % | 0.0 % | 0.1 % | — |
| **Average** | **Clue 91.1 % · Artemis 89.7 %** | | | | |

The difference between clients is smaller than the variation between runs. The 2-vsync intervals are concentrated in stretches of several seconds, which is the pattern of the beat between the host's 120.02 fps and the panel's 120.00 Hz.

## Clue latency per stage (`TraceAnalyze`, ms)

Sessions `20261019-161300` (18,063 frames) and `20261019-162058` (16,642 frames).

| Stage | p50 | p95 | p99 | max |
|---|---|---|---|---|
| Net + assembly (first packet → complete frame) | 0.36–0.37 | 1.04–1.07 | 1.84–1.88 | 7.2 |
| Complete → decoder input | 0.05 | 0.07–0.11 | 0.26–0.48 | 5.4 |
| Decode (input → output) | 11.8–12.0 | 14.1–14.3 | 15.5–23.6 | 42.1 |
| Decoder output → release | 11.2–11.7 | 14.8–15.1 | 15.9–16.4 | 20.0 |
| Complete → screen (scheduled) | 19.8–20.3 | 24.2–24.3 | 25.1–28.0 | 49.7 |

- 0 uncorrelated PTS and 0 negative stages in both sessions.
- The network weighs less than 2 ms at p99. Almost all the latency is in the decoder (~12 ms) and in the wait until release (~11 ms).
- **Main headroom for H2:** the output → release wait. With Balanced pacing the decoded frame waits for the next vsync plus one frame of buffer.
- The trace cadence gives 100 % at 1 vsync because it measures what is **scheduled**; the real one is SurfaceFlinger's.
- Audio: 0 packets dropped in these runs, which had no sound. In an earlier session with audio ~4 % was dropped with underruns; that is left for H4.

## Pending

- CPU overhead of the trace (on vs off): not measured yet. Toggle `clue_trace_enabled` from the UI and compare `top` in 120 s runs.
