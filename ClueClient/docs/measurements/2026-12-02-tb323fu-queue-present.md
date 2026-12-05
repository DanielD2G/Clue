# 2026-12-02 — Where `queue->present` comes from on the Legion TB323FU at 165 Hz

**Client:** Lenovo Legion Tab TB323FU, panel at 165 Hz. **Host:** ClueHost (virtual display at 660 Hz, no RTSS limiter, HEVC P1 with forced split), "Clue Noise" app: native noise at exactly 165 fps that changes every pixel in every frame. HEVC at 150 Mbps.
**Protocol:** `tools/sweep.sh 120 "forceh265 150000 165"` with `CLUE_PRESENT=<variant>`, alternated runs. Data in `traces/present-q2p/` (`results.txt` and one trace folder per run).
**Status:** investigation closed by the user's decision. The presenter stays on `default` (`ready-margin`) and there are no code changes. It was cut off in the middle of the third round: there are 2 runs per variant.

## What was measured

Besides the usual metrics, each run split `queue->present` into three parts, matching each frame of the video layer with the display frame it was presented in (`dumpsys SurfaceFlinger --frametimeline -all`):

- **wait for SF:** from when the buffer enters the queue until SF wakes up for the display frame that presents it;
- **SF pipeline:** from when SF wakes up until the presentation it planned;
- **delay vs plan:** real presentation minus planned presentation.

The `asap` variant is diagnostic only and did not stay in the code. Each frame goes to the first vsync it can still make, with no margin and no tracking of the host's cadence. It serves to see the floor of the wait and how much the policy costs. The patches were left in the session notes folder.

## Results

| Run | 1-vsync intervals (SF) | sd | queue→present p50 / p99 | Wait for SF p50 | SF pipeline | Complete→screen p50 / p99 | Capture→screen (sched.) p50 |
|---|---|---|---|---|---|---|---|
| default-1 | 99.7% | 0.32 ms | 17.13 / 22.28 | 6.66 | 10.50 | 19.76 / 23.63 | 25.60 |
| default-2 | 99.6% | 0.41 ms | 17.18 / 22.93 | 6.62 | 10.50 | 19.90 / 23.59 | 27.97 |
| ready-1 | 99.1% | 1.10 ms | 16.07 / 69.23 | 5.54 | 10.50 | 18.31 / 22.16 | 25.98 |
| ready-2 | 99.6% | 1.08 ms | 16.20 / 21.39 | 5.74 | 10.50 | 18.27 / 21.87 | 24.68 |
| asap-1 | 86.4% | 2.14 ms | 13.91 / 420* | 3.76 | 10.50 | 16.36 / 20.16 | 23.21 |
| asap-2 | 86.0% | 2.39 ms | 14.01 / 424* | 3.82 | 10.50 | 16.11 / 20.47 | 25.79 |

(ms. In all 6 runs the delay vs plan was 0.00 ms at p50 and p99, and SF classified 100% of the video frames as `Jank Type: None`. \*The `asap` p99 comes from a few frames that the tool associates with the wrong display frame when one buffer replaces another on the same vsync. It was not investigated further.)

| Variant | queue→present p50 (mean) | Wait for SF p50 | Irregular intervals |
|---|---|---|---|
| default (`ready-margin`) | 17.2 ms | 6.6 ms | 0.3–0.4% |
| ready | 16.1 ms | 5.6 ms | 0.4–0.9%, sd ~1.1 ms |
| asap | 14.0 ms | 3.8 ms | **~14%** |

## Reading

- **The SF pipeline is fixed: 10.50 ms.** It is `debug.sf.late.sf.duration` = 10500000. The app cannot change it: it is a system property that SF reads at startup. The *early* and *earlyGl* durations are also 10.5 ms, so it would not change with GPU composition either.
- **SF never presents late.** The delay vs plan is 0 in every run: no frames are lost by SF or by HWC.
- **The video layer already goes through an HWC overlay** (`composition=DEVICE` in SDM): there is no GPU composition to avoid.
- **The only variable part is the wait before SF wakes up.** With `default`, the presenter holds the frame about 6.6 ms at p50.
  - The floor is `asap`, ~3.8 ms. It is half a vsync on average, because of the beat between the host's capture phase and the panel's vsync.
  - `default` adds ~2.8 ms over that floor (p99 margin + 1.5 ms of safety). It shows in `queue->present` (17.2 vs 14.0) and in complete→screen (19.8 vs 16.2).
- **`asap` lowers ~3 ms, but breaks cadence:** ~14% of 2-vsync intervals, vs 0.3–0.4%. It is no good as a default.
- **`ready` lowers ~1 ms** vs `default`, with more irregularity (sd ~1.1 ms vs 0.3–0.4 ms). This matches what was measured on 2026-11-13.
- **capture→screen varies a lot between runs of the same variant** (25.6 vs 28.0 in `default`), because capture->complete changed from 5.4 to 9.9 ms at p50 between runs (host/network). For comparing presenters, `queue->present` and complete→screen are cleaner metrics.

## What is left to lower this segment

- **~3.8 ms of beat:** it can only be removed if the host captures in phase with the panel's vsync. That is a host extension (reporting the vsync phase), not something on the client.
- **10.5 ms of SF:** it is system configuration. Tunneled playback would skip it, but the tablet's decoders do not declare `tunneled-playback` (`/vendor/etc/media_codecs*.xml`).
- **~2.8 ms of presenter margin:** it is the price of `ready-margin`'s clean cadence, and the user decided to keep it.
- **Not tested**, because the investigation was closed: frame rate category, `GameManager` and Lenovo's game modes, fewer buffers in the `BufferQueue`, or fine tuning of the presenter's safety or percentile. The decoder already has `KEY_LOW_LATENCY`, maximum operating-rate, realtime priority and Qualcomm's low-latency keys.

## Limits

- Two 120 s runs per variant, one network and one content.
- The `queue->present` split uses the display frame's "Expected start" as the time SF wakes up. The layers' "Last latch time" falls ~0.5 ms later.
