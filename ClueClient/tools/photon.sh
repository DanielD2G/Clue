#!/usr/bin/env bash
# Automatic button-to-frame test. Needs tools/host/gamepad-photon.html open full screen on the
# host's streamed display, and no physical controller on the tablet (the test uses controller 0).
# Usage: [CLUE_DROP_EVERY=N] tools/photon.sh [presses=100] [pacing mode]
# CLUE_DROP_EVERY drops one in every N unreliable controller datagrams (test-only loss).
set -euo pipefail
export MSYS_NO_PATHCONV=1
presses="${1:-100}"; mode="${2:-}"; drop="${CLUE_DROP_EVERY:-0}"
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/adb.sh"
pkg="$CLUE_PACKAGE"
clue_require_drivable
. "$here/clue-device.sh"

"$ADB" shell am force-stop "$pkg"
"$ADB" shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$pkg/com.limelight.PcView" --ei clue_photon_test "$presses" --ei clue_drop_every "$drop" ${mode:+--es clue_pacing "$mode"} >/dev/null
sleep 3
mark=$(clue_log_mark)
bash "$here/clue-launch-desktop.sh" >/dev/null
# 3 s settle + 1 s arrival + 0.4 s per press
wait_s=$(( 6 + presses * 4 / 10 ))
line=""
for i in $(seq 1 "$wait_s"); do
  sleep 1
  line=$("$ADB" logcat -d -T "$mark" -s ClueTrace | grep -o "photon n=.*" | tail -1 || true)
  [ -n "$line" ] && break
done
echo "${line:-no result (is the page open and the stream running?)}"
# Quit, so Desktop stops on the PC
clue_quit || echo "WARNING: Quit not found in the Quick Menu" >&2
