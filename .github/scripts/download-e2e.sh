#!/usr/bin/env bash
# Downloads a real map package from the published data release through the app's own code.
set -uo pipefail

./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.pointtracker.egypt.MapDownloadE2ETest \
  -Pandroid.testInstrumentationRunnerArguments.downloadE2e=true \
  --console=plain
