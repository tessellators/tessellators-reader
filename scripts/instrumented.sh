#!/usr/bin/env bash
# Runs the emulator tests, prints every failure with its message and keeps the test screenshots.
# Started by check.ps1 -Device. ANDROID_SERIAL chooses the device.
set -uo pipefail
# Git Bash would turn /sdcard into a Windows path.
adb() { MSYS_NO_PATHCONV=1 command adb "$@"; }
app=com.tessellators.reader.debug
out=build/instrumented
rm -rf "$out"
mkdir -p "$out/screenshots"
./gradlew installDebug installDebugAndroidTest || exit 1
# System dialogs of a slow emulator would swallow the taps meant for the app.
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
adb logcat -c
# A slow emulator needs more patience: WAIT=300000 scripts/instrumented.sh
adb shell am instrument -w ${WAIT:+-e wait "$WAIT"} "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee "$out/result.txt"
adb pull "/sdcard/Android/data/$app/files/." "$out/screenshots" || true
if ! grep -q '^OK (' "$out/result.txt"; then
  adb logcat -d | grep -E 'AndroidRuntime|TestRunner: (started|failed)' | tail -60
  exit 1
fi
