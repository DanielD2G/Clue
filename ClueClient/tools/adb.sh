# Sets ADB to the adb executable the tools use; source it from a script in this folder.
# Order: $ADB if already set, $ANDROID_HOME's platform-tools, the SDK in %LOCALAPPDATA%, then
# DroidScreen's copy. adb reads ANDROID_SERIAL itself, so set it to pick one device when several
# are connected, for example ANDROID_SERIAL=HA2PLGSY tools/measure.sh clue.
if [ -z "${ADB:-}" ]; then
  if [ -n "${ANDROID_HOME:-}" ] && [ -x "$ANDROID_HOME/platform-tools/adb.exe" ]; then
    ADB="$ANDROID_HOME/platform-tools/adb.exe"
  elif [ -x "$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe" ]; then
    ADB="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
  else
    ADB="/c/Program Files/DroidScreen/adb/adb.exe"
  fi
fi
