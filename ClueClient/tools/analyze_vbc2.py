"""Join real sender timestamps to the tablet's GL fence observations."""
import argparse
import csv
import json
import math
from pathlib import Path
import re
import statistics

FPS = 165


def read_csv(path):
    with path.open(encoding="utf-8-sig") as stream:
        return [{k: int(v) for k, v in row.items()} for row in csv.DictReader(stream)]


def describe(times):
    ordered = sorted(times)
    return {k: round(v / 1e6, 5) for k, v in {
        "mean": statistics.mean(ordered),
        **{f"p{p}": ordered[math.ceil(len(ordered) * p/100)-1] for p in (50, 95, 99)},
        "max": ordered[-1]}.items()}


def clock_anchor(probes, phase):
    candidates = []
    for p in probes:
        if p["phase"] != phase:
            continue
        a, b, c, d = (p[k] for k in ("hostSend", "deviceReceive", "deviceSend", "hostReceive"))
        if d <= a or c < b or d-a < c-b:
            raise ValueError("Inconsistent synchronization sample")
        candidates.append((d-a-(c-b), (b-a+c-d)/2, (a+d)/2))
    if len(candidates) != 40:
        raise ValueError("Missing clock probes")
    return min(candidates)


def check_overlay(folder):
    if not (folder / "overlay.txt").exists() or not (folder / "timeline.csv").exists():
        return dict(stable=False, sampled_seconds=0, timeline_samples=0)
    snapshots = (folder / "overlay.txt").read_text().split("sample=")[1:]
    observations = []
    for sample in snapshots:
        keys = set(re.findall(r"Vbc2Activity\]\(BLAST\)#(\d+)\s*\n[^\n]*buffer=(\d+) frame=(\d+)", sample))
        if len(keys) != 1:
            continue
        key = keys.pop()
        if re.search(r"Vbc2Activity\]\(BLAST\)#" + key[0] + r"\s*\n[^\n]*\|\s*DEVICE\s*\|", sample):
            observations.append(key)
    with (folder / "timeline.csv").open() as stream:
        samples = [[int(x) for x in row] for row in csv.reader(stream)]
    good = [t for t, displays, tx in samples if displays > 0]
    tx = sum(s[2] for s in samples)
    return dict(snapshots=len(snapshots), device_observations=len(observations),
                unique_layer_buffer_frame=len(set(observations)), timeline_samples=len(good),
                sampled_seconds=round((good[-1]-good[0])/1000, 3) if good else 0,
                video_transactions=tx, stable=bool(len(good) > 1 and not tx and
                len(observations) == len(snapshots) >= 2 and len(set(observations)) == 1))


def analyze(folder):
    config = json.loads((folder / "session.json").read_text())
    frames = read_csv(folder / "frames.csv")
    clocks = read_csv(folder / "clocks.csv")
    first, last = (clock_anchor(clocks, i) for i in range(2))
    n = len(frames)
    sender = (folder / "sender.txt").read_text()
    end = re.search(r"frames=(\d+) .*host=([0-9a-f]+) device=([0-9a-f]+)", sender)
    if not end or int(end[1]) != n or n != config["frames"] or end[2] != end[3]:
        raise ValueError("Missing images or final reconstruction mismatch")
    client = (folder / "client.txt").read_text(encoding="utf-8-sig").rsplit("surface=", 1)[-1]
    if not all(x in client for x in ["3040x1904", "frontBufferState=active swaps=1",
                                      f"presented={n}", "complete swaps=1 timeouts=0"]):
        raise ValueError("Incomplete front-buffer session")
    hz = [float(x) for x in re.findall(r"activeHz=([.0-9]+)", client)]
    if first[2] >= last[2] or (not hz and config["frames"] >= 2*FPS):
        raise ValueError("Missing display or clock data")
    costs = []
    video = wire = peak_video = peak_wire = 0
    for i, r in enumerate(frames):
        if r["index"] != i or r["kind"] not in (3, 4, 5) or (i == 0 and r["kind"] == 3):
            raise ValueError("Bad sequence")
        if not (r["start"] <= r.get("prepared", r["start"]) < r["encoded"] <= r["sent"] <= r["acked"] and
                r["received"] < r["decoded"] <= r["submitted"] <= r["completed"]):
            raise ValueError("Broken device or host timing")
        if not 16 < r["bytes"] <= 360016:
            raise ValueError("Invalid record size")
        if i >= FPS and r["start"] - frames[i-FPS]["start"] < 10**9:
            raise ValueError("Pacing limit exceeded")
        if i and r["received"] < frames[i-1]["completed"]:
            raise ValueError("Overlapping pictures")
        b = r["bytes"]
        shards = (b+8+1383)//1384
        w = 1534*(shards+max(2, (shards+4)//5)+(shards-1)//200)
        costs.append((b, w))
        video += b
        wire += w
        if i >= FPS:
            video -= costs[i-FPS][0]
            wire -= costs[i-FPS][1]
        peak_video, peak_wire = max(video, peak_video), max(wire, peak_wire)
        r.setdefault("prepared", r["start"])
        offset = first[1] + (last[1]-first[1]) * (r["start"]-first[2]) / (last[2]-first[2])
        r["estimatedComplete"] = r["completed"]-offset
        r["estimatedReceive"] = r["received"]-offset
    if peak_wire*8 > 298500000 or peak_video*8 > 238988000:
        raise ValueError("Rolling link budget exceeded")
    seconds = (frames[-1]["completed"]-frames[0]["completed"])/1e9
    stages = {name: describe(r[end_key]-r[start_key] for r in frames)
              for name, start_key, end_key in [
                  ("prepare", "start", "prepared"), ("encode", "prepared", "encoded"), ("send_to_receive_est", "encoded", "estimatedReceive"),
                  ("decode", "received", "decoded"), ("draw_submission", "decoded", "submitted"),
                  ("draw_observed", "decoded", "completed"), ("device", "received", "completed"),
                  ("encode_to_gpu_est", "prepared", "estimatedComplete"),
                  ("sample_to_gpu_est", "start", "estimatedComplete")]}
    stages["fence_interval"] = describe(b["completed"]-a["completed"] for a, b in zip(frames, frames[1:]))
    return dict(frames=n, duration_s=round(seconds, 3), effective_fps=round((n-1)/seconds, 3),
                display_hz=sorted(set(hz)), transport=config["transport"], final_nv12=end[2],
                clock_best_rtt_ms=[round(a[0]/1e6,5) for a in (first, last)],
                decode_sub_ms=sum(r["decoded"]-r["received"] < 1000000 for r in frames),
                device_over_period=sum((r["completed"]-r["received"])*FPS > 10**9 for r in frames),
                peak_video_mbps=peak_video*8/1e6, peak_model_mbps=round(peak_wire*8/1e6+1.5, 6),
                stages_ms=stages, surface=check_overlay(folder))


if __name__ == "__main__":
    cli = argparse.ArgumentParser()
    cli.add_argument("folder", type=Path)
    cli.add_argument("--sustained", action="store_true")
    args = cli.parse_args()
    report = analyze(args.folder)
    print(json.dumps(report, indent=2))
    if args.sustained and (report["duration_s"] < 120 or report["display_hz"] != [165.0] or
                            report["surface"]["sampled_seconds"] < 120 or not report["surface"]["stable"]):
        raise SystemExit("Insufficient evidence for a sustained 165 Hz front-buffer run")
    (args.folder / "result.json").write_text(json.dumps(report, indent=2) + "\n")
