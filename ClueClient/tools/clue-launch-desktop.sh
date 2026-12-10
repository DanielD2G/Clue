#!/usr/bin/env bash
# Opens Clue on the device and starts (or resumes) the host's "Desktop" app, without touching the
# UI: it is clue-launch-app.sh with the app name fixed to "Desktop".
# Usage: tools/clue-launch-desktop.sh [pc-name]   (default: $CLUE_PC or DanielsPC)
# Env: the same as clue-launch-app.sh, including CLUE_PACING and CLUE_AAUDIO (true for AAudio,
#   false for the upstream AudioTrack path).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
exec bash "$here/clue-launch-app.sh" Desktop "${1:-${CLUE_PC:-DanielsPC}}"
