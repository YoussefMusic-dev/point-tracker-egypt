#!/usr/bin/env bash
# Downloads a real map package from the published data release through the app's own code.
set -uo pipefail

./gradlew :app:connectedDebugAndroidTest \
  --no-configuration-cache \
  -Pandroid.testInstrumentationRunnerArguments.class=com.pointtracker.egypt.MapDownloadE2ETest \
  -Pandroid.testInstrumentationRunnerArguments.downloadE2e=true \
  --console=plain
status=$?

xml=$(ls app/build/outputs/androidTest-results/connected/debug/*.xml 2>/dev/null | head -1)
if [ -z "$xml" ]; then
  echo "No test result file was produced."
  exit 1
fi
echo "Result file: $xml"
grep -o 'tests="[0-9]*" failures="[0-9]*" errors="[0-9]*" skipped="[0-9]*"' "$xml" | head -3
if ! grep -q 'skipped="0"' "$xml"; then
  echo "The download test was skipped instead of run; the instrumentation argument did not reach it."
  exit 1
fi
exit $status
