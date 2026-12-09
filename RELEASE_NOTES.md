# Point Tracker Egypt

An offline GPS point tracker for walking in Egypt. Point A is where you are, Point B is where you want to go, and the app keeps them separate, named, and never rounded.

## What's new in 1.0.8

- **A message never hides the screen.** "Saved: ..." and the other messages used to be drawn on top of whatever was underneath, so the path row you had just created, or the distance and the coordinates on the map, could be covered for a few seconds. The message now takes its own strip at the top and the screen below it moves down, so nothing is ever behind it.
- **The map stays inside its own space.** When the screen above the map changed height, the map could paint a stale frame over it. The map is now clipped to its own bounds and cannot draw over anything above or below it.

## What's new in 1.0.7

- **Your own compound now carries the walk.** Build the network inside a compound once, add one path that reaches the street, and a walk between two points inside it goes through the compound instead of around the block. On a downtown Cairo compound that was 393 m the long way round and is now 53 m through your own paths.
- **Every connector says whether it reaches the street.** Each path in the compound shows either the street it joins and how far the join is ("Joined to the street network, 4 m from the compound point") or the gap when it stops short ("Not joined to the street network: the nearest walkable street is 32 m away"). A connector that stops short is visible before you walk it, not after.
- **A compound with no way out says so.** If no path in the compound reaches a street, the screen says the compound is not joined yet and tells you what to draw, instead of quietly routing you the long way.
- **Saving a corner keeps you in the compound.** After you save Point A as a corner, you come back to the compound with the count updated, so the next corner is one tap away instead of a trip back through the list.
- **The compound names the points it holds.** "3 points: Corner 1, Corner 2, Gate" sits above the buttons, so you can see what saved and what من and إلى will offer.
- **Tapping a path shows what it is.** Tap any path to see its two ends, its length, whether it is two-way, has stairs, is accessible or restricted, and whether it is joined to the street.
- **Deleting a place or a compound takes its paths with it, and says how many.** "Deleted Corner 2, and the one compound path that started or ended there". No path is left pointing at a place that is gone, and nothing disappears without a count.

## What's new in 1.0.6

- **Asking for a route twice no longer closes the app.** Setting a destination while a route was still being worked out could crash the app: the walking graph was being rebuilt underneath the search that was reading it. Route requests now go through one at a time, so a second tap waits its turn instead of closing the screen.

## What's new in 1.0.5

- **The arrival time keeps working when you stand still.** It used to show "--" the moment the phone reported no speed, which is exactly what happens when you stop to look at the screen. It now falls back to your own average walking speed for this walk, and only shows "--" before you have moved at all.
- **Every unit follows the language on screen.** Distance, accuracy and speed now go through one formatter: m and km in English, م and كم in Arabic, and the same for m/s and km/h. The numbers themselves never change with the language.
- **A blue heading arrow shows which way you are facing.** It sits at your position on the map, turned to the direction the phone reports. When your position is off the visible map it pins to the edge pointing at you, with the distance to it beside it.

## What's new in 1.0.4

- **The map has room to be a map.** On a small screen the map was a strip about eighty pixels tall. The chips now sit on one line, the coordinates on one line, the duplicate accuracy reading is gone from the Point A card, and the secondary actions (Precision, Compare, Freeze A) are behind one More control. The map roughly doubled in height without losing a single control.
- **Nothing wraps off the screen.** The chips and the action buttons wrap onto another line instead of being cut at the edge, in English and in Arabic, with four-digit distances.
- **Arabic is Arabic all the way down.** The snap notice, every reason a route can fail, the position warnings, the saved and deleted messages, the package download failures and the import and export results were English sentences produced below the screen. They are now written on the screen in the language the app is set to, with the number and unit placed correctly inside the Arabic sentence.
- **The map stops fighting the walker.** Following your position now happens when a new fix arrives and stops the moment you drag the map; the Recenter button hands it back.
- **The bottom tab labels stay on one line.** "Compounds" was breaking in half on narrow screens; every tab label is now a single line that fits its slot, checked at the smallest width the app supports.

## What's new in 1.0.3

- **The map opens without freezing.** After installing a map package, the app no longer stops responding. The package is opened, read and drawn off the main thread, the first frame appears immediately and the rest of the map fills in behind it, and the map redraws itself as soon as a package finishes installing instead of waiting for you to move the camera.
- The renderer now draws the street network as a handful of batched paths and skips detail that is invisible at the current zoom, instead of issuing two draw calls per street segment.

## What it does

- **Point A and Point B, never confused.** Point A is always your live position. It is never replaced by an old saved point. Point B only changes when you choose it.
- **Saved places that stay separate.** Two places five metres apart are stored as two places with their own names and full-precision coordinates. Nothing is merged, rounded, deleted or hidden because it is close to something else.
- **Honest accuracy.** The app shows the accuracy the phone reports and tells you when two nearby points cannot be confidently told apart at that accuracy. It never claims five-metre accuracy.
- **Offline maps of Egypt.** Real OpenStreetMap data built into packages: the whole country, regions, or your city. The map and the walking network come from the same package, so routing never depends on the internet.
- **Offline pedestrian routing.** A real walking graph with footpaths, steps, one-way streets, and access rules. It does not invent roads and does not silently fall back to online routing.
- **Live navigation.** Walking distance, remaining distance, off-route detection, and a walked track that ignores impossible GPS jumps.
- **Compounds.** Build your own network of gates, entrances, stairs and paths inside a compound, and route through it.
- **Walking history.** Every walk you finish is kept with distance, duration and track, and can be deleted.
- **Import and export.** GPX, KML, GeoJSON and CSV, plus a full backup and restore.
- **English and Arabic**, light and dark.

## Installing

1. Download the APK from the release.
2. Open it on the phone and allow installing from this source when Android asks.
3. On first launch, allow precise location, then open **Offline maps** and install your city (Cairo is about 16 MB). The whole country is available as a separate download.

## Honest limits

- Phone GPS accuracy is typically 5 to 20 metres in the open and much worse between buildings. The app reports what it gets and warns when close-range positioning is unreliable.
- Two points closer together than the current accuracy cannot be told apart with confidence, and the app says so instead of pretending.
- Map data is © OpenStreetMap contributors, ODbL 1.0. Coverage of private compounds and new buildings varies, and the app never assumes a compound is fully mapped.
