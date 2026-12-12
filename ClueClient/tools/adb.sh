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

# The app the tools drive: the debug app (com.clue.client.debug) unless CLUE_PACKAGE names another.
# The release app (com.clue.client) is the owner's, so a script that force-stops or launches it
# also needs CLUE_ALLOW_RELEASE=1; clue_require_drivable stops the script otherwise.
export CLUE_PACKAGE="${CLUE_PACKAGE:-com.clue.client.debug}"
clue_require_drivable() {
  if [ -n "${CLUE_FRONT_BUFFER:-}" ] && [ "$CLUE_PACKAGE" != com.clue.client.debug ]; then
    echo "Front buffer tests require com.clue.client.debug" >&2
    exit 2
  fi
  if [ "$CLUE_PACKAGE" = com.clue.client ] && [ "${CLUE_ALLOW_RELEASE:-}" != 1 ]; then
    echo "Refusing to force-stop or launch com.clue.client (the release app) without CLUE_ALLOW_RELEASE=1" >&2
    exit 2
  fi
}
