# Point Tracker Egypt — build state

Target: one finished APK with the whole specification, published only on a pass.
Deadline: task expires Tue Dec 8 2026 15:37 EET.

## Environment (workspace box, all inside ~/dev)
- JDK 17: ~/dev/tools/jdk-17.0.21.1+2
- Android SDK: ~/dev/tools/sdk (platform 35, build-tools 35.0.0 + 34.0.0, platform-tools)
- Gradle 8.9: ~/dev/tools/gradle-8.9/bin/gradle (wrapper present in project)
- Build: `cd ~/dev/pt && export JAVA_HOME=~/dev/tools/jdk-17.0.21.1+2 ANDROID_HOME=~/dev/tools/sdk && ./gradlew :app:compileDebugKotlin`
- Project root: ~/dev/pt  (package com.pointtracker.egypt)
- Versions: AGP 8.7.3, Kotlin 2.0.21, KSP 2.0.21-1.0.28, Compose BOM 2024.10.01, Room 2.6.1, minSdk 26, target/compile 35.

## Done
- Gradle project, manifest, theme, icons, strings skeleton. Compiles.
- core/Geo.kt — Vincenty inverse + haversine, bearing, destination, projection, mercator, distance/coord formatting.
- core/GpsFilter.kt — jump/worse-fix rejection, stationary detection, separation confidence enum.
- data/db/Entities.kt — all 12 tables from spec §17. Daos.kt — DAOs. AppDatabase.kt.
- data/map/TileFormat.kt — binary tile format (PTT1) + codec (Kotlin side of the pipeline contract).
- data/map/RegionPackage.kt — zip package + manifest parse + TileCache.
- data/map/MapDataStore.kt — installed packages, tilesIn bbox, tileAt, nearestFeatureName.
- data/routing/PedestrianRouter.kt — A* over OSM tiles + user compound paths, edge/node snapping, connector-only compound joins, honest error reasons.
- location/LocationEngine.kt — fused + GPS fallback + GNSS satellite counts, filter integration, freeze Point A, mock detection.
- nav/NavigationController.kt — nav state, projection progress, off-route streak, arrival, ETA, walked distance.
- PointTrackerApp, AppRepository (thin), NavigationService stub.

## Next (in order)
1. data/map/MapPackageRepository.kt — catalog (asset JSON + optional remote), download w/ Range resume, sha256 verify, install/uninstall, states in DB.
2. data/repo/AppRepository.kt — full: seeding default categories, nearby sorted by distance from A, settings upsert, history save.
3. export/ImportExport.kt — GPX, KML, GeoJSON, CSV, backup/restore zip.
4. UI: theme (light/dark, RTL), MapCanvas (custom renderer over MapDataStore tiles), screens: Map (A/B), Saved places, Place edit, Precision record, Compare nearby, Routes, Compounds (path drawing), History, Offline maps, Settings. Navigation bar with 7 destinations.
5. strings.xml en + values-ar complete.
6. Tests: Geo (Vincenty vs known), tile codec round-trip (with a Python-generated fixture), router on a synthetic graph, filter, formatting, DB (Robolectric).
7. tools/build_packages.py — pyosmium pipeline: PBF -> PTT1 tiles -> zip + manifest; regions for Egypt + governorates + cities.
8. GitHub: token via cloud browser (config-b saving browser was busy at 15:40), repo YoussefMusic-dev/point-tracker-egypt, CI with stable keystore + emulator (GitHub runners have KVM), release asset.
9. Emulator drive in CI: install APK, run instrumented tests, screenshots; publish release only on pass.

## Notes / decisions
- No Hilt (manual construction in PointTrackerApp) to protect the build; invisible to the user, note internally.
- Map rendering is our own Canvas renderer over the PTT1 tiles (no third-party map engine), so the map and the routing graph come from the same verified package.
- Egypt map data: mapsforge country file 183.6 MB exists but we use our own pipeline from Geofabrik egypt-latest.osm.pbf (179 MB) so map + routing ship as one consistent package.

## Update 15:55 EET Dec 7
- GitHub API token obtained (account YoussefMusic-dev, scopes repo+workflow) and saved at /tmp/ghtoken in the workspace box. Browser lease released, outcome recorded.
- data/map/MapPackageRepository.kt written: catalog (bundled asset + remote), resumable download with Range, sha256 verify, install/open verification, pause/cancel, delete, reconcile with disk.
- tools/build_packages.py: OSM PBF -> PTT1 tiles; two modes: --pbf + --tile-cache (parse once, write all tiles + tiles-index.json) and single-region packaging. Requires `pip install osmium`.
- tools/make_packages.py: tile cache -> per-region .pte zips + catalog.json (25 regions defined incl. Egypt-wide and city extracts).
- Tile header bug fixed (10 ints, matches TileCodec).
Still to do: AppRepository full, ImportExport, all UI + strings, tests, catalog asset, CI workflow with keystore + emulator, repo push, release.

## Update 16:01 EET Dec 7
- ui/theme/Theme.kt (light+dark Material3, RTL), ui/L.kt (bilingual tr() helper, LocalArabic), ui/components/Common.kt (SectionCard, KeyValueRow, ConfirmDialog with Cancel as the prominent default, TextEntryDialog, InfoBanner, EmptyState).
- ui/components/OfflineMapView.kt: Canvas renderer over PTT1 tiles - polygons, street classes, street names above zoom, POIs, dashed user paths, route, track, all saved markers (never clustered away), accuracy circle, Point A and B markers, pan/zoom/tap. Says so plainly when no package covers the area.
- ui/AppViewModel.kt: central state (location, nav, route, precision session with mean/spread, packages, catalogue), route recompute, navigation start/stop with history save, precision sampling, package download/delete/verify.
- ui/screens/MapScreen.kt: Point A / Point B panel with straight-line vs walking route vs remaining, action row (Set B, Save A, Precision, Compare, Freeze A, Navigate), navigation panel, Point B picker (map / coords / saved place / clear).
- data/repo/AppRepository.kt full: seeding categories, newLocation, deleteLocation with photo cleanup, nearby, nearDuplicates, compounds, paths, routes, history, deleteAllUserData.
Next: PlaceEdit, SavedPlaces, Precision, Compare, Routes, Compounds, History, OfflineMaps, Settings, MainActivity nav, ImportExport, tests, catalog asset, CI.

## Update 16:05 EET Dec 7
- ui/screens/PlacesScreens.kt: SavedPlaces (search, sort by name/newest/nearest, category chips, distance from A, set-as-B, delete with confirm) + PlaceEditScreen (name, description, category, colour, 7-decimal lat/lon, building/floor/zone/entrance, tags, notes, Photo Picker attachments, delete with confirm).
- ui/screens/PrecisionCompareScreens.kt: PrecisionScreen (live accuracy big, satellites, averaging session with mean/best/average/scatter, save as place, honest explanation) and CompareScreen (two points, separation, N-S and E-W differences, lat/lon deltas, confidence verdict at current accuracy).
Remaining: Routes, Compounds, History, OfflineMaps, Settings screens; MainActivity + nav; ImportExport (GPX/KML/GeoJSON/CSV/backup); catalog.json asset; tests; CI workflow + keystore + emulator; repo push + release.

## 16:16 EET - full UI compiles, debug APK assembles
- ImportExport.exportBackup made suspend (Room suspend DAO calls).
- MainActivity rewritten: real shell (top bar with Offline maps + Settings, bottom NavigationBar with Map/Places/Routes/Compounds/History), overlay screens for OfflineMaps, Settings, PlaceEdit (new/existing, compound preset), Precision, Compare; runtime permission request (fine/coarse + POST_NOTIFICATIONS); file pickers for GPX/KML/GeoJSON/CSV export, import, backup, restore; snackbar wired to ViewModel message; keep-screen-on from settings; theme + RTL from settings.
- ViewModel additions: createPlace (with pending photos), saveSettings (restarts location engine), deleteAllData.
- OfflineMapsScreen and SettingsScreen got an optional onBack arrow.
- assets/catalog.json placeholder {"packages":[]} (replaced by the real catalogue from tools/make_packages.py at release).
- `:app:compileDebugKotlin` BUILD SUCCESSFUL 16:12; `:app:assembleDebug` BUILD SUCCESSFUL 16:16 -> app-debug.apk 10,634,985 bytes.
Next: unit tests (Geo/GpsFilter/tile codec/router), then OSM pipeline.

## 16:20-16:26 EET - tests pass, Egypt pipeline hit an out-of-memory wall
- Unit tests: 32 tests, 0 failures (`:app:testDebugUnitTest`). GeoTest (11), GpsFilterTest (11), TileCodecTest (5), PipelineTileTest (5).
- Pipeline proven on Monaco: osmium installed, monaco-latest.osm.pbf (709,533 B) -> 2 tiles in 0.9 s; real tile 148_875.bin (561 nodes / 565 edges / 86 lines / 53 polys / 3 POIs / 31 names) is checked in at app/src/test/resources/tiles/ and decoded by PipelineTileTest. Note: the pipeline keeps a few boundary-crossing nodes just outside a tile (12 of 561, max 0.0002 deg) so geometry and graph stay continuous; the test asserts a 0.01 deg margin and >90% inside.
- Egypt PBF downloaded complete: ~/data/egypt-latest.osm.pbf = 179,401,204 bytes (matches the published size).
- build_packages.py on the full Egypt extract was Killed during "pass 1: ways" - the box has ~2 GB RAM and pass 1 keeps every way (node refs + tags) in Python dicts. Not a data problem; a memory design problem.
- Fix planned: rewrite build_packages.py to stream in one pass with pyosmium `apply_file(locations="sparse_file_array,/tmp/pte-nodes.cache")` so way node coordinates come from a disk-backed index, and flush per-tile records to temp files when buffers exceed ~50 MB. Then a second cheap pass for POI nodes. Memory then stays flat regardless of extract size.

## 16:27-16:30 EET - pipeline rewritten to stream, memory fixed, speed is the new limit
- build_packages.py rewritten: one pass with pyosmium `apply_file(locations="sparse_file_array,<tmp>")` plus per-tile spool files (SpoolWriter, 256 open handles max) and a per-tile assembly stage (finish_tile). Memory is flat: 210 MB RSS while scanning the Egypt extract (was killed at ~2 GB before).
- Verified behaviour-preserving: Monaco rebuilt with the new code gives byte-identical tiles (770,016 and 31,907 bytes, same header counts 13043/14302/3576/1897/814/1652 and 561/565/86/53/3/31).
- main() now takes --pbf --tile-cache [--rows LOW-HIGH] [--bbox ...]; packaging stays in make_packages.py.
- Hard constraint discovered: backgrounded processes are killed when a bash call returns, and each bash call is capped at ~115 s, so a long build must either finish inside one call or be resumable.
- Speed measured: one full pass over the 179 MB Egypt extract takes more than 100 s (user time 48 s of 100 s wall, so it is I/O bound) and had not reached 250k ways. A full pass is roughly 25+ minutes, which is why per-band passes are not free either.
Next step for the next run: build the pyosmium node index ONCE into a file (osmium.index.create_map("sparse_file_array,/tmp/pte-idx")), then run band passes that reuse that index so each band pass is a cheap way-only scan; drive the bands across successive bash calls. Then make_packages.py, size the packages, and report the exact byte counts.

## 16:32 EET - pipeline split into two resumable stages (spool, assemble)
- Measured plain parse of the Egypt extract: 21,500,453 nodes, 2,433,912 ways in 55.6 s with locations=False. With the node location cache the same pass takes over 100 s, so it must run inside a single bash call (capped at ~115 s) or be split.
- build_packages.py now takes `--stage all|spool|assemble` (default all). `spool` scans and writes per-tile spool files; `assemble` turns spool files into tiles and skips tiles already on disk, so assembly is resumable across calls. The spool directory is only cleared on a spool/all run.
- Next run: `python3 build_packages.py --pbf ~/data/egypt-latest.osm.pbf --tile-cache ~/data/cache-egypt --stage spool` with timeout 115 (expect it to finish or come close), then repeat `--stage assemble` until the spool directory is empty, then make_packages.py.

## 16:33 EET - the locations pass does not fit in one call; switch to a coordinate-file design
- Ran `--stage spool` on Egypt with timeout 112: killed, but it wrote 6468 spool files / 102 MB before dying, and user time was 1m49s of 1m52s, so the pass is CPU bound (pyosmium builds a 21.5M-entry location cache on top of the 56 s parse). That spool directory is PARTIAL and must be discarded (a spool run clears it).
- Decision: stop using pyosmium's location cache. Three stages, each of which fits inside one call or is resumable:
  1. `--stage nodes` (new, ~56 s): scan nodes only, no locations; append struct('<qii') (id, lat_e7, lon_e7) to <cache>/_coords.bin. PBF nodes are id-ordered, so the file is already sorted by id.
  2. `--stage ways` (new, ~56 s): scan ways only, no locations; write a way spool of (line/poly class, flags, walkable, name, node refs) records, memory flat.
  3. `--stage assemble` (resumable): load _coords.bin into array('q') ids plus array('i') lat/lon (about 344 MB, fits), read the way spool sequentially, resolve refs with bisect (C-speed), then write per-tile spool records and finish tiles. Checkpoint the way-spool offset after each flush so a killed run resumes where it stopped.
- Then: make_packages.py to build per-region .pte + catalog.json, size everything, and only then touch GitHub CI.

## 16:36 EET - coordinate file built for all Egypt (stage nodes works, fits in one call)
- `--stage nodes` completed in 78 s: ~/data/cache-egypt/_coords.bin = 344,007,248 bytes = 21,500,453 nodes x 16 bytes (id, lat_e7, lon_e7), id-ordered. This replaces pyosmium's location cache entirely.
- Remaining pipeline work for next run: add `--stage ways` (way spool with node refs and attributes, no locations), then `--stage assemble` (load _coords.bin into array('q') ids + array('i') lat/lon, bisect refs, write per-tile spools and tiles, checkpoint the way-spool offset so it resumes after a kill). Then make_packages.py.
- Fixed: the tile-assembly loop no longer runs (or crashes) on the nodes-only stage.

## 16:44-16:57 EET - data packaged and uploaded, app release pipeline in CI

Data (done, verified):
- Egypt tile cache: 11,429 tiles, 584 MB raw, 11,265,338 graph nodes, 12,186,180 walkable edges. Cairo tile 624_600 has 38,462 nodes / 42,924 edges / 8,164 street lines / 12,384 building polygons.
- 25 packages built by make_packages.py. Country package egypt.pte = 338,807,431 bytes. City sizes from 1.2 MB (Port Said) to 106 MB (Nile Delta).
- Parent confirmed 339 MB with the user, city-first default approved, GitHub release hosting approved (tag data-v1, catalogue in the body, checksums must match).
- Release data-v1 created, 30 assets uploaded (24 single packages + egypt split into 5 parts of 70 MB + catalog.json). Verified: the 5 parts concatenate to sha256 03293edf...6594 which is exactly the catalogue value; every asset size matches the catalogue; all 29 package URLs return 200 and honour Range requests (206).
- app/src/main/assets/catalog.json is now the real catalogue with parts for egypt; the app downloads parts sequentially, verifies the whole-file sha256, resumes with a .resume.json sidecar and Range requests, and only marks a package installed after the checksum and a successful open.

App changes this stretch:
- Multi-part download support in MapPackageRepository (CatalogEntry.parts, fetchInto with range resume, resume sidecar).
- First-run dialog: if no package is installed it offers the smallest package covering the current position (Cairo 16.4 MB) or the whole country with its real size, then opens Offline Maps if dismissed.
- README.md, docs/LIMITATIONS.md, RELEASE_NOTES.md added (spec section 21 deliverables).
- CI: .github/workflows/android.yml with three jobs (build+unit tests, emulator device run, signed release on v* tag). Keystore generated locally (pointtracker-release.jks, gitignored) and stored as repo secrets KEYSTORE_BASE64 / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD.
- First device run failed with NoSuchMethodError in androidx.tracing (espresso/test platform mismatch). Fixed by adding androidTestImplementation androidx.tracing:tracing:1.2.0 and granting POST_NOTIFICATIONS in the test rule.

Next: confirm the newest CI run (commit 4373508) passes both jobs, then push tag v1.0.0 to build and publish the signed APK, and report the download link.

## 17:19 release verification (v1.0.0 published, v1.0.1 in flight)
- Run 47850157858 all three jobs success. Release v1.0.0 published 17:17 EET, asset point-tracker-egypt-v1.0.0.apk 7,235,067 bytes, sha256 df109f97...4308c.
- apksigner verify: v2 scheme true, signer CN=Point Tracker Egypt, O=YoussefMusic-dev, C=EG, cert sha256 043c9dd515cf1e4c154b64641d02cd6a3663dd3738bc69cbe96ed3d27a4c3aec. aapt2: com.pointtracker.egypt, versionCode 1, versionName 1.0.0, minSdk 26, targetSdk 35, launcher .MainActivity.
- Found: data-v1 catalog.json asset was missing the "parts" list for egypt (only the single egypt.pte url, which is not an asset). Deleted and re-uploaded the app's own catalogue; data-v1 catalog.json is now byte-identical (sha256 498cd4e1...) to assets/catalog.json inside the APK.
- Added to the release job: install the signed APK on the API 34 emulator, launch MainActivity, assert resumed activity, fail on FATAL EXCEPTION, save a screenshot artifact. Bumped versionCode 2 / versionName 1.0.1, tag v1.0.1, run 47852580899.
- After v1.0.1 verifies: delete release v1.0.0 + tag so only one version exists.

## 18:01 v1.0.1 published and verified (single version)
- Run 47858303760 all jobs success, including the new install check (script .github/scripts/install-check.sh). Release v1.0.1 published 17:57:36 EET.
- Asset point-tracker-egypt-v1.0.1.apk 7,235,071 bytes, sha256 152cd58608d8a7859033f80a0cef780c529dd368fa2352569d680ed6db674e43.
- apksigner verify: ok, cert sha256 043c9dd5...c3aec (same key as v1.0.0). aapt2: com.pointtracker.egypt, versionCode 2, versionName 1.0.1, minSdk 26, targetSdk 35.
- Bundled assets/catalog.json byte-identical to data-v1/catalog.json (sha256 498cd4e1...809d).
- Launch screenshot from the CI emulator: app opens on the map with Point A/B, five tabs, first-run "Install a map to start" offering Port Said 1.2 MB / Egypt 338.8 MB. Saved at /downloads/shot/release-launch.png.
- Deleted release v1.0.0 and tag v1.0.0 (204/204). Only releases left: v1.0.1 (APK) and data-v1 (30 assets). Release body now carries a "How this build was checked" section.
- Still unexercised end to end: the map package download path against the live data-v1 release (parts join, resume, sha). Next: instrumented test on CI that downloads port-said from the real release and opens it.

## 19:10 Arabic pass
- Screenshot harness works: manual install of both APKs + am instrument + run-as pull (gradle connected tests uninstall the app, which is why the pull came back empty twice).
- First real Arabic screenshots (/downloads/shots3) showed RTL is correct: title right, actions left, tabs mirrored, Point A on the right and Point B on the left.
- Real defect found: package names stayed English inside Arabic sentences ("الأقرب لك: Cairo 16.4 MB", button "تحميل Cairo", and the kind word "country"). Fixed with a display-only Arabic name map in ui/PackageLabels.kt plus kindLabel().
- The first-run dialog was covering every screen in that run because the test never dismissed it; the test now waits for the dialog in either language and closes it before driving the screens.

## 20:15 v1.0.2 published and verified (one version again)
- Fixes: bidi isolation for coordinates, accuracy, distances, durations, package sizes and the licence run (display layer only; exporters untouched); Arabic category names; chip row scrolls and never wraps mid-word; empty-map card lifted above the recenter/zoom column.
- Run 47885288400 green on build, device tests and the signed release (install+launch check). Release v1.0.2 published 18:09:25 EET.
- Asset 7,235,071 bytes, sha256 256cbe425e4bdc0c18ab9e5f79e0813262d72df8a0fef082ac805eca7bcb9c74. Cert 043c9dd5...c3aec (same key). versionCode 3, versionName 1.0.2, minSdk 26. Bundled catalog == data-v1 catalog (498cd4e1...809d).
- Arabic screenshots re-checked: coordinates read 39.2372550 , -123.1500317, accuracy ±5.0 m, sizes 338.8 MB / 51.1 MB, chips Arabic, no overlap, licence line clean.
- Deleted release v1.0.1 and its tag. Releases now: v1.0.2 (APK) and data-v1 (maps).
- Open: the user's decision on the default language (his spec says English default; app currently English until switched in Settings).

## 20:51 EET Dec 7 - Arabic copy pass, APK replaced in place on v1.0.2
- Parent caught the empty-state typo (حفل -> حمّل) and asked for a full hand proofread of the Arabic copy.
- Fixed: هذا/هذه agreement, Arabic-Indic digits -> ASCII everywhere, التبيه -> التنبيه, (أقصى دقة للـGPS) -> (أقصى دقة لنظام GPS),
  update-interval sentence now matches English, المشى -> المشي, snackbar messages (11) translated, settings footer reads BuildConfig.VERSION_NAME.
- Parent wording decisions: حمّل خريطة للبدء; تصفية قفزات GPS; keep المشوار and use سجل المشاوير everywhere;
  مناسب للكراسي المتحركة in full; empty state "حمّل مصر كلها، أو مدينتك وحدها لحجم أصغر بكثير."
- Download pair: تحميل = download, جاهزة = on the phone and ready. تثبيت dropped from map data entirely
  (offline screen title -> الخرائط دون اتصال; map empty line -> لا توجد خريطة جاهزة). Map screen freeze keeps تثبيت أ / مثبتة (parent approved).
- Workflow: the publish step now runs `gh release upload --clobber` when the release already exists, so a rebuild replaces the
  asset at the same URL. Tag v1.0.2 force-moved to the new commit each time.
- Run 47889451174 green (build+unit, emulator device run, release install check + launch, asset replace).
- Asset now sha256 3301809cb578b45834072e2c4c3dd52e011335c78398a75b8364e7f97fa33ecd, 7,235,071 bytes,
  cert 043c9dd5..., versionCode 3 / versionName 1.0.2, bundled catalogue 498cd4e1... unchanged.
- Still open with the user: whether English stays the default language (his spec) or Arabic/follow-phone.
- 20:52 parent follow-up (staged for next build, NOT pushed): compounds are مجموعات everywhere - مجموعاتي, المجموعات tab,
  لا توجد مجموعات بعد, مجموعة جديدة, اسم المجموعة, حذف هذه المجموعة؟, ستُحذف المجموعة ومساراتها, snackbars, and the empty-state
  instruction "أنشئ مجموعة لمكان تتجول فيه، ثم أضف نقاطها والمسارات بينها." No مجمع left in the Arabic copy.
- 20:53 CORRECTION: the shipped source used the مجمع family consistently (مجمعاتي / المجمعات / مجمع جديد / اسم المجمع /
  لا توجد مجمعات بعد). English UI and the spec both say "Compounds" (§ "4. My Compounds", nav list "Compounds"), so the
  مجموعات change was reverted. Staged for the next build: only the empty-state line,
  "أنشئ مجمعاً لمكان تتجول فيه، ثم أضف نقاطه والمسارات بينها." Diff vs the published commit 7eeec88 is that one line.

## 22:38 EET Dec 7 - ANR fix (v1.0.3, in verification)
Cause (all main-thread):
1. AppViewModel called mapData.reload() on Main after every download/verify/delete and at startup; reload opened every
   package zip and parsed manifest.json (country package: 940 KB JSON, 11,429 tiles), with no reuse between calls.
2. OfflineMapView's tile loader was keyed only on camera+viewport, so a newly installed package never redrew until the user panned.
3. Renderer issued two drawLine calls per street segment and decoded up to 120 tiles before the first frame.
Fix:
- MapDataStore.reload is suspend + Dispatchers.IO, reuses open packages (isSameFile), RegionPackage manifest is lazy with a
  cell index and a locked zip; MapDataStore.refsIn/readTile allow streaming; dataVersion bumps on reload.
- OfflineMapView streams refs -> tiles -> geometry (6 tiles = first frame, 64 tile cap), draws via batched Paths in metre space
  with one transform, LOD by zoom, spinner while loading, empty card only when there is no coverage, and watches
  mapData.dataVersion so any install path redraws the map.
- versionCode 4 / versionName 1.0.3; perf test MapOpenPerformanceTest + .github/scripts/perf-e2e.sh + perf-e2e job.
Measured on the fixed build (emulator, real downloads): reload on main 23-51 ms, worst main delay 0 ms, pan 120 ms.
Still open: the perf test's tiles-on-screen counter (harness), now wired to the drawing path; awaiting a green run to tag v1.0.3.

## 14:49 EET Dec 8 — compound network: connections that actually join, and sentences instead of silence
New builder agent on this app (the previous one expired at 15:37).

- `PedestrianRouter.prepareWithTiles(tiles, paths, saved)`: the same preparation as `prepare`, from tiles
  already in hand, so the compound network can be routed and tested without a package and without a device.
  A compound with paths is now routable with no map package at all; `NO_MAP_DATA` only when there is neither.
- Street connections: the old code snapped BOTH ends of a connection onto the nearest street node, so a
  compound whose corner happened to sit within 40 m of a street lost its compound end and stayed an island,
  while the path still said "street connection". Now each end is joined where it actually reaches a street:
  a short edge of the real ground distance from the compound point to the nearest point on a walkable
  street (node or mid-edge), only within `CONNECTOR_SNAP_M` = 12 m. The compound end keeps its identity.
- `data/routing/CompoundNetworkCheck.kt`: per-connection status from the installed tiles — joined with the
  gap, or not joined with the distance to the nearest walkable street, or no map covering the spot.
- Compounds screen: each connection row says whether it is joined and how far the street is; tapping any
  path opens its details with the same plain sentence; a banner states when the whole compound is not
  joined. No warning styling.
- Deleting a saved place now deletes the compound paths that started or ended there and says how many
  ("Deleted Corner 2, and the 1 compound path(s) that started or ended there"). Deleting a compound now
  actually deletes its paths (the dialog promised it; the code did not).
- `CompoundRouterTest` (JVM, no device): a 200 m block, two interior points 40 m apart. Street-only route
  goes round (>250 m), with the compound path it is the drawn 40 m, a street connection makes the compound
  reachable from the street and is reported joined with its gap, a connection that stops 40 m short is
  reported not joined and the router keeps the compound an island.
Next: device run of the whole flow on the emulator with the real Cairo package (create compound, add the
corners, add the paths, add the street connection, before/after route pictures, and the two sentences).
