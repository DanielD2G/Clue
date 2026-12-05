# 2026-11-13 — Puppis S1 vs the home router (Legion TB323FU)

**Client:** Lenovo Legion Tab TB323FU, Clue with shortest-path selection (branch `fix/shortest-path-host-address`).
**Host:** Vibepollo on the RTX 5080, "Clue Bitrate Test", HEVC 150 Mbps, 165 fps (P1).
**Networks:**
- **Puppis:** PrismPulse, channel 149 at 80 MHz. PC over USB-Ethernet (`192.168.137.102`).
- **Home:** Alexneitor, channel 36 at 160 MHz. PC wired to the router (`192.168.0.137`).
Clue picked only the direct address on each network.
**Protocol:** `tools/sweep.sh 120 "forceh265 150000 165"`, interleaved Puppis, home, Puppis, home. In parallel, ICMP ping from the PC to the tablet at 50 Hz (the first 10 s are discarded). Script and raw data in `traces/router-ab/`.

## Results

| Run | Downlink | Complete→screen p50 / p95 / p99 | Net+assembly p95 / p99 | SF cadence 1x | Not presented | Ping p50 / p95 / p99 / max | Ping > 20 ms | Ping loss |
|---|---|---|---|---|---|---|---|---|
| puppis-1 | ~1050 Mbps | 17.19 / 19.60 / 20.24 | 0.78 / 2.04 | 99.4% | 9 | 3.8 / 5.7 / 7.7 / 42 | 0.05% | 0.02% |
| home-1 | ~2400 Mbps | 17.68 / 21.04 / 21.92 | 1.26 / 2.38 | 98.9% | 11 | 3.7 / 6.4 / 10.2 / 71 | 0.05% | 0% |
| puppis-2 | ~1030 Mbps | 17.49 / 21.80 / 22.76 | 1.15 / 2.54 | 98.8% | 10 | 3.8 / 5.7 / 7.5 / 103 | 0.08% | 0.02% |
| home-2 | ~2400 Mbps | 17.44 / 20.52 / 21.60 | 0.75 / 1.77 | 98.2% | 52 | 3.8 / 8.3 / 19.7 / 90 | 0.95% | 0.14% |

(ms. "Complete→screen" is TraceAnalyze's scheduled metric; see the note in `2026-11-08-tb323fu-165hz.md`. Traces: `traces/20261113-133216`, `-133717`, `-134019`, `-134313`.)

## Reading

- **At the median there is no difference.** The complete frame reaches the screen in 17.2–17.7 ms on both networks, and the ping p50 is 3.7–3.8 ms on both. At 150 Mbps, both links have plenty to spare: the home one has more capacity (160 MHz), but it goes unused.
- **The tail is more stable on the Puppis.** Ping p95/p99 is 5.7 / 7.5–7.7 ms on the Puppis vs 6.4–8.3 / 10.2–19.7 ms at home. home-2 had 0.95% of pings above 20 ms, 0.14% loss, 52 frames not presented and the worst cadence (98.2%). The Puppis's channel 149 is free; the home channel 36 is shared by the rest of the devices in the house and the neighboring APs.
- The run-to-run variation on the same network (puppis-1 vs puppis-2) is of the same order as the difference between networks at the median. Only the home ping tail separates consistently.

## Limits

- Two runs per network, at a single time of day. Congestion on the home network depends on the time.
- The ping is ICMP RTT from the PC: it approximates network latency, but it is not the one-way latency of the video.
- The queue→present p99s of 90–291 ms are artifacts of the frametimeline captures (same as on 2026-11-08), not real frames.
