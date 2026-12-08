#!/usr/bin/env bash
# Screenshots at a real phone size (1080x2400, 420 dpi) instead of the small 320x640 default,
# so the layout can be judged the way it looks on a handset. Same app, same test, bigger screen.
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

# a real handset shape, not the tiny default
adb shell wm size 1080x2400 || true
adb shell wm density 420 || true
adb shell wm size || true
adb shell wm density || true
sleep 3

adb emu geo fix 31.2357 30.0444 30 8 1.4 45 || true
sleep 2

adb shell am instrument -w -e class "$PKG".ArabicLayoutTest \
  "$PKG".test/androidx.test.runner.AndroidJUnitRunner | tee instrument.log
if grep -q 'FAILURES' instrument.log; then
  status=1
fi
if ! grep -q '^OK (' instrument.log; then
  echo "The phone-size run did not finish cleanly."
  status=1
fi

adb logcat -d -v threadtime > perf-out/logcat-phone.txt || true
for name in $(adb shell run-as "$PKG" ls files/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as "$PKG" cat "files/shots/$name" > "perf-out/phone-$name" || true
done
ls -l perf-out || true
exit "$status"
