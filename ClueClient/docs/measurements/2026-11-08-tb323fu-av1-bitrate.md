# 2026-11-08 — Lenovo TB323FU: HEVC vs AV1, 80/150/300 Mbps

**Client:** Lenovo Legion Tab TB323FU (Snapdragon 8 Elite Gen 5, `canoe`, Android 16), 3040×1904 panel at 120 Hz (supports up to 165 Hz and HDR10).
Wi-Fi 6 at 5 GHz, link of 1729 Mbps up and 2401 Mbps down.
**Host:** Vibepollo, NVENC P1, forced split-frame, `av1_mode = 3`.
**Content:** "Clue Bitrate Test" app, noise that changes the whole frame. It saturates the requested bitrate, so it is the worst case for the network and the decoder.
**Stream:** 3040×1904 at 120 fps, Clue presenter. One 120 s run per configuration.

Decoders: `c2.qti.hevc.decoder.low_latency` and `c2.qti.av1.decoder.low_latency`. The manufacturer declares 100 Mbps for HEVC and 80 Mbps for AV1, but both worked at 300 Mbps.

| Config | SF cadence 1x | Net+assembly p99 | Decode p50 / p95 / p99 | Complete→screen p50 / p95 / p99 |
|---|---|---|---|---|
| HEVC 80  | 99.8% | 1.16 | 2.88 / 3.83 / 4.66 | 17.3 / 20.0 / 20.9 |
| AV1 80   | 99.8% | 1.80 | 3.45 / 5.77 / 8.48 | 16.4 / 20.9 / 21.5 |
| HEVC 150 | 99.7% | 2.06 | 2.93 / 4.48 / 5.87 | 16.1 / 18.9 / 19.3 |
| AV1 150  | 99.8% | 0.04 | 3.38 / 4.10 / 4.65 | 14.8 / 19.4 / 20.1 |
| HEVC 300 | 99.8% | 3.37 | 2.99 / 6.42 / 7.52 | 15.5 / 20.6 / 21.9 |
| AV1 300  | 99.6% | 4.13 | 3.38 / 9.40 / 10.66 | 17.6 / 26.0 / 27.7 |

(ms. The traces are in `traces/20261108-1447..1501`; the summary in `traces/sweep-tb323fu.txt`.)

## Conclusions

- **The host receives the 300 Mbps:** Vibepollo logs "Client Requested bitrate is [300000kbps]". Before, moonlight-common-c clipped the request to 100 Mbps.
- **Cadence:** almost perfect in every configuration (≥ 99.6% of 1-vsync intervals). The new tablet does not have the POCO Pad's problem.
- **AV1 decodes about 0.5 ms slower at p50** than HEVC. At 300 Mbps, it also makes the tail much worse (p95 of 9.4 ms vs 6.4 ms). That is why "Auto" stays on HEVC, and AV1 remains available with "Prefer AV1".
- **The network tail grows with bitrate** (p99 from 1.2 to 3.4 ms with HEVC). 300 Mbps works, but it adds tail with no visible benefit with this content.
- **Test limits:**
  - It is a single run per configuration, so individual p99 values are noisy (for example, AV1 80 vs AV1 150).
  - It does not measure image quality. AV1's advantage (more quality per bit) shows up with real content at low or medium bitrate, and that is still pending.
