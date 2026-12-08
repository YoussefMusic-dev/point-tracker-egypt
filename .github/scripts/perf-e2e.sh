#!/usr/bin/env bash
# Downloads two real regions through the app's own code, then opens the map and pans, while the
# device performance test watches the main thread for the stalls that turn into an ANR.
#
# The instrumentation is run with am instrument rather than through gradle, because gradle
# uninstalls the app when it finishes and takes the report and the screenshots with it.
set -uo pipefail

PKG=com.pointtracker.egypt
mkdir -p perf-out
adb logcat -c || true

./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --console=plain
status=$?
if [ "$status" -ne 0 ]; then
  echo "The test build failed."
  exit "$status"
fi

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# put the emulator's GPS in Cairo, so the camera is over the data that was just downloaded
adb emu geo fix 31.2357 30.0444 30 8 1.4 45 || true
sleep 2

adb shell am instrument -w -e class "$PKG".MapOpenPerformanceTest,"$PKG".MapGesturesTest -e perfE2e true \
  "$PKG".test/androidx.test.runner.AndroidJUnitRunner | tee instrument.log
if grep -q 'FAILURES' instrument.log; then
  status=1
fi
if ! grep -q '^OK (' instrument.log; then
  echo "The performance run did not finish cleanly."
  status=1
fi

adb logcat -d -v threadtime > perf-out/logcat.txt || true
for name in $(adb shell run-as "$PKG" ls files/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as "$PKG" cat "files/shots/$name" > "perf-out/$name" || true
done
ls -l perf-out || true

echo "=== performance report ==="
cat perf-out/perf.txt 2>/dev/null || echo "no perf.txt was pulled off the device"

echo "=== main thread trouble from logcat ==="
grep -E "PERF|MAP |ROUTE |GESTURE |ANR in|not responding|Skipped [0-9]+ frames|Davey" perf-out/logcat.txt | tail -60 || true

exit "$status"
