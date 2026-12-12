#!/usr/bin/env bash
# One-pass measurement of a Clue streaming session on the device.
#
# Starts the stream in the given pacing mode, samples SurfaceFlinger's frame timeline once for both
# the real cadence and the real queue->present latency, then quits the stream,
# pulls only the new trace and runs TraceAnalyze on it.
#
# Usage: tools/measure.sh <clue|balanced|latency|...> [seconds=120] [label]
# Env (optional):
#   CLUE_APP           host app to start through ShortcutTrampoline (e.g. "Clue Bitrate Test");
#                      defaults to the "Desktop" app
#   CLUE_FPS, CLUE_BITRATE_KBPS, CLUE_VIDEO_FORMAT   stream extras
#   CLUE_FRONT_BUFFER  debug only, with clue pacing: 0 direct, 2 immediate, 3 fence probe
#   CLUE_PACKAGE       the app to drive (adb.sh): com.clue.client.debug by default; the release app
#                      also needs CLUE_ALLOW_RELEASE=1
#   CLUE_VSYNC_MS      panel vsync period; by default read from dumpsys display while streaming
#                      and cross-checked with the trace's vsync.csv
# Appends one line per run to ../traces/measure-results.txt (CLUE_TRACES overrides the folder).
# Runs should last >= 120 s: the host/panel clock beat cycles roughly once a minute.
set -euo pipefail
export MSYS_NO_PATHCONV=1

mode="${1:?pacing mode}"; secs="${2:-120}"; label="${3:-$mode}"
here="$(cd "$(dirname "$0")" && pwd)"
traces="${CLUE_TRACES:-$here/../../traces}"
. "$here/adb.sh"
pkg="$CLUE_PACKAGE"
clue_require_drivable
if [ -n "${CLUE_FRONT_BUFFER:-}" ]; then
  case "$mode/$CLUE_FRONT_BUFFER" in
    clue/[023]) ;;
    *) echo "Front buffer tests require clue pacing and mode 0, 2 or 3" >&2; exit 2 ;;
  esac
  [ "$secs" -ge 120 ] || { echo "Front buffer tests need at least 120 s" >&2; exit 2; }
fi
. "$here/clue-device.sh"
jdk="${JAVA_HOME:-/c/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot}"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$traces"

if [ -n "${CLUE_APP:-}" ]; then
  CLUE_PACING="$mode" bash "$here/clue-launch-app.sh" "$CLUE_APP" >/dev/null
else
  CLUE_PACING="$mode" bash "$here/clue-launch-desktop.sh" >/dev/null
fi
sleep 5   # decoder warm-up and first margin window

vsync="${CLUE_VSYNC_MS:-$(clue_vsync_ms)}"
[ -n "$vsync" ] || { echo "could not read the panel refresh rate; set CLUE_VSYNC_MS" >&2; exit 1; }

# Rows "end present" (ms, relative to each dump) of the video layer, one dump per file.
rows() {
  awk -v needle="SurfaceView[$pkg/" '/Layer - TX - / && index($0, needle) > 0 {inl=1; next}
       inl && /^ *Actual/ { n=split($0,a,"|"); e=a[3]; p=a[4]; gsub(/[ \t]/,"",e); gsub(/[ \t]/,"",p);
                            if (p!="N/A") print e, p; inl=0 }' "$1"
}

if [ "${CLUE_FRONT_BUFFER:-0}" != 0 ]; then
  "$ADB" shell dumpsys SurfaceFlinger > "$tmp/sf.txt"
fi
start=$(date +%s); i=0
while [ $(( $(date +%s) - start )) -lt "$secs" ]; do
  i=$((i+1))
  "$ADB" shell 'dumpsys SurfaceFlinger --frametimeline -all' > "$tmp/ft_$i.txt"
  sleep 0.3
done
if [ "${CLUE_FRONT_BUFFER:-0}" != 0 ]; then
  "$ADB" shell dumpsys SurfaceFlinger > "$tmp/sf_end.txt"
fi

cadence=$(for f in "$tmp"/ft_*.txt; do rows "$f" | awk '{print $2}' | sort -n -u | awk '{ if (NR>1) print $1-prev; prev=$1 }'; done |
  awk -v vs="$vsync" '{ n++; k=int($1/vs+0.5); if (k<1) k=1; if (k>4) k=4; h[k]++; s+=$1; ss+=$1*$1 }
    END { if (!n) { print "no-frames"; exit } m=s/n; printf "1x=%.1f%% 2x=%.1f%% 3x+=%.1f%% sd=%.2fms", 100*h[1]/n, 100*h[2]/n, 100*(h[3]+h[4])/n, sqrt(ss/n-m*m) }')
q2p=$(for f in "$tmp"/ft_*.txt; do rows "$f"; done | awk '$1!="N/A" { print $2-$1 }' | sort -n |
  awk '{ v[n++]=$1 } END { if (!n) print "n/a n/a n/a"; else printf "%.2f %.2f %.2f", v[int(n*.5)], v[int(n*.9)], v[int(n*.99)] }')

# Quit, so the stream ends (the trace is written) and Desktop or the app stops on the PC; then pull
# just that session
mark=$(clue_log_mark)
clue_quit || echo "WARNING: Quit not found in the Quick Menu" >&2
session=""
for t in 1 2 3 4 5 6 7 8 9 10; do
  sleep 1
  session=$("$ADB" logcat -d -T "$mark" -s ClueTrace | grep -oE 'traces/[0-9-]+' | tail -1 | cut -d/ -f2 || true)
  [ -n "$session" ] && break
done
stages="?"; beat="?"; tracevsync="?"
if [ -n "$session" ]; then
  mkdir -p "$traces/$session"
  for f in frames.csv input.csv inputwire.csv presenter.csv vsync.csv summary.txt ${CLUE_FRONT_BUFFER:+frontbuffer.csv}; do
    "$ADB" pull "/storage/emulated/0/Android/data/$pkg/files/traces/$session/$f" "$(cygpath -w "$traces/$session/$f")" >/dev/null 2>&1 || true
  done
  "$jdk/bin/java" "$(cygpath -w "$here/TraceAnalyze.java")" "$(cygpath -w "$traces/$session")" --vsync-ms "$vsync" > "$traces/$session/analyze.txt" || true
  stage() { awk -v s="$1" 'index($0, s) && !d { print; d=1 }' "$traces/$session/analyze.txt" | grep -oE 'p(50|95|99)= *[0-9.]+' | tr -d ' ' | tr '\n' ' ' | sed 's/ $//'; }
  stages="net[$(stage 'net+assembly')] decode[$(stage 'decode ')] out->release[$(stage 'decoder output->release')]"
  if [ "${CLUE_FRONT_BUFFER:-0}" != 0 ]; then
    stages="$stages release->submit[$(stage 'release->GL submit' || true)]"
    if [ "$CLUE_FRONT_BUFFER" = 3 ]; then
      stages="$stages release->fence[$(stage 'release->GPU fence' || true)]"
    fi
  else
    stages="$stages complete->screen[$(stage 'complete->screen')]"
  fi
  # Host/panel beat, both rates on the tablet's clock: frames arriving from the decoder per second
  # (over the whole session) against the panel rate from the recorded vsync periods.
  fps=$(awk -F, 'NR>1 && $2>0 { if (!f) f=$2; l=$2; c++ } END { if (c>1) printf "%.4f", (c-1)/((l-f)/1e9) }' "$traces/$session/presenter.csv")
  hz=$(awk -F, 'NR>1 && $4>0 { print $4 }' "$traces/$session/vsync.csv" | sort -n | awk '{ v[n++]=$1 } END { if (n) printf "%.4f", 1e9/v[int(n/2)] }')
  if [ -n "$hz" ]; then
    tracevsync=$(awk -v h="$hz" 'BEGIN { printf "%.3f", 1000/h }')
    awk -v a="$tracevsync" -v b="$vsync" 'BEGIN { d=a-b; if (d<0) d=-d; exit !(d > 0.1) }' &&
      echo "WARNING: panel vsync changed during the run (dumpsys ${vsync} ms, trace ${tracevsync} ms)" >&2
  fi
  if [ -n "$fps" ] && [ -n "$hz" ]; then
    beat=$(awk -v f="$fps" -v h="$hz" 'BEGIN { d=f-h; if (d<0) d=-d; if (d < 0.005) print ">200"; else printf "%.1f", 1/d }')
    beat="$beat (stream ${fps} fps, panel ${hz} Hz)"
  fi
fi

if [ "${CLUE_FRONT_BUFFER:-0}" != 0 ]; then
  [ -n "$session" ] || { echo "INCONCLUSIVE: no trace" >&2; exit 2; }
  awk -f "$here/front-buffer.awk" "$tmp/sf.txt" "$tmp/sf_end.txt" "$tmp"/ft_*.txt |
    tee "$traces/$session/overlay.txt"
  grep -qx "frontBufferMode=$CLUE_FRONT_BUFFER" "$traces/$session/summary.txt" &&
    grep -q '^Front buffer trace verified' "$traces/$session/analyze.txt" ||
    { echo "INCONCLUSIVE: check GL output, fallback and trace coverage" >&2; exit 2; }
  label="$label front=$CLUE_FRONT_BUFFER"
fi
set -- $q2p
line="$(date +%H:%M) $label: vsync=${vsync}ms | SF $cadence | queue->present p50=$1 p90=$2 p99=$3 | $stages | beat ${beat} s | $session"
echo "$line" | tee -a "$traces/measure-results.txt"
if [ "${beat%% *}" != "?" ] && [ "${beat%% *}" != ">200" ] && awk -v b="${beat%% *}" -v s="$secs" 'BEGIN { exit !(s < 3*b) }'; then
  echo "WARNING: run shorter than 3 host/panel beats (${beat}s each); use at least $(awk -v b="${beat%% *}" 'BEGIN { printf "%d", 3*b+1 }') s"
fi
