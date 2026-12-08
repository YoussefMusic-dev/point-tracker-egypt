package com.pointtracker.egypt.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.db.RouteSegment
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.WalkingHistory
import com.pointtracker.egypt.data.db.WalkingRoute
import com.pointtracker.egypt.data.map.MapDataStore
import com.pointtracker.egypt.ui.components.ConfirmDialog
import com.pointtracker.egypt.ui.components.EmptyState
import com.pointtracker.egypt.ui.components.InfoBanner
import com.pointtracker.egypt.ui.components.KeyValueRow
import com.pointtracker.egypt.ui.components.MapCamera
import com.pointtracker.egypt.ui.components.OfflineMapView
import com.pointtracker.egypt.ui.components.SectionCard
import com.pointtracker.egypt.ui.components.TextEntryDialog
import com.pointtracker.egypt.ui.theme.PointBlue
import com.pointtracker.egypt.ui.theme.PointRed
import com.pointtracker.egypt.ui.distanceText
import com.pointtracker.egypt.ui.tr

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutesScreen(
    routes: List<WalkingRoute>,
    segmentsByRoute: Map<String, List<RouteSegment>>,
    places: List<SavedLocation>,
    walkingSpeedMps: Double,
    onCreateRoute: (String, List<RouteSegment>) -> Unit,
    onDeleteRoute: (WalkingRoute) -> Unit,
    onNavigateTo: (SavedLocation) -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<WalkingRoute?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { Text(tr("Saved routes", "المسارات المحفوظة")) }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }, containerColor = PointBlue) {
                Icon(Icons.Filled.Add, contentDescription = tr("New route", "مسار جديد"), tint = Color.White)
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
            if (routes.isEmpty()) {
                EmptyState(
                    tr("No saved routes", "لا توجد مسارات محفوظة"),
                    tr(
                        "A route is an ordered list of stops. Save the ones you walk often, like Gate, Building A, Clubhouse.",
                        "المسار قائمة مرتبة من المحطات. احفظ المسارات التي تمشيها كثيراً."
                    )
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(routes, key = { it.id }) { route ->
                        val segments = segmentsByRoute[route.id] ?: emptyList()
                        val total = segments.sumOf { segment ->
                            segment.manualDistanceM
                                ?: Geo.distanceMeters(segment.fromLat, segment.fromLon, segment.toLat, segment.toLon)
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(route.name, style = MaterialTheme.typography.titleMedium)
                                    IconButton(onClick = { pendingDelete = route }) {
                                        Icon(Icons.Filled.Delete, contentDescription = tr("Delete", "حذف"), tint = PointRed)
                                    }
                                }
                                Text(
                                    tr("${segments.size} stops", "${segments.size} محطة"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                KeyValueRow(tr("Total distance", "المسافة الكلية"), distanceText(total))
                                KeyValueRow(
                                    tr("Estimated time", "الوقت المتوقع"),
                                    Geo.formatDuration((total / walkingSpeedMps.coerceAtLeast(0.3)).toLong())
                                )
                                if (segments.isNotEmpty()) {
                                    val last = segments.last()
                                    val destination = places.firstOrNull { it.id == last.toLocationId }
                                    if (destination != null) {
                                        Button(onClick = { onNavigateTo(destination) }) {
                                            Text(tr("Navigate to last stop", "التوجه إلى آخر محطة"))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        RouteBuilderDialog(
            places = places,
            onDismiss = { showCreate = false },
            onCreate = { name, stops ->
                onCreateRoute(name, stops)
                showCreate = false
            }
        )
    }

    pendingDelete?.let { route ->
        ConfirmDialog(
            title = tr("Delete this route?", "حذف هذا المسار؟"),
            text = tr("“${route.name}” will be removed.", "سيتم حذف «${route.name}»."),
            onConfirm = {
                onDeleteRoute(route)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun RouteBuilderDialog(
    places: List<SavedLocation>,
    onDismiss: () -> Unit,
    onCreate: (String, List<RouteSegment>) -> Unit
) {
    var name by remember { mutableStateOf("") }
    val selected = remember { mutableListOf<SavedLocation>() }
    var refresh by remember { mutableStateOf(0) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("New route", "مسار جديد")) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                androidx.compose.material3.OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr("Route name", "اسم المسار")) },
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                Text(tr("Tap places in walking order", "اضغط الأماكن بترتيب المشي"), style = MaterialTheme.typography.labelLarge)
                Text(
                    selected.joinToString(" → ") { it.name }.ifBlank { tr("nothing selected", "لم يتم اختيار شيء") },
                    style = MaterialTheme.typography.bodyMedium,
                    color = PointBlue
                )
                Spacer(Modifier.height(6.dp))
                Column(modifier = Modifier.height(240.dp).verticalScroll(rememberScrollState())) {
                    places.forEach { place ->
                        TextButton(
                            onClick = {
                                selected.add(place)
                                refresh++
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(place.name) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.size >= 2 && name.isNotBlank(),
                onClick = {
                    val stops = selected.mapIndexed { index, place ->
                        val next = selected.getOrNull(index + 1) ?: place
                        RouteSegment(
                            id = java.util.UUID.randomUUID().toString(),
                            routeId = "",
                            orderIndex = index,
                            fromLocationId = place.id,
                            fromLat = place.lat,
                            fromLon = place.lon,
                            toLocationId = next.id,
                            toLat = next.lat,
                            toLon = next.lon,
                            label = next.name
                        )
                    }
                    onCreate(name, stops)
                }
            ) { Text(tr("Create", "إنشاء")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "إلغاء")) } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    history: List<WalkingHistory>,
    mapData: MapDataStore,
    onDelete: (WalkingHistory) -> Unit
) {
    var open by remember { mutableStateOf<WalkingHistory?>(null) }
    var pendingDelete by remember { mutableStateOf<WalkingHistory?>(null) }

    if (open != null) {
        val record = open!!
        val track = remember(record.id) {
            record.trackJson.split(";").mapNotNull { entry ->
                val parts = entry.split(",")
                if (parts.size >= 2) {
                    val lat = parts[0].toDoubleOrNull()
                    val lon = parts[1].toDoubleOrNull()
                    if (lat != null && lon != null) Pair(lat, lon) else null
                } else null
            }
        }
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(tr("Walk details", "تفاصيل المشوار")) },
                    navigationIcon = {
                        IconButton(onClick = { open = null }) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = tr("Back", "رجوع"))
                        }
                    }
                )
            }
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                OfflineMapView(
                    mapData = mapData,
                    camera = MapCamera(
                        lat = track.firstOrNull()?.first ?: record.startLat,
                        lon = track.firstOrNull()?.second ?: record.startLon,
                        metersPerPixel = 1.5
                    ),
                    onCameraChange = {},
                    pointA = null,
                    pointB = null,
                    route = null,
                    savedPlaces = emptyList(),
                    userPaths = emptyList(),
                    track = track,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
                Column(modifier = Modifier.padding(12.dp)) {
                    KeyValueRow(tr("Destination", "الوجهة"), record.destinationName.ifBlank { "--" })
                    KeyValueRow(tr("Walked", "المسافة"), distanceText(record.distanceM))
                    KeyValueRow(tr("Duration", "المدة"), Geo.formatDuration(record.durationS))
                    KeyValueRow(tr("Average speed", "متوسط السرعة"), String.format(java.util.Locale.US, "%.2f m/s", record.avgSpeedMps))
                    KeyValueRow(tr("Max speed", "أقصى سرعة"), String.format(java.util.Locale.US, "%.2f m/s", record.maxSpeedMps))
                    KeyValueRow(tr("Off-route events", "مرات الخروج عن المسار"), record.deviations.toString())
                    KeyValueRow(tr("Track points", "نقاط المسار"), track.size.toString())
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { pendingDelete = record }) {
                        Text(tr("Delete this walk", "حذف هذا المشوار"), color = PointRed)
                    }
                }
            }
        }
    } else {
        Scaffold(topBar = { TopAppBar(title = { Text(tr("Walking history", "سجل المشاوير")) }) }) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
                if (history.isEmpty()) {
                    EmptyState(
                        tr("No walks recorded yet", "لا توجد مشاوير مسجلة"),
                        tr("Finish a navigation to record a walk.", "أنهِ توجيهاً لتسجيل مشوار.")
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(history, key = { it.id }) { record ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                record.destinationName.ifBlank { tr("Walk", "مشوار") },
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Text(
                                                java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault())
                                                    .format(java.util.Date(record.startedAt)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                distanceText(record.distanceM) + " · " + Geo.formatDuration(record.durationS),
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                        Row {
                                            TextButton(onClick = { open = record }) { Text(tr("Open", "فتح")) }
                                            IconButton(onClick = { pendingDelete = record }) {
                                                Icon(Icons.Filled.Delete, contentDescription = tr("Delete", "حذف"), tint = PointRed)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { record ->
        ConfirmDialog(
            title = tr("Delete this walk?", "حذف هذا المشوار؟"),
            text = tr("The recorded track and statistics will be removed.", "سيتم حذف المسار والإحصاءات."),
            onConfirm = {
                onDelete(record)
                if (open?.id == record.id) open = null
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}
