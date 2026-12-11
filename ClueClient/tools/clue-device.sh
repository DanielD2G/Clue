#!/usr/bin/env bash
# Shared helpers for the measurement scripts; source it after adb.sh.
#   clue_vsync_ms        current panel vsync period in ms, from dumpsys display (empty if unknown)
#   clue_ui_dump <file>  uiautomator dump of the screen into <file>
#   clue_tap_text <file> <regex>  taps the centre of the first node whose text matches <regex>
#                        (case-insensitive, whole text); returns 1 when there is none
#   clue_tap_desc <file> <regex>  same, matching the node's content-desc
#   clue_disconnect      ends the stream and leaves the app running on the PC: back opens the Quick
#                        Menu, then taps Disconnect (opening the power button's confirm popover first
#                        when the menu keeps it there)
#   clue_quit            ends the stream and the app on the PC: back opens the Quick Menu, then taps
#                        Quit and confirms "Quit <app>?". Test runs end with it.
#   clue_log_mark        the device time, for "logcat -d -T <mark>"; the tools never clear logcat
# The pipelines read their whole input (awk, no grep -m/head): an early exit would SIGPIPE adb and,
# under the callers' "set -euo pipefail", end the script without a message.

clue_vsync_ms() {
  "$ADB" shell dumpsys display | tr -d '\r' |
    awk '!done && match($0, /mActiveRenderFrameRate=[0-9.]+/) {
           hz = substr($0, RSTART + 23, RLENGTH - 23) + 0; if (hz > 0) printf "%.4f", 1000 / hz; done = 1 }'
}

clue_ui_dump() {
  "$ADB" shell uiautomator dump /sdcard/clue-ui.xml >/dev/null 2>&1 || return 1
  "$ADB" pull /sdcard/clue-ui.xml "$(cygpath -w "$1")" >/dev/null 2>&1
}

clue_tap_text() {
  local b
  b=$(tr '>' '\n' < "$1" | awk -v re="^($2)\$" '
        !done && match($0, /text="[^"]*"/) {
          t = substr($0, RSTART + 6, RLENGTH - 7)
          if (tolower(t) ~ tolower(re) && match($0, /bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"/)) {
            s = substr($0, RSTART, RLENGTH); gsub(/[^0-9]+/, " ", s); print s; done = 1 } }')
  [ -n "${b// /}" ] || return 1
  set -- $b
  "$ADB" shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

clue_tap_desc() {
  local b
  b=$(tr '>' '\n' < "$1" | awk -v re="^($2)\$" '
        !done && match($0, /content-desc="[^"]*"/) {
          t = substr($0, RSTART + 14, RLENGTH - 15)
          if (tolower(t) ~ tolower(re) && match($0, /bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"/)) {
            s = substr($0, RSTART, RLENGTH); gsub(/[^0-9]+/, " ", s); print s; done = 1 } }')
  [ -n "${b// /}" ] || return 1
  set -- $b
  "$ADB" shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

# The redesigned Quick Menu asks "Disconnect?" after Disconnect; confirm it when it shows.
clue_confirm_disconnect() {
  local xml="$1"
  sleep 1
  if clue_ui_dump "$xml" && grep -qE 'text="(Disconnect|.Desconectar)\?"' "$xml"; then
    clue_tap_text "$xml" 'Disconnect|Desconectar'
  fi
  return 0
}

clue_disconnect() {
  local xml i
  xml="$(mktemp)"
  for i in 1 2 3; do
    "$ADB" shell input keyevent KEYCODE_BACK
    sleep 1.5
    if clue_ui_dump "$xml" && clue_tap_text "$xml" 'Disconnect|Desconectar'; then
      clue_confirm_disconnect "$xml"; rm -f "$xml"; return 0
    fi
    # The side-sheet Quick Menu keeps Disconnect in the power button's popover
    if clue_ui_dump "$xml" && clue_tap_desc "$xml" 'End session|Terminar sesi.n'; then
      sleep 1
      if clue_ui_dump "$xml" && clue_tap_text "$xml" 'Disconnect|Desconectar'; then
        clue_confirm_disconnect "$xml"; rm -f "$xml"; return 0
      fi
    fi
  done
  rm -f "$xml"
  return 1
}

clue_quit() {
  local xml i
  xml="$(mktemp)"
  for i in 1 2 3; do
    "$ADB" shell input keyevent KEYCODE_BACK
    sleep 1.5
    if clue_ui_dump "$xml" && clue_tap_text "$xml" 'Quit'; then
      sleep 1
      if clue_ui_dump "$xml" && grep -qE 'text="Quit [^"]*\?"' "$xml" && clue_tap_text "$xml" 'Quit'; then
        rm -f "$xml"; return 0
      fi
    fi
  done
  rm -f "$xml"
  return 1
}

clue_log_mark() {
  echo "$("$ADB" shell date +%s | tr -d '\r').000"
}
