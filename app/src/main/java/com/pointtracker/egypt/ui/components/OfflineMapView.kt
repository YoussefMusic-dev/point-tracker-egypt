package com.pointtracker.egypt.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.UserCreatedPath
import com.pointtracker.egypt.data.map.MapDataStore
import com.pointtracker.egypt.data.map.MapTile
import com.pointtracker.egypt.data.map.TileFormat
import com.pointtracker.egypt.data.routing.RouteResult
import com.pointtracker.egypt.location.LivePosition
import com.pointtracker.egypt.nav.NavigationDestination
import com.pointtracker.egypt.ui.theme.PointAmber
import com.pointtracker.egypt.ui.theme.PointBlue
import com.pointtracker.egypt.ui.theme.PointGreen
import com.pointtracker.egypt.ui.theme.PointPurple
import com.pointtracker.egypt.ui.theme.PointRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.floor
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.unit.sp
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.ui.LocalArabic
import com.pointtracker.egypt.ui.localizeUnits
import kotlin.math.atan2

data class MapCamera(
    val lat: Double,
    val lon: Double,
    val metersPerPixel: Double
) {
    fun withCenter(lat: Double, lon: Double) = copy(lat = lat, lon = lon)
    fun zoomed(factor: Double) = copy(metersPerPixel = (metersPerPixel / factor).coerceIn(0.15, 400.0))
}

private const val METERS_PER_DEG_LAT = 111132.0

/** Cap on how much geometry one screenful is allowed to draw, so a dense city cannot stall a frame. */
private const val MAX_SEGMENTS = 40_000

/**
 * A path cut into pieces small enough for the hardware canvas to rasterise. The renderer silently
 * drops a single path holding more than about 65k points, which is how a street network with 52k
 * segments drew as nothing at all; each piece here stays far below that limit.
 */
private class ChunkedPath(private val limit: Int = 4_000) {
    private val chunks = ArrayList<Path>()
    private var current = Path()
    private var points = 0
    private var lastX = 0f
    private var lastY = 0f

    private fun roll() {
        chunks.add(current)
        current = Path()
        points = 0
    }

    fun moveTo(x: Float, y: Float) {
        if (points >= limit) roll()
        current.moveTo(x, y)
        lastX = x
        lastY = y
        points++
    }

    fun lineTo(x: Float, y: Float) {
        if (points >= limit) {
            roll()
            // keep the line continuous across the cut
            current.moveTo(lastX, lastY)
            points++
        }
        current.lineTo(x, y)
        lastX = x
        lastY = y
        points++
    }

    fun close() {
        current.close()
    }

    fun build(): List<Path> {
        if (!current.isEmpty) chunks.add(current)
        return chunks
    }
}

/** The geometry of one tile set, in metres east and north of a fixed anchor. */
private class MapGeometry(
    val water: List<Path>,
    val green: List<Path>,
    val landuse: List<Path>,
    val parking: List<Path>,
    val buildings: List<Path>,
    val roads: List<Path>,
    val paths: List<Path>,
    val tracks: List<Path>,
    val pois: List<MapPoi>,
    val labels: List<MapLabel>,
    val segmentCount: Int,
    val anchorLat: Double,
    val anchorLon: Double,
    val cosLat: Double
)

private class MapPoi(val east: Float, val north: Float, val kind: Int)
private class MapLabel(val east: Float, val north: Float, val text: String, val bearingDeg: Float)

private fun buildGeometry(
    tiles: List<MapTile>,
    mPerPx: Double,
    fallbackLat: Double,
    fallbackLon: Double
): MapGeometry {
    var latSum = 0.0
    var lonSum = 0.0
    var counted = 0
    for (tile in tiles) {
        for (line in tile.lines) {
            if (line.points.size < 4) continue
            latSum += line.points[0]
            lonSum += line.points[1]
            counted++
            break
        }
    }
    val anchorLat = if (counted > 0) latSum / counted else fallbackLat
    val anchorLon = if (counted > 0) lonSum / counted else fallbackLon
    val cosLat = cos(Math.toRadians(anchorLat)).coerceAtLeast(0.15)
    val metersPerDegLon = METERS_PER_DEG_LAT * cosLat

    fun east(lon: Double): Float = ((lon - anchorLon) * metersPerDegLon).toFloat()
    fun north(lat: Double): Float = ((lat - anchorLat) * METERS_PER_DEG_LAT).toFloat()

    val water = ChunkedPath()
    val green = ChunkedPath()
    val landuse = ChunkedPath()
    val parking = ChunkedPath()
    val buildings = ChunkedPath()
    val roads = ChunkedPath()
    val paths = ChunkedPath()
    val tracks = ChunkedPath()
    val pois = ArrayList<MapPoi>()
    val labels = ArrayList<MapLabel>()

    // detail that is invisible at country or city scale is skipped instead of drawn
    val drawBuildings = mPerPx < 2.5
    val drawMinorPaths = mPerPx < 4.0
    val drawResidential = mPerPx < 8.0
    val drawPois = mPerPx < 4.0
    val drawLabels = mPerPx < 1.6

    var segments = 0

    for (tile in tiles) {
        for (poly in tile.polys) {
            if (poly.points.size < 6) continue
            if (poly.cls == TileFormat.POLY_BUILDING && !drawBuildings) continue
            val target = when (poly.cls) {
                TileFormat.POLY_WATER -> water
                TileFormat.POLY_GREEN -> green
                TileFormat.POLY_PARKING -> parking
                TileFormat.POLY_BUILDING -> buildings
                else -> landuse
            }
            var i = 0
            var first = true
            while (i + 1 < poly.points.size) {
                val x = east(poly.points[i + 1])
                val y = north(poly.points[i])
                if (first) {
                    target.moveTo(x, y)
                    first = false
                } else {
                    target.lineTo(x, y)
                }
                i += 2
            }
            target.close()
            segments++
        }

        for (line in tile.lines) {
            if (line.points.size < 4) continue
            val minor = line.cls == TileFormat.LINE_FOOTWAY || line.cls == TileFormat.LINE_PEDESTRIAN ||
                line.cls == TileFormat.LINE_SERVICE || line.cls == TileFormat.LINE_TRACK ||
                line.cls == TileFormat.LINE_CYCLEWAY || line.cls == TileFormat.LINE_OTHER
            if (minor && !drawMinorPaths) continue
            if (line.cls == TileFormat.LINE_RESIDENTIAL && !drawResidential) continue
            if (segments >= MAX_SEGMENTS) break
            val target = when (line.cls) {
                TileFormat.LINE_FOOTWAY, TileFormat.LINE_PEDESTRIAN, TileFormat.LINE_CYCLEWAY -> paths
                TileFormat.LINE_TRACK -> tracks
                else -> roads
            }
            var i = 0
            var first = true
            while (i + 1 < line.points.size) {
                val x = east(line.points[i + 1])
                val y = north(line.points[i])
                if (first) {
                    target.moveTo(x, y)
                    first = false
                } else {
                    target.lineTo(x, y)
                }
                i += 2
            }
            segments += line.points.size / 2
            if (drawLabels) {
                val name = tile.name(line.nameIndex)
                if (name != null && line.points.size >= 8) {
                    val mid = line.points.size / 4 * 2
                    val nextMid = if (mid + 3 < line.points.size) mid + 2 else mid
                    val dEast = east(line.points[nextMid + 1]) - east(line.points[mid + 1])
                    val dNorth = north(line.points[nextMid]) - north(line.points[mid])
                    val bearing = Math.toDegrees(kotlin.math.atan2(dEast.toDouble(), dNorth.toDouble())).toFloat()
                    labels.add(
                        MapLabel(east(line.points[mid + 1]), north(line.points[mid]), name, bearing)
                    )
                }
            }
        }

        if (drawPois) {
            for (poi in tile.pois) {
                pois.add(MapPoi(east(poi.lon), north(poi.lat), poi.kind))
            }
        }
    }

    return MapGeometry(
        water = water.build(), green = green.build(), landuse = landuse.build(),
        parking = parking.build(), buildings = buildings.build(), roads = roads.build(),
        paths = paths.build(), tracks = tracks.build(),
        pois = pois, labels = labels,
        segmentCount = segments,
        anchorLat = anchorLat, anchorLon = anchorLon, cosLat = cosLat
    )
}

/**
 * The offline map. Everything drawn here comes from installed packages: no tile server, no network.
 * Tiles are read and their geometry is built off the main thread, a first frame appears as soon as
 * the first tiles arrive, and the rest fills in while the screen stays responsive.
 */
/**
 * The angle the heading arrow is drawn at: the phone's own bearing when the position is on the
 * map, or the direction from the map edge towards an off-screen position. Screen y grows
 * downwards, so north is -y.
 */
fun headingArrowAngle(headingDeg: Float, onScreen: Boolean, dxPx: Float, dyPx: Float): Float {
    if (onScreen) return headingDeg
    val deg = Math.toDegrees(atan2(dxPx.toDouble(), (-dyPx).toDouble())).toFloat()
    return ((deg % 360f) + 360f) % 360f
}

@Composable
fun OfflineMapView(
    mapData: MapDataStore,
    mapVersion: Int = 0,
    camera: MapCamera,
    onCameraChange: (MapCamera) -> Unit,
    pointA: LivePosition?,
    pointB: NavigationDestination?,
    route: RouteResult?,
    savedPlaces: List<SavedLocation>,
    userPaths: List<UserCreatedPath>,
    track: List<Pair<Double, Double>> = emptyList(),
    draftPath: List<Pair<Double, Double>> = emptyList(),
    showAccuracyCircle: Boolean = true,
    onTap: ((Double, Double) -> Unit)? = null,
    onLongPress: ((Double, Double) -> Unit)? = null,
    emptyMessage: String = "No offline map is installed for this area",
    modifier: Modifier = Modifier
) {
    var viewport by remember { mutableStateOf(Size(1000f, 1600f)) }

    // The last heading the phone gave us: standing still reports no bearing, and the arrow must
    // not vanish while he reads it.
    var lastHeading by remember { mutableStateOf<Float?>(null) }
    SideEffect {
        val b = pointA?.bearingDeg
        if (b != null && b >= 0f) lastHeading = b
    }
    val realBearing = pointA?.bearingDeg
    val headingDeg = com.pointtracker.egypt.location.LocationProbe.bearingDegOverride
        ?: realBearing?.takeIf { it >= 0f }
        ?: lastHeading
    androidx.compose.runtime.LaunchedEffect(realBearing) {
        android.util.Log.i(
            "HEADING",
            "real=${realBearing} override=${com.pointtracker.egypt.location.LocationProbe.bearingDegOverride} drawn=$headingDeg"
        )
    }
    val arabicOnScreen = LocalArabic.current

    val halfLat = (viewport.height * camera.metersPerPixel) / 2.0 / METERS_PER_DEG_LAT
    val cosAtCamera = cos(Math.toRadians(camera.lat)).coerceAtLeast(0.15)
    val halfLon = (viewport.width * camera.metersPerPixel) / 2.0 / (METERS_PER_DEG_LAT * cosAtCamera)
    val minLat = camera.lat - halfLat
    val maxLat = camera.lat + halfLat
    val minLon = camera.lon - halfLon
    val maxLon = camera.lon + halfLon
    val tileKey = remember(camera.lat, camera.lon, camera.metersPerPixel, viewport) {
        "${floor(minLat * 1000)}/${floor(maxLat * 1000)}/${floor(minLon * 1000)}/${floor(maxLon * 1000)}"
    }

    // watch the store itself, so a package installed by any path redraws the map
    val storeVersion by produceState(initialValue = mapData.dataVersion, mapVersion) {
        while (true) {
            delay(300)
            val current = mapData.dataVersion
            if (current != value) value = current
        }
    }

    var geometry by remember { mutableStateOf<MapGeometry?>(null) }
    var loading by remember { mutableStateOf(true) }
    var hasCoverage by remember { mutableStateOf(true) }

    LaunchedEffect(tileKey, storeVersion, mapVersion, viewport) {
        // Wait for the camera to settle before rebuilding: rebuilding on every frame of a drag is
        // what made panning and pinching feel rough. A new key cancels this effect, so a gesture
        // in progress simply postpones the work until the fingers stop.
        if (geometry != null) delay(140)
        loading = true
        val refs = withContext(Dispatchers.IO) {
            mapData.refsIn(minLat, minLon, maxLat, maxLon, limit = 64)
        }
        hasCoverage = refs.isNotEmpty()
        if (refs.isEmpty()) {
            geometry = null
            loading = false
            return@LaunchedEffect
        }
        // read a first slice, build a first frame, then keep filling in behind it
        val tiles = ArrayList<MapTile>(refs.size)
        var published = false
        for (ref in refs) {
            if (!isActive) return@LaunchedEffect
            val tile = withContext(Dispatchers.IO) { mapData.readTile(ref.packageId, ref.ref) } ?: continue
            tiles.add(tile)
            if (!published && tiles.size >= 6) {
                published = true
                val built = withContext(Dispatchers.Default) { buildGeometry(tiles.toList(), camera.metersPerPixel, camera.lat, camera.lon) }
                if (!isActive) return@LaunchedEffect
                geometry = built
                loading = false
                mapData.noteRenderedTiles(tiles.size)
            }
        }
        val built = withContext(Dispatchers.Default) { buildGeometry(tiles, camera.metersPerPixel, camera.lat, camera.lon) }
        if (!isActive) return@LaunchedEffect
        geometry = built
        loading = false
        mapData.noteRenderedTiles(tiles.size)
        if (com.pointtracker.egypt.BuildConfig.DEBUG) {
            android.util.Log.i(
                "MAP",
                "camera=" + camera.lat + "," + camera.lon + "@" + camera.metersPerPixel +
                    " refs=" + refs.size + " tiles=" + tiles.size + " segments=" + built.segmentCount +
                    " roadsEmpty=" + built.roads.isEmpty() + " pois=" + built.pois.size +
                    " roadChunks=" + built.roads.size + " buildingChunks=" + built.buildings.size +
                    " anchor=" + built.anchorLat + "," + built.anchorLon +
                    " roadBounds=" + built.roads.firstOrNull()?.getBounds() +
                    " buildingBounds=" + built.buildings.firstOrNull()?.getBounds() +
                    " view=" + viewport.width + "x" + viewport.height
            )
        }
    }

    val colors = MaterialTheme.colorScheme
    // The gesture handlers below must not be restarted when the camera moves: restarting them
    // cancels the gesture in progress, which is what made panning and pinching feel broken.
    val liveCamera by rememberUpdatedState(camera)

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                // the map must never paint outside the space it was given: when the screen above it
                // changes height, a stale frame used to bleed over the message bar
                .clipToBounds()
                .testTag("map")
                .semantics {
                    // the on-device checks read the camera from here, so a gesture can be proven
                    // to have moved it instead of being judged by eye
                    stateDescription = camera.lat.toString() + "," + camera.lon.toString() + "," +
                        camera.metersPerPixel.toString()
                }
                .background(if (colors.background.luminance() > 0.5f) Color(0xFFF3F1EC) else Color(0xFF14181C))
                // One handler for drag, pinch and tap. Two separate handlers fought over the same
                // gesture: the tap detector took the finger, so a one-finger drag never reached the
                // map while a two-finger pinch still did.
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startedAt = down.uptimeMillis
                        var endedAt = startedAt
                        var moved = false
                        var last = down.position
                        do {
                            val event = awaitPointerEvent()
                            endedAt = event.changes.firstOrNull()?.uptimeMillis ?: endedAt
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (zoom != 1f || pan != Offset.Zero) {
                                moved = true
                                val cam = liveCamera
                                val cosLat = cos(Math.toRadians(cam.lat)).coerceAtLeast(0.15)
                                val dLat = (pan.y * cam.metersPerPixel) / METERS_PER_DEG_LAT
                                val dLon = (pan.x * cam.metersPerPixel) / (METERS_PER_DEG_LAT * cosLat)
                                onCameraChange(
                                    cam.zoomed(zoom.toDouble()).withCenter(cam.lat + dLat, cam.lon - dLon)
                                )
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                            last = event.changes.firstOrNull { it.id == down.id }?.position ?: last
                        } while (event.changes.any { it.pressed })
                        if (!moved) {
                            val cam = liveCamera
                            val geo = screenToGeo(
                                last.x, last.y, cam, Size(size.width.toFloat(), size.height.toFloat())
                            )
                            if (endedAt - startedAt >= 500L) onLongPress?.invoke(geo.first, geo.second)
                            else onTap?.invoke(geo.first, geo.second)
                        }
                    }
                }
        ) {
            viewport = Size(size.width, size.height)
            val center = Offset(size.width / 2f, size.height / 2f)
            val mPerPx = camera.metersPerPixel
            val geo = geometry

            if (geo != null) {
                val metersPerDegLon = METERS_PER_DEG_LAT * geo.cosLat
                val camEast = (camera.lon - geo.anchorLon) * metersPerDegLon
                val camNorth = (camera.lat - geo.anchorLat) * METERS_PER_DEG_LAT

                fun screenX(eastM: Double): Float = (center.x + (eastM - camEast) / mPerPx).toFloat()
                fun screenY(northM: Double): Float = (center.y - (northM - camNorth) / mPerPx).toFloat()

                // Streets are drawn in metres, transformed to pixels here: move to the centre of the
                // view, scale metres to pixels, then move the camera point to the centre.
                val px = mPerPx.toFloat()

                fun fillPath(paths: List<Path>, color: Color) {
                    for (path in paths) drawPath(path, color, style = Fill)
                }

                fun strokePath(paths: List<Path>, color: Color, widthPx: Float) {
                    for (path in paths) drawPath(path, color, style = Stroke(width = widthPx * px))
                }

                withTransform({
                    translate(center.x, center.y)
                    scale(1f / px, -1f / px, pivot = Offset.Zero)
                    translate(-camEast.toFloat(), -camNorth.toFloat())
                }) {
                    if (!geo.landuse.isEmpty()) fillPath(geo.landuse, Color(0xFFE8E4D8))
                    if (!geo.parking.isEmpty()) fillPath(geo.parking, Color(0xFFDCD6CB))
                    if (!geo.green.isEmpty()) fillPath(geo.green, Color(0xFFCFE3C2))
                    if (!geo.water.isEmpty()) fillPath(geo.water, Color(0xFFA8CBE8))
                    if (!geo.buildings.isEmpty()) {
                        fillPath(geo.buildings, Color(0xFFD8CFC4))
                        strokePath(geo.buildings, Color(0xFFB9AC9C), 0.8f)
                    }
                    if (!geo.roads.isEmpty()) {
                        strokePath(geo.roads, Color(0xFFC9C4BA), 7f)
                        strokePath(geo.roads, Color(0xFFFFFFFF), 4.5f)
                    }
                    if (!geo.paths.isEmpty()) strokePath(geo.paths, Color(0xFFB07A4A), 2.2f)
                    if (!geo.tracks.isEmpty()) strokePath(geo.tracks, Color(0xFFC2A57A), 1.8f)


                }

                if (geo.pois.isNotEmpty() && mPerPx < 4.0) {
                    for (poi in geo.pois) {
                        val x = screenX(poi.east.toDouble())
                        val y = screenY(poi.north.toDouble())
                        if (x < 0 || y < 0 || x > size.width || y > size.height) continue
                        val color = when (poi.kind) {
                            TileFormat.POI_SHOP -> PointPurple
                            TileFormat.POI_FOOD -> PointAmber
                            TileFormat.POI_HEALTH -> PointRed
                            TileFormat.POI_TRANSPORT -> PointBlue
                            TileFormat.POI_ENTRANCE -> Color(0xFF00897B)
                            else -> Color(0xFF546E7A)
                        }
                        drawCircle(color = color.copy(alpha = 0.75f), radius = 3.5f, center = Offset(x, y))
                    }
                }

                if (geo.labels.isNotEmpty() && mPerPx < 4.0) {
                    val labelCanvas = drawContext.canvas.nativeCanvas
                    val paint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        // a real label size on any screen, not a fixed pixel count
                        textSize = 10.dp.toPx()
                        color = android.graphics.Color.argb(225, 40, 40, 40)
                        textAlign = android.graphics.Paint.Align.CENTER
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }
                    // a halo so the name stays readable over streets and buildings
                    val halo = android.graphics.Paint(paint).apply {
                        color = android.graphics.Color.argb(190, 250, 249, 245)
                        style = android.graphics.Paint.Style.STROKE
                        strokeWidth = 3.dp.toPx()
                    }
                    val drawn = HashSet<String>()
                    var placed = 0
                    for (label in geo.labels) {
                        if (placed >= 40) break
                        if (!drawn.add(label.text)) continue
                        val x = screenX(label.east.toDouble())
                        val y = screenY(label.north.toDouble())
                        val margin = 36f
                        if (x < margin || y < margin || x > size.width - margin || y > size.height - margin) continue
                        var angle = label.bearingDeg
                        // keep the name upright: a street running right to left still reads left to right
                        if (angle > 90f || angle < -90f) angle += 180f
                        labelCanvas.save()
                        labelCanvas.translate(x, y)
                        labelCanvas.rotate(angle)
                        labelCanvas.drawText(label.text, 0f, 0f, halo)
                        labelCanvas.drawText(label.text, 0f, 0f, paint)
                        labelCanvas.restore()
                        placed++
                    }
                }
            }

            fun project(lat: Double, lon: Double): Offset {
                val cosLat = cos(Math.toRadians(camera.lat)).coerceAtLeast(0.15)
                val dx = ((lon - camera.lon) * METERS_PER_DEG_LAT * cosLat) / mPerPx
                val dy = ((lat - camera.lat) * METERS_PER_DEG_LAT) / mPerPx
                return Offset((center.x + dx).toFloat(), (center.y - dy).toFloat())
            }

            // the user's own paths, drawn dashed so they are never mistaken for OSM streets
            val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
            for (path in userPaths) {
                val a = project(path.fromLat, path.fromLon)
                val b = project(path.toLat, path.toLon)
                drawLine(
                    color = if (path.restricted) PointRed else PointPurple,
                    start = a, end = b, strokeWidth = 4f, pathEffect = dash
                )
            }
            if (draftPath.size >= 2) {
                for (i in 0 until draftPath.size - 1) {
                    drawLine(
                        color = PointPurple,
                        start = project(draftPath[i].first, draftPath[i].second),
                        end = project(draftPath[i + 1].first, draftPath[i + 1].second),
                        strokeWidth = 5f, pathEffect = dash
                    )
                }
            }

            // walked track
            if (track.size >= 2) {
                for (i in 0 until track.size - 1) {
                    drawLine(
                        color = PointGreen.copy(alpha = 0.8f),
                        start = project(track[i].first, track[i].second),
                        end = project(track[i + 1].first, track[i + 1].second),
                        strokeWidth = 5f
                    )
                }
            }

            // planned pedestrian route
            route?.points?.let { points ->
                if (points.size >= 2) {
                    for (i in 0 until points.size - 1) {
                        drawLine(
                            color = PointBlue,
                            start = project(points[i].lat, points[i].lon),
                            end = project(points[i + 1].lat, points[i + 1].lon),
                            strokeWidth = 9f
                        )
                    }
                }
            }

            // saved places: every one drawn, none hidden or clustered away
            for (place in savedPlaces) {
                val p = project(place.lat, place.lon)
                if (p.x < -30 || p.y < -30 || p.x > size.width + 30 || p.y > size.height + 30) continue
                drawCircle(color = Color.White, radius = 9f, center = p)
                drawCircle(color = Color(place.colorArgb), radius = 6.5f, center = p)
            }

            // Point A: accuracy first so it never hides the marker
            pointA?.let { a ->
                val p = project(a.lat, a.lon)
                if (showAccuracyCircle) {
                    val radiusPx = (a.accuracyM / mPerPx).toFloat()
                    if (radiusPx > 6f) {
                        drawCircle(color = PointBlue.copy(alpha = 0.16f), radius = radiusPx, center = p)
                        drawCircle(
                            color = PointBlue.copy(alpha = 0.5f), radius = radiusPx, center = p,
                            style = Stroke(width = 1.5f)
                        )
                    }
                }
                drawCircle(color = Color.White, radius = 12f, center = p)
                drawCircle(color = PointBlue, radius = 8f, center = p)
                drawCircle(color = Color.White, radius = 3f, center = p)

                // The blue heading triangle the online build draws: at his position turned to the
                // way he faces, or pinned to the map edge pointing at him with the distance to it
                // when his position is off the visible map.
                val heading = headingDeg
                if (heading != null) {
                    val inside = p.x > 0f && p.y > 0f && p.x < size.width && p.y < size.height
                    val edge = if (inside) p else Offset(
                        p.x.coerceIn(24f, size.width - 24f),
                        p.y.coerceIn(24f, size.height - 24f)
                    )
                    val angle = headingArrowAngle(heading, inside, p.x - edge.x, p.y - edge.y)
                    rotate(degrees = angle, pivot = edge) {
                        // a wide, short triangle like the online build's, its tail clear of the dot
                        val tri = Path().apply {
                            moveTo(edge.x, edge.y - 30f)
                            lineTo(edge.x - 15f, edge.y - 6f)
                            lineTo(edge.x + 15f, edge.y - 6f)
                            close()
                        }
                        drawPath(tri, color = Color.White, style = Stroke(width = 4.5f))
                        drawPath(tri, color = PointBlue)
                    }
                    if (!inside) {
                        val metres = Geo.distanceMeters(camera.lat, camera.lon, a.lat, a.lon)
                        val label = localizeUnits(Geo.formatDistance(metres), arabicOnScreen)
                            .replace("\u2066", "").replace("\u2069", "")
                        val paint = android.graphics.Paint().apply {
                            color = android.graphics.Color.rgb(21, 101, 192)
                            textSize = 12.sp.toPx()
                            isAntiAlias = true
                            typeface = android.graphics.Typeface.DEFAULT_BOLD
                        }
                        val halo = android.graphics.Paint(paint).apply {
                            color = android.graphics.Color.argb(200, 250, 249, 245)
                            style = android.graphics.Paint.Style.STROKE
                            strokeWidth = 3.dp.toPx()
                        }
                        val c = drawContext.canvas.nativeCanvas
                        c.drawText(label, edge.x + 15f, edge.y + 6f, halo)
                        c.drawText(label, edge.x + 15f, edge.y + 6f, paint)
                    }
                }
            }

            // the pair itself, so A and B are never both on the map with nothing joining them
            pointA?.let { a ->
                pointB?.let { b ->
                    drawLine(
                        color = PointPurple.copy(alpha = 0.85f),
                        start = project(a.lat, a.lon),
                        end = project(b.lat, b.lon),
                        strokeWidth = 4f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f), 0f)
                    )
                }
            }

            // Point B
            pointB?.let { b ->
                val p = project(b.lat, b.lon)
                val path = Path().apply {
                    moveTo(p.x, p.y)
                    lineTo(p.x - 8f, p.y - 22f)
                    lineTo(p.x + 8f, p.y - 22f)
                    close()
                }
                drawPath(path, color = PointRed)
                drawCircle(color = PointRed, radius = 8f, center = p)
                drawCircle(color = Color.White, radius = 3.4f, center = p)
            }
        }

        if (loading) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            }
        }

        if (!hasCoverage && !loading) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 150.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                    .padding(16.dp)
            ) {
                Text(
                    text = emptyMessage,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

private fun screenToGeo(x: Float, y: Float, camera: MapCamera, size: Size): Pair<Double, Double> {
    val cosLat = cos(Math.toRadians(camera.lat)).coerceAtLeast(0.15)
    val dxMeters = (x - size.width / 2f) * camera.metersPerPixel
    val dyMeters = (size.height / 2f - y) * camera.metersPerPixel
    val lon = camera.lon + dxMeters / (METERS_PER_DEG_LAT * cosLat)
    val lat = camera.lat + dyMeters / METERS_PER_DEG_LAT
    return Pair(lat, lon)
}

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue
