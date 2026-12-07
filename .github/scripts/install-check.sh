#!/usr/bin/env bash
# Installs the signed release APK on the running emulator, launches it, and
# fails if the app does not reach the activity stack or crashes on start.
set -euo pipefail

APK=app/build/outputs/apk/release/app-release.apk
PKG=com.pointtracker.egypt
test -f "$APK"
echo "Installing $APK"

adb install -r "$APK"
adb shell pm list packages | grep -q "$PKG"

# Pre-grant the runtime permissions so the launch is not blocked by a system
# dialog; the app is still exercised on a first run because it has never run.
adb shell pm grant "$PKG" android.permission.ACCESS_FINE_LOCATION || true
adb shell pm grant "$PKG" android.permission.ACCESS_COARSE_LOCATION || true
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true

adb logcat -c
adb shell am start -W -n "$PKG/$PKG.MainActivity"
sleep 20

STACK="$(adb shell dumpsys activity activities || true)"
RESUMED="$(echo "$STACK" | grep -E 'mResumedActivity|topResumedActivity' | head -2 || true)"
echo "RESUMED: $RESUMED"
echo "$STACK" | grep -q "$PKG" || { echo "The app never reached the activity stack"; exit 1; }

if ! echo "$RESUMED" | grep -q "$PKG"; then
  echo "$RESUMED" | grep -q 'permissioncontroller' || { echo "Unexpected foreground activity: $RESUMED"; exit 1; }
  echo "NOTE: a system permission dialog is on top; the app itself is in the stack"
fi

if adb logcat -d | grep -q 'FATAL EXCEPTION'; then
  adb logcat -d | grep -A40 'FATAL EXCEPTION'
  exit 1
fi

adb exec-out screencap -p > release-launch.png
ls -l release-launch.png
