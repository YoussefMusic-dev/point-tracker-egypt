package com.pointtracker.egypt.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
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
import kotlin.math.cos
import kotlin.math.floor

data class MapCamera(
    val lat: Double,
    val lon: Double,
    val metersPerPixel: Double
) {
    fun withCenter(lat: Double, lon: Double) = copy(lat = lat, lon = lon)
    fun zoomed(factor: Double) = copy(metersPerPixel = (metersPerPixel / factor).coerceIn(0.15, 400.0))
}

private const val METERS_PER_DEG_LAT = 111132.0

/**
 * The offline map. Everything drawn here comes from installed packages: no tile server, no network.
 * When nothing is installed for the visible area it says so instead of drawing an empty pretend map.
 */
@Composable
fun OfflineMapView(
    mapData: MapDataStore,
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
    val density = LocalDensity.current
    var viewport by remember { mutableStateOf(Size(1000f, 1600f)) }
    val tileKey = remember(camera.lat, camera.lon, camera.metersPerPixel, viewport) {
        val halfLat = (viewport.height * camera.metersPerPixel) / 2.0 / METERS_PER_DEG_LAT
        val cosLat = cos(Math.toRadians(camera.lat)).coerceAtLeast(0.15)
        val halfLon = (viewport.width * camera.metersPerPixel) / 2.0 / (METERS_PER_DEG_LAT * cosLat)
        "${floor((camera.lat - halfLat) * 1000)}/${floor((camera.lat + halfLat) * 1000)}/" +
            "${floor((camera.lon - halfLon) * 1000)}/${floor((camera.lon + halfLon) * 1000)}"
    }

    val tiles by produceState<List<MapTile>>(initialValue = emptyList(), tileKey) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val halfLat = (viewport.height * camera.metersPerPixel) / 2.0 / METERS_PER_DEG_LAT
            val cosLat = cos(Math.toRadians(camera.lat)).coerceAtLeast(0.15)
            val halfLon = (viewport.width * camera.metersPerPixel) / 2.0 / (METERS_PER_DEG_LAT * cosLat)
            mapData.tilesIn(
                camera.lat - halfLat, camera.lon - halfLon,
                camera.lat + halfLat, camera.lon + halfLon,
                limit = 120
            )
        }
    }

    val colors = MaterialTheme.colorScheme

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .background(if (colors.background.luminance() > 0.5f) Color(0xFFF3F1EC) else Color(0xFF14181C))
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val cosLat = cos(Math.toRadians(camera.lat)).coerceAtLeast(0.15)
                        val dLat = (pan.y * camera.metersPerPixel) / METERS_PER_DEG_LAT
                        val dLon = (pan.x * camera.metersPerPixel) / (METERS_PER_DEG_LAT * cosLat)
                        val zoomed = camera.zoomed(zoom.toDouble())
                        onCameraChange(zoomed.withCenter(camera.lat + dLat, camera.lon - dLon))
                    }
                }
                .pointerInput(camera) {
                    detectTapGestures(
                        onTap = { offset ->
                            val geo = screenToGeo(offset.x, offset.y, camera, Size(size.width.toFloat(), size.height.toFloat()))
                            onTap?.invoke(geo.first, geo.second)
                        },
                        onLongPress = { offset ->
                            val geo = screenToGeo(offset.x, offset.y, camera, Size(size.width.toFloat(), size.height.toFloat()))
                            onLongPress?.invoke(geo.first, geo.second)
                        }
                    )
                }
        ) {
            viewport = Size(size.width, size.height)
            val center = Offset(size.width / 2f, size.height / 2f)
            val cosLat = cos(Math.toRadians(camera.lat)).coerceAtLeast(0.15)
            val mPerPx = camera.metersPerPixel

            fun project(lat: Double, lon: Double): Offset {
                val dx = ((lon - camera.lon) * METERS_PER_DEG_LAT * cosLat) / mPerPx
                val dy = ((lat - camera.lat) * METERS_PER_DEG_LAT) / mPerPx
                return Offset((center.x + dx).toFloat(), (center.y - dy).toFloat())
            }

            // polygons: green, water, parking, landuse, buildings
            for (tile in tiles) {
                for (poly in tile.polys) {
                    if (poly.points.size < 6) continue
                    val path = Path()
                    var started = false
                    var i = 0
                    while (i + 1 < poly.points.size) {
                        val p = project(poly.points[i], poly.points[i + 1])
                        if (!started) {
                            path.moveTo(p.x, p.y)
                            started = true
                        } else {
                            path.lineTo(p.x, p.y)
                        }
                        i += 2
                    }
                    path.close()
                    val fill = when (poly.cls) {
                        TileFormat.POLY_WATER -> Color(0xFFA8CBE8)
                        TileFormat.POLY_GREEN -> Color(0xFFCFE3C2)
                        TileFormat.POLY_PARKING -> Color(0xFFDCD6CB)
                        TileFormat.POLY_LANDUSE -> Color(0xFFE8E4D8)
                        TileFormat.POLY_BUILDING -> Color(0xFFD8CFC4)
                        else -> Color(0xFFE0DCD2)
                    }
                    drawPath(path, color = fill)
                    if (poly.cls == TileFormat.POLY_BUILDING) {
                        drawPath(path, color = Color(0xFFB9AC9C), style = Stroke(width = 0.8f))
                    }
                }
            }

            // street and path geometry
            for (tile in tiles) {
                for (line in tile.lines) {
                    if (line.points.size < 4) continue
                    val width = when (line.cls) {
                        TileFormat.LINE_MOTORWAY -> 9f
                        TileFormat.LINE_TRUNK -> 8f
                        TileFormat.LINE_PRIMARY -> 7f
                        TileFormat.LINE_SECONDARY -> 6f
                        TileFormat.LINE_TERTIARY -> 5f
                        TileFormat.LINE_RESIDENTIAL -> 4f
                        TileFormat.LINE_SERVICE -> 2.5f
                        TileFormat.LINE_FOOTWAY -> 2.2f
                        TileFormat.LINE_PEDESTRIAN -> 2.6f
                        TileFormat.LINE_TRACK -> 1.8f
                        else -> 2f
                    }
                    val color = when (line.cls) {
                        TileFormat.LINE_FOOTWAY, TileFormat.LINE_PEDESTRIAN -> Color(0xFFB07A4A)
                        TileFormat.LINE_MOTORWAY, TileFormat.LINE_TRUNK -> Color(0xFFE8B04B)
                        else -> Color(0xFFFFFFFF)
                    }
                    var i = 0
                    while (i + 3 < line.points.size) {
                        val a = project(line.points[i], line.points[i + 1])
                        val b = project(line.points[i + 2], line.points[i + 3])
                        drawLine(color = Color(0xFFC9C4BA), start = a, end = b, strokeWidth = width + 1.6f)
                        drawLine(color = color, start = a, end = b, strokeWidth = width)
                        i += 2
                    }
                }
            }

            // street names when zoomed in enough to read them
            if (mPerPx < 1.6) {
                val paint = android.graphics.Paint().apply {
                    isAntiAlias = true
                    textSize = 22f
                    color = android.graphics.Color.argb(210, 40, 40, 40)
                }
                for (tile in tiles) {
                    for (line in tile.lines) {
                        val name = tile.name(line.nameIndex) ?: continue
                        if (line.points.size < 8) continue
                        val mid = line.points.size / 4 * 2
                        val p = project(line.points[mid], line.points[mid + 1])
                        if (p.x < 20f || p.y < 20f || p.x > size.width - 20f || p.y > size.height - 20f) continue
                        drawContext.canvas.nativeCanvas.drawText(name, p.x + 4f, p.y - 4f, paint)
                    }
                }
            }

            // points of interest
            for (tile in tiles) {
                if (mPerPx > 4.0) break
                for (poi in tile.pois) {
                    val p = project(poi.lat, poi.lon)
                    if (p.x < 0 || p.y < 0 || p.x > size.width || p.y > size.height) continue
                    val color = when (poi.kind) {
                        TileFormat.POI_SHOP -> PointPurple
                        TileFormat.POI_FOOD -> PointAmber
                        TileFormat.POI_HEALTH -> PointRed
                        TileFormat.POI_TRANSPORT -> PointBlue
                        TileFormat.POI_ENTRANCE -> Color(0xFF00897B)
                        else -> Color(0xFF546E7A)
                    }
                    drawCircle(color = color.copy(alpha = 0.75f), radius = 3.5f, center = p)
                }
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

        if (tiles.isEmpty()) {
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

private fun DrawScope.drawDashedLine(start: Offset, end: Offset, color: Color, width: Float) {
    drawLine(color = color, start = start, end = end, strokeWidth = width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f))
}
