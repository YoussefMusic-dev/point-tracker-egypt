#!/usr/bin/env bash
# Runs the instrumented tests on the emulator, then pulls the screenshots the Arabic test took.
set -uo pipefail

./gradlew :app:connectedDebugAndroidTest --console=plain
status=$?

mkdir -p shots
adb pull /sdcard/Android/data/com.pointtracker.egypt/files/shots shots || true
ls -l shots || true
exit $status
