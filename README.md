# Point Tracker Egypt

An offline Android app for walking navigation in Egypt. Point A is your live position, Point B is
where you are going, and the map, the walking network and the routing all live on the phone.

The app is built for one specific requirement that ordinary map apps get wrong: **two places five
metres apart must stay two places**. They keep their own names, their own full-precision
coordinates, and nothing is merged, rounded away, clustered out of reach, or deleted because
something else is nearby.

## What it does

- **Point A / Point B discipline.** Point A is always the live fix and is never replaced by an old
  saved point. Point B changes only when you choose it.
- **Saved places** with names, notes, tags, categories, floor/building/zone/entrance labels, photos,
  and editing and deleting everywhere. Deleting always asks first.
- **Honest accuracy.** The app shows the accuracy the phone reports, marks simulated positions as
  simulated, and says when two nearby points cannot be confidently separated at the current
  accuracy. It never claims five-metre accuracy.
- **Offline maps of Egypt** built from OpenStreetMap: one country package plus 24 region and city
  packages. Each package carries both the drawing geometry and the pedestrian routing graph, so a
  package is either fully usable or absent, never half-installed.
- **Offline pedestrian routing** over a real walking graph: footpaths, steps, one-way streets, access
  and wheelchair tags. No invented roads, no hidden online fallback.
- **Live navigation** with remaining walking distance, off-route detection, arrival radius, and a
  track that rejects impossible GPS jumps while keeping the raw fixes.
- **Precision recording**: take a series of fixes at one spot and save the mean position with the
  spread and the best and mean accuracy shown.
- **Compare**: see two saved places side by side with the separation and whether the current accuracy
  can tell them apart.
- **My compounds**: build your own network of gates, entrances, stairs and paths inside a compound,
  with one-way and accessible flags, and route through it.
- **Walking history** with distance, duration and the recorded track.
- **Import and export**: GPX, KML, GeoJSON, CSV, plus full backup and restore as a zip.
- **English and Arabic**, light and dark, works with no internet at all once a package is installed.

## Building

Requirements: JDK 17, Android SDK with platform 35 and build-tools 35.0.0.

```
./gradlew :app:assembleDebug          # debug APK
./gradlew :app:testDebugUnitTest      # 32 JVM tests
./gradlew :app:connectedDebugAndroidTest   # device/emulator tests
```

A signed release build reads the key from the environment:

```
export PTE_KEYSTORE=/path/to/pointtracker-release.jks
export PTE_STORE_PASSWORD=...
export PTE_KEY_ALIAS=pointtracker
export PTE_KEY_PASSWORD=...
./gradlew :app:assembleRelease
```

CI (`.github/workflows/android.yml`) runs the unit tests, installs the app on an emulator and drives
it, then builds and signs the release APK and publishes it when a `v*` tag is pushed. The signing key
is stable per app and lives in the repository secrets, so every release upgrades the previous one.

## Map data

The map pipeline lives in `tools/`:

```
python3 tools/build_packages.py --pbf egypt-latest.osm.pbf --tile-cache ./cache --stage all
python3 tools/make_packages.py --tile-cache ./cache --out ./packages --url-base <release url>
```

`build_packages.py` streams the extract and writes one binary tile per 0.05 degree cell. It never
holds the country in memory: coordinates go to a sorted file, ways go to a spool file, and tiles are
assembled afterwards. Data is © OpenStreetMap contributors, ODbL 1.0.

## Honest limits

See [docs/LIMITATIONS.md](docs/LIMITATIONS.md). The short version: phone GPS accuracy is usually 5 to
20 metres outdoors and worse between buildings; the app reports what it gets, warns when close-range
positioning is unreliable, and never pretends otherwise.
