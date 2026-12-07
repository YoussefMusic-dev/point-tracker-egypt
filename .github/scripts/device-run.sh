#!/usr/bin/env bash
# Runs the instrumented tests on the emulator, then pulls the screenshots the Arabic test took.
# The screenshots live in the app's private files dir, so they come out through run-as.
set -uo pipefail

./gradlew :app:connectedDebugAndroidTest --console=plain
status=$?

mkdir -p shots
adb shell run-as com.pointtracker.egypt ls files/shots || true
for name in $(adb shell run-as com.pointtracker.egypt ls files/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as com.pointtracker.egypt cat "files/shots/$name" > "shots/$name" || true
done
ls -l shots || true
exit $status
