#!/usr/bin/env bash
# Runs the emulator tests, prints every failure with its message and keeps the test screenshots.
set -uo pipefail
app=com.tessellators.reader.debug
./gradlew installDebug installDebugAndroidTest || exit 1
# System dialogs of a slow emulator would swallow the taps meant for the app.
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
adb logcat -c
adb shell am instrument -w "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee instrumented.txt
mkdir -p screenshots
adb pull "/sdcard/Android/data/$app/files/." screenshots || true
if ! grep -q '^OK (' instrumented.txt; then
  adb logcat -d | grep -E 'AndroidRuntime|TestRunner: (started|failed)' | tail -60
  exit 1
fi
