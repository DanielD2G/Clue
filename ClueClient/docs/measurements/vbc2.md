# VBC2 on the Clue front buffer

> These historical measurements cover the standalone diagnostic transport. For paired sessions with ClueHost or ClueLight, use the [VBC2 setup guide](../vibecodec.md).

This is an opt-in, video-only Android debug entry point. It combines the [front-buffer experiment](front-buffer.md) with a VibeCodec sender. The installed package `com.clue.client.debug.vbc2` can coexist with the normal release and paired debug apps. The measurement activity requires the DUMP permission and is launched by the ADB shell. The sender and receiver check the CCL2 profile, frame count, peer address and a per-launch ticket. No normal GameStream negotiation or pairing is changed. The test transport has no audio, controller input, FEC recovery or reconnection. Rubylight and ClueHost continue to stream through the regular client.

## Build and run

Keep the Clue and VibeCodec checkouts side by side. Use the Windows build environment for Clue with SDK 37, NDK 29.0.14206865, JDK 21 and the MSYS2 tools from VibeCodec. Run from the Clue repository root. Use the serial shown by `adb devices`. Pass `-Adb` to override the local DroidScreen ADB path and `-Codec` if the companion checkout lives elsewhere.

```powershell
..\VibeCodec\tools\build-vbc2.ps1
.\ClueClient\tools\build-vbc2.ps1
.\ClueClient\tools\measure-vbc2.ps1 -Serial $serial -Install -Desktop -Seconds 30
.\ClueClient\tools\measure-vbc2.ps1 -Serial $serial -Source $nv12 -Seconds 125
python ClueClient/tools/analyze_vbc2.py $sessionDirectory --sustained
```

* Desktop mode mirrors the primary landscape SDR NVIDIA output over a temporary ADB loopback forward. It scales to fit without stretching. DXGI can reuse a picture when the desktop has not changed. The sender has no separate hardware cursor overlay. No desktop pixels are written to the trace.
* File mode accepts up to 256 complete raw NV12 frames at 3040 × 1904. The RTX preloads the source pictures and encodes them live in a loop. Use non-sensitive fixtures on a trusted LAN. The test Wi-Fi TCP link is unencrypted. `-Usb` selects the private ADB forward for file input too. Disconnecting or leaving the activity ends a session. The harness removes its forward on exit.
* The default run requests 125 × 165 pictures. Backpressure can extend wall time. The sender permits one picture in transit behind the active picture and preserves every reference. Pacing checks a moving one-second window. `frames.csv` includes the entire run and frame kinds. `clocks.csv` contains 40 four-timestamp exchanges before and after streaming.
* Each session lives in `ClueClient/build/vbc2-*`. `--sustained` requires at least 120 seconds of drawing and FrameTimeline sampling, a stable DEVICE layer, one swap, zero observed video transactions and a reported rate of 165 Hz during the run. Short functional checks omit this flag. The harness checks the installed APK hash. Use `-Install` after rebuilding. `-CheckOnly` verifies the connection and build without starting a stream.
* The Android Vulkan queue writes the alternating I420 references into two GPU-only Android hardware buffers. The same EGL thread reads the latest reference as an external GL storage buffer. The fragment shader converts limited-range BT.709 directly into the single window buffer. A bounded GL fence probe completes before handing the buffers back to Vulkan. The only full CPU readback is for the last NV12 verification after timing. A setup failure, invalid packet or fence timeout ends the experiment.
* The measurement begins when an entire compressed picture is available on the tablet for decoding. The device interval ends at CPU observation of the GL completion fence. Host-to-device estimates interpolate clock offset between the minimum round-trip probes. Asymmetric transport can shift these estimates. Panel scanout, pixel response and tearing require optical measurement. A fence count measures completed draws, not distinct scans.

## Legion TB323FU, December 12, 2026

The companion VibeCodec branch is `codex/clue-front-buffer` at `e94991e`. The client includes the earlier presenter and its trace tooling from `ca1cfc646` on top of `97cd861d6`. See the [session data, percentiles and hashes](vbc2.json). Raw timing logs are in the local worktree under `builds/vbc2/traces.zip`. Extract the archive and pass each subdirectory to the analyzer. Use the sustained check for both Wi-Fi runs.

### Sustained reference streaming over Wi-Fi

The RTX 5080 encoded the same 165-picture source on every cycle. It contains zoom, moving test bars and a pan. The tablet ran at 3040 × 1904, SDR, 165 Hz during streaming. Each run completed **20,625 draws**. There were no missing indices or fence timeouts. Both runs used the same codec, source and TCP transport. The second requested Android's low-latency Wi-Fi lock, following Clue's game activity. The host also gained optional DXGI input and a separate source preparation timestamp between builds. The tests ran sequentially, so the timing difference cannot be attributed to the lock alone.

| Measurement | Initial run | With low-latency Wi-Fi |
|---|---:|---:|
| Fence span | 125.715 s | 125.245 s |
| Draws per second | 164.05 | 164.67 |
| Median decode | 1.139 ms | 1.119 ms |
| Median decoded to observed GL completion | 0.654 ms | 0.665 ms |
| Median full record on tablet to GL completion | 1.807 ms | 1.798 ms |
| Estimated encoder start to GL completion, median | 5.768 ms | 5.488 ms |
| Same estimate, p95 | 7.980 ms | 7.202 ms |
| Same estimate, p99 | 9.848 ms | 9.109 ms |
| Same estimate, maximum | 128.128 ms | 130.680 ms |
| Tablet processing over 6.061 ms | 6 | 2 |

The second run had 0.435 ms median encode and 3.269 ms estimated median encoder output to full record on the tablet. The minimum clock round trips were 2.929 and 2.667 ms. Allow about 1.5 ms of possible one-way clock offset error from asymmetric paths, in addition to unmodelled drift. The tablet-only numbers use a single clock. Of 20,625 decodes, 7,188 took under 1 ms. The integrated decoder exceeded the earlier standalone median of 0.966 ms. The longest draw interval was 128.537 ms. The largest upstream delivery estimate was 122.833 ms. TCP preserves order and can delay later frames. We did not measure the underlying cause of each stall.

Both runs recorded one initial swap, the same DEVICE layer and buffer at nine checks per run, and zero new video transactions in 315 FrameTimeline samples per run. Samples can overlap. The final device NV12 digest matched the encoder reconstruction in each session. This checks the last decoded image, not every displayed pixel. Peak video was 210.520 Mbps in the second run. Peak cost under the VBC2 165-picture budget model was **284.186 Mbps** in both runs, including modeled parity and reserve. The actual TCP link uses retransmission instead of VBC2 parity. These figures do not bound Wi-Fi airtime or instantaneous retransmission traffic.

The earlier HEVC test began at host capture and used Rubylight with a different scene and transport. Its 10.19 ms capture-to-fence median is historical context only. The Wi-Fi VBC2 source here was already in GPU memory and the reported time starts with encoding. The runs cannot establish a percentage improvement over HEVC.

### Separate functional checks

* Over USB, 1,320 live desktop frames completed in about eight seconds with 961 new DXGI acquisitions during timing. Median time from the start of sampling to the observed GL fence was 2.968 ms. Median decode was 0.868 ms and median GL draw was 0.480 ms. This light desktop workload reused the last available source on unchanged ticks and peaked at only 30.138 Mbps of video. No desktop images were saved. This short check is insufficient for a cadence comparison.
* A separate USB reference pass produced 3,465 completed draws. Screenshots taken during that pass showed distinct frames, including test bars and moving content, with a stable front buffer. The screenshots were excluded from the sustained runs. Neither this test nor FrameTimeline can rule out tearing.
* A first development run stopped after an incomplete socket read. The sender now assembles every acknowledgement before consuming it. No incomplete runs contributed to the tables.
