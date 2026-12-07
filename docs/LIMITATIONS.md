# What this app can and cannot do

Written so nobody has to guess. Every point below is a real limit of phone hardware, of
OpenStreetMap data, or of a deliberate design choice.

## GPS accuracy

- A phone's reported accuracy is an estimate of the radius that contains the true position about 68%
  of the time. It is typically 3 to 8 metres with a clear sky view, 10 to 30 metres in a street with
  tall buildings, and worse indoors, in basements, under trees or in tunnels.
- **Five metres is not an accuracy claim.** It is the requirement that two points five metres apart
  stay two separate saved points. The app stores both, with their own names and unrounded
  coordinates, and shows you whether the current accuracy can tell them apart.
- The app displays the accuracy the phone reports and marks fixes that Android flags as simulated as
  **SIMULATED**. It never presents a simulated position as a real one.
- Between tall buildings, GNSS signals bounce and the position can wander by tens of metres while you
  stand still. The app rejects physically impossible jumps, but it cannot turn a bad fix into a good
  one.

## Saved places

- Two saved places closer together than the current accuracy cannot be confidently told apart. The
  app says so (unreliable / low confidence) instead of pretending the difference is real.
- Nothing is merged, clustered or hidden. Marker clustering, if it ever appears, must never make an
  individual saved place unreachable; saved places are always listed and searchable.
- Coordinates are stored as full-precision doubles, never rounded for display.

## Maps and routing

- Map data comes from OpenStreetMap. Coverage varies: a new compound, a private building interior or
  a road built last month may be missing or wrong.
- **A compound is never assumed to be fully mapped.** That is why compounds have their own path
  editor: you draw the gates, entrances, stairs and paths yourself and the router uses them.
- Routing runs only on the walking graph inside the installed package. The app does not invent roads,
  does not route through private land it has no data for, and never silently falls back to an online
  service.
- If no package covers an area, the app says so instead of drawing an empty map and pretending.
- A package counts as installed only when its file is on the phone, its checksum matches the
  published one, and the package opens with at least one tile.

## Navigation

- Walking distance shown during navigation is the distance along the calculated route, not the
  straight line. The straight line is shown separately and labelled as such.
- Arrival is detected by the arrival radius you set, so it triggers when you are near the destination,
  not necessarily exactly on it.
- Background navigation needs the foreground service notification, which needs the notification
  permission on Android 13 and later.
