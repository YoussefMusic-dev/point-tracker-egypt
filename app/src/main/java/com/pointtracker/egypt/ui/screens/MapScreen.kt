package com.pointtracker.egypt.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.core.SeparationConfidence
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.routing.RouteError
import com.pointtracker.egypt.data.routing.RouteResult
import com.pointtracker.egypt.location.LivePosition
import com.pointtracker.egypt.location.LocationNotice
import com.pointtracker.egypt.nav.NavigationDestination
import com.pointtracker.egypt.nav.NavigationState
import com.pointtracker.egypt.ui.components.CameraProbe
import com.pointtracker.egypt.ui.components.ConfirmDialog
import com.pointtracker.egypt.ui.components.InfoBanner
import com.pointtracker.egypt.ui.components.KeyValueRow
import com.pointtracker.egypt.ui.components.MapCamera
import com.pointtracker.egypt.ui.components.OfflineMapView
import com.pointtracker.egypt.ui.components.SectionCard
import com.pointtracker.egypt.ui.components.TextEntryDialog
import com.pointtracker.egypt.ui.theme.PointAmber
import com.pointtracker.egypt.ui.theme.PointBlue
import com.pointtracker.egypt.ui.theme.PointGreen
import com.pointtracker.egypt.ui.theme.PointRed
import com.pointtracker.egypt.ui.ltr
import com.pointtracker.egypt.ui.distanceText
import com.pointtracker.egypt.ui.accuracyText
import com.pointtracker.egypt.ui.speedText
import com.pointtracker.egypt.ui.tr

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MapScreen(
    locationState: com.pointtracker.egypt.location.LocationState,
    pointB: NavigationDestination?,
    route: RouteResult?,
    routing: Boolean,
    navState: NavigationState,
    places: List<SavedLocation>,
    mapData: com.pointtracker.egypt.data.map.MapDataStore,
    mapVersion: Int,
    userPaths: List<com.pointtracker.egypt.data.db.UserCreatedPath>,
    showAccuracy: Boolean,
    onSetPointBFromTap: (Double, Double) -> Unit,
    onSetPointBFromPlace: (SavedLocation) -> Unit,
    onSetPointBFromCoords: (Double, Double) -> Unit,
    onClearPointB: () -> Unit,
    onFreezeA: () -> Unit,
    onUnfreezeA: () -> Unit,
    onSavePointA: () -> Unit,
    onOpenPrecision: () -> Unit,
    onOpenCompare: () -> Unit,
    onStartNavigation: () -> Unit,
    onStopNavigation: () -> Unit,
    onPauseNavigation: () -> Unit,
    onResumeNavigation: () -> Unit,
    onOpenMaps: () -> Unit,
    onOpenPlaces: () -> Unit
) {
    var camera by remember {
        mutableStateOf(
            MapCamera(
                lat = locationState.displayed?.lat ?: 30.0444,
                lon = locationState.displayed?.lon ?: 31.2357,
                metersPerPixel = 1.2
            )
        )
    }
    // publish the camera for the on-device checks: the semantics readout lagged behind it
    SideEffect { CameraProbe.camera = camera }
    var followed by remember { mutableStateOf(true) }
    var pickMode by remember { mutableStateOf(false) }
    var showPointBPicker by remember { mutableStateOf(false) }
    var showCoordDialog by remember { mutableStateOf(false) }
    var showStopConfirm by remember { mutableStateOf(false) }
    // the secondary actions fold away so the map keeps the room
    var showMore by remember { mutableStateOf(false) }

    val position = locationState.displayed
    // Follow the walk only when a new fix arrives and the user has not taken the map over. This
    // used to run during composition, so every frame put the camera back on the walker.
    LaunchedEffect(followed, position?.lat, position?.lon, navState.active) {
        val fix = position
        if (followed && fix != null && navState.active) {
            camera = camera.withCenter(fix.lat, fix.lon)
        }
    }

    val straightLine = if (position != null && pointB != null) {
        Geo.distanceMeters(position.lat, position.lon, pointB.lat, pointB.lon)
    } else null

    Column(modifier = Modifier.fillMaxSize()) {
        // The Point A / Point B panel is a fixed layer of its own above the map surface: the map
        // underneath can pan and zoom and can never draw over it or move it.
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shadowElevation = 3.dp,
            modifier = Modifier.fillMaxWidth().zIndex(2f)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            tr("POINT A — YOU", "النقطة أ — أنت"),
                            style = MaterialTheme.typography.labelSmall,
                            color = PointBlue,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (position != null) Geo.formatLatLon(position.lat, position.lon)
                            else tr("Waiting for a GPS fix", "في انتظار إشارة GPS"),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when {
                                    locationState.frozen -> tr("frozen", "مثبتة")
                                    locationState.tracking -> tr("live", "مباشر")
                                    else -> tr("stopped", "متوقف")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (position?.isMock == true) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    tr("SIMULATED", "محاكاة"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PointRed,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    // Both columns take half the width: in Arabic the longer Point B label used to
                    // squeeze Point A's coordinates until the longitude was clipped away.
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text(
                            tr("POINT B — DESTINATION", "النقطة ب — الوجهة"),
                            style = MaterialTheme.typography.labelSmall,
                            color = PointRed,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (pointB != null) Geo.formatLatLon(pointB.lat, pointB.lon)
                            else tr("not set", "غير محددة"),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        )
                        Text(
                            pointB?.name?.takeIf { it.isNotBlank() } ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DistancePill(
                        tr("Straight line", "خط مستقيم"),
                        straightLine?.let { distanceText(it) } ?: "--",
                        PointAmber
                    )
                    DistancePill(
                        tr("Walking route", "مسار المشي"),
                        route?.takeIf { it.ok }?.let { distanceText(it.distanceM) } ?: "--",
                        PointBlue
                    )
                    if (navState.active) {
                        DistancePill(
                            tr("Remaining", "المتبقي"),
                            distanceText(navState.remainingM),
                            PointGreen
                        )
                    }
                    if (position != null) {
                        DistancePill(
                            tr("Accuracy", "الدقة"),
                            accuracyText(position.accuracyM),
                            if (position.accuracyM > 20f) PointRed else PointGreen
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            OfflineMapView(
                mapData = mapData,
                mapVersion = mapVersion,
                camera = camera,
                onCameraChange = { next ->
                    camera = next
                    followed = false
                    CameraProbe.moves += 1
                },
                pointA = position,
                pointB = pointB,
                route = route?.takeIf { it.ok },
                savedPlaces = places,
                userPaths = userPaths,
                showAccuracyCircle = showAccuracy,
                onTap = if (pickMode) { lat, lon ->
                    onSetPointBFromTap(lat, lon)
                    pickMode = false
                } else null,
                emptyMessage = tr(
                    "No offline map installed for this area. Open Offline Maps and install Egypt or your city.",
                    "لا توجد خريطة جاهزة لهذه المنطقة. افتح الخرائط وحمّل مصر أو مدينتك."
                ),
                modifier = Modifier.fillMaxSize()
            )
            if (pickMode) {
                InfoBanner(
                    tr("Tap the map to set Point B", "اضغط على الخريطة لتحديد النقطة ب"),
                    color = PointRed,
                    modifier = Modifier.align(Alignment.TopCenter).padding(12.dp)
                )
            }
            Column(
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                horizontalAlignment = Alignment.End
            ) {
                val tight = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                FilledTonalButton(
                    onClick = {
                        followed = true
                        position?.let { camera = camera.withCenter(it.lat, it.lon) }
                    },
                    contentPadding = tight
                ) { Text(tr("Recenter", "توسيط"), style = MaterialTheme.typography.labelMedium) }
                Spacer(Modifier.height(4.dp))
                FilledTonalButton(onClick = { camera = camera.zoomed(1.6) }, contentPadding = tight) {
                    Text("+", style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.height(4.dp))
                FilledTonalButton(onClick = { camera = camera.zoomed(1 / 1.6) }, contentPadding = tight) {
                    Text("−", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (navState.active) {
            NavigationPanel(
                navState = navState,
                onPause = onPauseNavigation,
                onResume = onResumeNavigation,
                onStop = { showStopConfirm = true }
            )
        } else {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
                // The card gives way before the map does: the buttons stay reachable by scrolling
                // inside the card, and the map keeps a usable height on a short screen.
                Column(
                    modifier = Modifier
                        .padding(10.dp)
                        .heightIn(max = 190.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (route != null && !route.ok) {
                        InfoBanner(routeProblem(route), color = PointRed)
                        Spacer(Modifier.height(6.dp))
                    }
                    // a route that had to start or end away from the chosen point says so
                    val snapText = route?.let { snapNotice(it) }
                    if (snapText != null) {
                        InfoBanner(snapText, color = PointAmber)
                        Spacer(Modifier.height(6.dp))
                    }
                    val positionNotice = locationState.notice
                    if (positionNotice != null) {
                        InfoBanner(locationNoticeText(positionNotice), color = PointAmber)
                        Spacer(Modifier.height(6.dp))
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(onClick = { showPointBPicker = true }) {
                            Icon(Icons.Filled.LocationOn, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr("Set Point B", "تحديد النقطة ب"))
                        }
                        OutlinedButton(onClick = onSavePointA) {
                            Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr("Save Point A", "حفظ النقطة أ"))
                        }
                        Button(
                            onClick = onStartNavigation,
                            enabled = pointB != null && position != null,
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = PointGreen)
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(18.dp))
                            Text(tr("Navigate", "ابدأ التوجيه"))
                        }
                        OutlinedButton(onClick = { showMore = !showMore }) {
                            Text(if (showMore) tr("Fewer", "أقل") else tr("More", "المزيد"))
                        }
                        if (showMore) {
                            OutlinedButton(onClick = onOpenPrecision) {
                                Text(tr("Precision", "دقة التسجيل"))
                            }
                            OutlinedButton(onClick = onOpenCompare) {
                                Text(tr("Compare", "مقارنة"))
                            }
                            if (locationState.frozen) {
                                OutlinedButton(onClick = onUnfreezeA) { Text(tr("Unfreeze A", "تحرير أ")) }
                            } else {
                                OutlinedButton(onClick = onFreezeA) { Text(tr("Freeze A", "تثبيت أ")) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPointBPicker) {
        PointBPickerDialog(
            places = places,
            position = position,
            onDismiss = { showPointBPicker = false },
            onPickMap = {
                showPointBPicker = false
                pickMode = true
            },
            onPickPlace = {
                onSetPointBFromPlace(it)
                showPointBPicker = false
            },
            onPickCoords = {
                showPointBPicker = false
                showCoordDialog = true
            },
            onClear = {
                onClearPointB()
                showPointBPicker = false
            }
        )
    }

    if (showCoordDialog) {
        TextEntryDialog(
            title = tr("Enter Point B coordinates", "أدخل إحداثيات النقطة ب"),
            label = tr("latitude, longitude", "خط العرض، خط الطول"),
            initial = pointB?.let { ltr("${Geo.formatCoord(it.lat)}, ${Geo.formatCoord(it.lon)}") } ?: "",
            onConfirm = { text ->
                val parts = text.split(",").map { it.trim() }
                val lat = parts.getOrNull(0)?.toDoubleOrNull()
                val lon = parts.getOrNull(1)?.toDoubleOrNull()
                if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                    onSetPointBFromCoords(lat, lon)
                }
                showCoordDialog = false
            },
            onDismiss = { showCoordDialog = false }
        )
    }

    if (showStopConfirm) {
        ConfirmDialog(
            title = tr("Stop navigation?", "إيقاف التوجيه؟"),
            text = tr(
                "The walk will be saved to your history.",
                "سيتم حفظ المشوار في السجل."
            ),
            confirmLabel = tr("Stop", "إيقاف"),
            onConfirm = {
                onStopNavigation()
                showStopConfirm = false
            },
            onDismiss = { showStopConfirm = false }
        )
    }
}

@Composable
private fun DistancePill(label: String, value: String, color: Color) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
            Text(value, style = MaterialTheme.typography.titleMedium, color = color)
        }
    }
}

@Composable
private fun NavigationPanel(
    navState: NavigationState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (navState.arrived) {
                InfoBanner(
                    tr("You have arrived at Point B", "وصلت إلى النقطة ب"),
                    color = PointGreen
                )
                Spacer(Modifier.height(6.dp))
            } else if (navState.offRoute) {
                InfoBanner(
                    tr("You are off the route, recalculating", "أنت بعيد عن المسار، جاري إعادة الحساب"),
                    color = PointRed
                )
                Spacer(Modifier.height(6.dp))
            }
            KeyValueRow(tr("Remaining", "المتبقي"), distanceText(navState.remainingM))
            KeyValueRow(tr("Walked", "المشي"), distanceText(navState.walkedM))
            KeyValueRow(
                tr("Arrival in", "الوصول بعد"),
                when {
                    navState.etaSeconds > 0 -> Geo.formatDuration(navState.etaSeconds)
                    navState.averageSpeedMps > 0.3 || navState.currentSpeedMps > 0.3 ->
                        tr("under a minute", "أقل من دقيقة")
                    else -> tr("standing still, no estimate yet", "متوقف الآن، لا يوجد تقدير بعد")
                }
            )
            KeyValueRow(
                tr("Speed", "السرعة"),
                speedText(navState.currentSpeedMps)
            )
            KeyValueRow(
                tr("Accuracy", "الدقة"),
                accuracyText(navState.accuracyM),
                valueColor = if ((navState.accuracyM ?: 999f) > 20f) PointRed else null
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (navState.paused) {
                    Button(onClick = onResume) { Text(tr("Resume", "استئناف")) }
                } else {
                    OutlinedButton(onClick = onPause) { Text(tr("Pause", "إيقاف مؤقت")) }
                }
                OutlinedButton(onClick = onStop) {
                    Text(tr("Stop", "إنهاء"), color = PointRed)
                }
            }
        }
    }
}

@Composable
private fun PointBPickerDialog(
    places: List<SavedLocation>,
    position: LivePosition?,
    onDismiss: () -> Unit,
    onPickMap: () -> Unit,
    onPickPlace: (SavedLocation) -> Unit,
    onPickCoords: () -> Unit,
    onClear: () -> Unit
) {
    val sorted = remember(places, position) {
        if (position == null) places
        else places.sortedBy { Geo.distanceMeters(position.lat, position.lon, it.lat, it.lon) }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Choose Point B", "اختر النقطة ب")) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onPickMap, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Pick a point on the map", "اختيار نقطة من الخريطة"))
                }
                TextButton(onClick = onPickCoords, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Enter latitude and longitude", "إدخال خط العرض والطول"))
                }
                if (places.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(tr("Saved places", "الأماكن المحفوظة"), style = MaterialTheme.typography.labelLarge)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .horizontalScroll(rememberScrollState())
                    ) {
                        Column {
                            sorted.take(40).forEach { place ->
                                TextButton(
                                    onClick = { onPickPlace(place) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text(place.name, style = MaterialTheme.typography.bodyLarge)
                                        if (position != null) {
                                            Text(
                                                distanceText(
                                                    Geo.distanceMeters(position.lat, position.lon, place.lat, place.lon)
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("Close", "إغلاق")) }
        },
        dismissButton = {
            TextButton(onClick = onClear) {
                Text(tr("Clear Point B", "إزالة النقطة ب"), color = PointRed)
            }
        }
    )
}


/** How far a point had to move to reach a walkable path, said in the language on screen. */
@Composable
private fun snapNotice(route: RouteResult): String? {
    val parts = buildList {
        if (route.startSnapDistanceM > 20.0) {
            val d = ltr("${route.startSnapDistanceM.toInt()}")
            add(
                tr(
                    "Point A is ${route.startSnapDistanceM.toInt()} m from the nearest walkable path. The route starts there.",
                    "النقطة أ على بُعد $d م من أقرب ممر للمشي، والمسار يبدأ من هناك."
                )
            )
        }
        if (route.endSnapDistanceM > 20.0) {
            val d = ltr("${route.endSnapDistanceM.toInt()}")
            add(
                tr(
                    "Point B is ${route.endSnapDistanceM.toInt()} m from the nearest walkable path. The route ends there.",
                    "النقطة ب على بُعد $d م من أقرب ممر للمشي، والمسار ينتهي هناك."
                )
            )
        }
    }
    return if (parts.isEmpty()) null else parts.joinToString(" ")
}

/** Why there is no route, in the language on screen. */
@Composable
private fun routeProblem(route: RouteResult): String {
    val limit = ltr("${route.snapLimitM.toInt()}")
    return when (route.error) {
        RouteError.SAME_POINT -> tr(
            "Point A and Point B are the same place",
            "النقطة أ والنقطة ب في المكان نفسه"
        )
        RouteError.NO_MAP_DATA -> tr(
            "No pedestrian network is loaded for this area",
            "لا توجد شبكة مشي محمّلة لهذه المنطقة"
        )
        RouteError.START_NOT_ON_NETWORK -> tr(
            "Point A is not within ${route.snapLimitM.toInt()} m of a walkable path in the installed map data",
            "النقطة أ أبعد من $limit م عن أي ممر مشي في بيانات الخريطة المثبتة"
        )
        RouteError.END_NOT_ON_NETWORK -> tr(
            "Point B is not within ${route.snapLimitM.toInt()} m of a walkable path in the installed map data",
            "النقطة ب أبعد من $limit م عن أي ممر مشي في بيانات الخريطة المثبتة"
        )
        RouteError.COMPOUND_NETWORK_NOT_CONNECTED -> tr(
            "No walking connection found between these points. Your compound network is not joined to the street network. Draw a connection path from your compound point to the street and try again.",
            "لا يوجد اتصال مشي بين هاتين النقطتين. شبكة المجمع غير موصولة بشبكة الشوارع. ارسم مسار ربط من نقطة المجمع إلى الشارع ثم حاول مرة أخرى."
        )
        RouteError.DISCONNECTED -> tr(
            "The walkable network has no continuous path between these points.",
            "شبكة المشي ليس فيها مسار متصل بين هاتين النقطتين."
        )
        null -> tr("No route available", "لا يوجد مسار")
    }
}

/** Why the position is not what it should be, in the language on screen. */
@Composable
private fun locationNoticeText(notice: LocationNotice): String = when (notice) {
    LocationNotice.PERMISSION_MISSING -> tr(
        "Location permission was not granted, so Point A cannot update",
        "لم يُمنح إذن الموقع، لذلك لن تتحدث النقطة أ"
    )
    LocationNotice.FUSED_FALLBACK -> tr(
        "The fused location provider is unavailable, using the device GPS",
        "مزوّد الموقع المدمج غير متاح، ويُستخدم GPS الجهاز"
    )
    LocationNotice.NO_PROVIDER -> tr(
        "This device reports no GPS provider",
        "هذا الجهاز لا يوفّر مزوّد GPS"
    )
    LocationNotice.GPS_OFF -> tr(
        "GPS is switched off in system settings",
        "خدمة الموقع مغلقة من إعدادات النظام"
    )
    LocationNotice.LISTENER_FAILED -> tr(
        "Could not start the device GPS listener",
        "تعذر تشغيل مستقبل GPS في الجهاز"
    )
    LocationNotice.GPS_JUMP_IGNORED -> tr(
        "Ignored an implausible GPS jump",
        "تم تجاهل قفزة غير معقولة في الموقع"
    )
    LocationNotice.MOCK_LOCATION -> tr(
        "Simulated location detected: this is not real GPS",
        "تم رصد موقع محاكى: هذا ليس GPS حقيقياً"
    )
}
