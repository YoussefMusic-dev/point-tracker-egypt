#!/usr/bin/env bash
# Builds and installs both APKs, runs the instrumented tests with am instrument, and then pulls
# the Arabic screenshots out of the app's files dir before anything is uninstalled.
set -uo pipefail

PKG=com.pointtracker.egypt

./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --console=plain
build=$?
if [ "$build" -ne 0 ]; then
  echo "The test build failed."
  exit "$build"
fi

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

adb shell am instrument -w "$PKG".test/androidx.test.runner.AndroidJUnitRunner | tee instrument.log
status=0
if grep -q 'FAILURES' instrument.log; then
  status=1
fi
if ! grep -q '^OK (' instrument.log; then
  echo "The instrumentation run did not finish cleanly."
  status=1
fi

mkdir -p shots
adb shell run-as "$PKG" ls files/shots || true
for name in $(adb shell run-as "$PKG" ls files/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as "$PKG" cat "files/shots/$name" > "shots/$name" || true
done
ls -l shots || true
exit "$status"
