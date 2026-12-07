#!/usr/bin/env bash
# Installs the signed release APK on the running emulator, launches it, and
# fails if the app does not come to the foreground or crashes on start.
set -euo pipefail

APK=app/build/outputs/apk/release/app-release.apk
test -f "$APK"
echo "Installing $APK"

adb install -r "$APK"
adb shell pm list packages | grep -q com.pointtracker.egypt

adb logcat -c
adb shell am start -W -n com.pointtracker.egypt/com.pointtracker.egypt.MainActivity
sleep 15

RESUMED="$(adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -2 || true)"
echo "RESUMED: $RESUMED"
echo "$RESUMED" | grep -q com.pointtracker.egypt

if adb logcat -d | grep -q 'FATAL EXCEPTION'; then
  adb logcat -d | grep -A40 'FATAL EXCEPTION'
  exit 1
fi

adb exec-out screencap -p > release-launch.png
ls -l release-launch.png
