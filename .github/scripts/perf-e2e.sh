#!/usr/bin/env bash
# Downloads two real regions through the app's own code, then opens the map and pans, while the
# device performance test watches the main thread for the stalls that turn into an ANR.
set -uo pipefail

PKG=com.pointtracker.egypt
mkdir -p perf-out
adb logcat -c || true

./gradlew :app:connectedDebugAndroidTest \
  --no-configuration-cache \
  -Pandroid.testInstrumentationRunnerArguments.class=com.pointtracker.egypt.MapOpenPerformanceTest \
  -Pandroid.testInstrumentationRunnerArguments.perfE2e=true \
  --console=plain
status=$?

adb logcat -d -v threadtime > perf-out/logcat.txt || true
for name in $(adb shell run-as "$PKG" ls files/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as "$PKG" cat "files/shots/$name" > "perf-out/$name" || true
done
ls -l perf-out || true

echo "=== performance report ==="
cat perf-out/perf.txt 2>/dev/null || echo "no perf.txt was pulled off the device"

echo "=== main thread trouble from logcat ==="
grep -E "PERF|ANR in|not responding|Skipped [0-9]+ frames|Davey" perf-out/logcat.txt | tail -60 || true

xml=$(ls app/build/outputs/androidTest-results/connected/debug/*.xml 2>/dev/null | head -1)
if [ -z "$xml" ]; then
  echo "No test result file was produced."
  exit 1
fi
echo "Result file: $xml"
grep -o 'tests="[0-9]*" failures="[0-9]*" errors="[0-9]*" skipped="[0-9]*"' "$xml" | head -3
if ! grep -q 'skipped="0"' "$xml"; then
  echo "The performance test was skipped instead of run; the instrumentation argument did not reach it."
  exit 1
fi
exit $status
