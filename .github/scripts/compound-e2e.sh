#!/usr/bin/env bash
# The compound walking network, driven through the screens on an emulator with the real Cairo
# package: create the compound, save its corners, draw the paths, draw the street connection, and
# photograph what the route does before and after.
set -uo pipefail

PKG=com.pointtracker.egypt
mkdir -p shots

./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --console=plain
build=$?
if [ "$build" -ne 0 ]; then
  echo "The test build failed."
  exit "$build"
fi

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# a real handset shape, and Point A on the street beside the block the test uses
adb shell wm size 1080x2400 || true
adb shell wm density 420 || true
sleep 2
adb emu geo fix 31.229100 30.044050 30 8 1.4 90 || true
sleep 3

adb shell am instrument -w -e compoundE2e true -e class "$PKG".CompoundFlowTest \
  "$PKG".test/androidx.test.runner.AndroidJUnitRunner | tee instrument.log
status=0
if grep -q 'FAILURES' instrument.log; then
  status=1
fi
if ! grep -q '^OK (' instrument.log; then
  echo "The instrumentation run did not finish cleanly."
  status=1
fi

adb logcat -d -v threadtime > shots/logcat.txt || true
for name in $(adb shell run-as "$PKG" ls files/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as "$PKG" cat "files/shots/$name" > "shots/$name" || true
done
ls -l shots || true
exit "$status"
