package com.pointtracker.egypt.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.db.Compound
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.UserCreatedPath
import com.pointtracker.egypt.data.map.MapDataStore
import com.pointtracker.egypt.location.LivePosition
import com.pointtracker.egypt.ui.components.ConfirmDialog
import com.pointtracker.egypt.ui.components.EmptyState
import com.pointtracker.egypt.ui.components.InfoBanner
import com.pointtracker.egypt.ui.components.KeyValueRow
import com.pointtracker.egypt.ui.components.MapCamera
import com.pointtracker.egypt.ui.components.OfflineMapView
import com.pointtracker.egypt.ui.components.SectionCard
import com.pointtracker.egypt.ui.components.TextEntryDialog
import com.pointtracker.egypt.ui.theme.PointBlue
import com.pointtracker.egypt.ui.theme.PointPurple
import com.pointtracker.egypt.ui.theme.PointRed
import com.pointtracker.egypt.ui.distanceText
import com.pointtracker.egypt.ui.tr
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompoundsScreen(
    compounds: List<Compound>,
    places: List<SavedLocation>,
    paths: List<UserCreatedPath>,
    mapData: MapDataStore,
    position: LivePosition?,
    onCreateCompound: (String) -> Unit,
    onDeleteCompound: (Compound) -> Unit,
    onAddPlaceInCompound: (Compound) -> Unit,
    onAddPath: (UserCreatedPath) -> Unit,
    onDeletePath: (String) -> Unit
) {
    var open by remember { mutableStateOf<Compound?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var showAddPath by remember { mutableStateOf(false) }
    var pendingDeleteCompound by remember { mutableStateOf<Compound?>(null) }
    var pendingDeletePath by remember { mutableStateOf<UserCreatedPath?>(null) }

    if (open == null) {
        Scaffold(
            topBar = { TopAppBar(title = { Text(tr("My compounds", "مجمعاتي")) }) },
            floatingActionButton = {
                FloatingActionButton(onClick = { showCreate = true }, containerColor = PointPurple) {
                    Icon(Icons.Filled.Add, contentDescription = tr("New compound", "مجمع جديد"), tint = Color.White)
                }
            }
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
                if (compounds.isEmpty()) {
                    EmptyState(
                        tr("No compounds yet", "لا توجد مجمعات بعد"),
                        tr(
                            "Create one for a compound, mall, resort or building you walk inside, then add its points and the paths between them.",
                            "أنشئ مجمعاً لمكان تتجول فيه، ثم أضف نقاطه والمسارات بينها."
                        )
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(compounds, key = { it.id }) { compound ->
                            val compoundPlaces = places.filter { it.compoundId == compound.id }
                            val compoundPaths = paths.filter { it.compoundId == compound.id }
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
                                            Text(compound.name, style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                tr(
                                                    "${compoundPlaces.size} points · ${compoundPaths.size} paths",
                                                    "${compoundPlaces.size} نقطة · ${compoundPaths.size} مسار"
                                                ),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        TextButton(onClick = { open = compound }) { Text(tr("Open", "فتح")) }
                                        IconButton(onClick = { pendingDeleteCompound = compound }) {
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
    } else {
        val compound = open!!
        val compoundPlaces = places.filter { it.compoundId == compound.id }
        val compoundPaths = paths.filter { it.compoundId == compound.id }
        val center = compoundPlaces.firstOrNull() ?: compoundPlaces.firstOrNull()
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(compound.name) },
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
                        lat = compoundPlaces.firstOrNull()?.lat ?: compound.centerLat,
                        lon = compoundPlaces.firstOrNull()?.lon ?: compound.centerLon,
                        metersPerPixel = 0.7
                    ),
                    onCameraChange = {},
                    pointA = position,
                    pointB = null,
                    route = null,
                    savedPlaces = compoundPlaces,
                    userPaths = compoundPaths,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    emptyMessage = tr(
                        "No offline street map here. Your own compound points and paths are still shown and used for routing.",
                        "لا توجد خريطة شوارع هنا. نقاطك ومساراتك داخل المجمع تظهر وتُستخدم في التوجيه."
                    )
                )
                Column(
                    modifier = Modifier
                        .height(260.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onAddPlaceInCompound(compound) }) {
                            Text(tr("Save Point A here", "احفظ النقطة أ هنا"))
                        }
                        OutlinedButton(onClick = { showAddPath = true }, enabled = compoundPlaces.size >= 2) {
                            Text(tr("Add path", "إضافة مسار"))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    InfoBanner(
                        tr(
                            "Paths you draw are the only way this compound is navigated. Nothing is invented: if two of your points are not joined, the router says so.",
                            "المسارات التي ترسمها هي الطريقة الوحيدة للتوجيه داخل المجمع. لا يتم اختراع أي مسار: إذا لم تكن نقطتان متصلتين سيقول المسار ذلك."
                        ),
                        color = PointPurple
                    )
                    Spacer(Modifier.height(8.dp))
                    compoundPaths.forEach { path ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    (path.name.ifBlank { tr("Path", "مسار") }) +
                                        " · " + distanceText(
                                            path.manualLengthM
                                                ?: Geo.distanceMeters(path.fromLat, path.fromLon, path.toLat, path.toLon)
                                        ),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                val flags = buildList {
                                    if (path.bidirectional) add(tr("two-way", "اتجاهين")) else add(tr("one-way", "اتجاه واحد"))
                                    if (path.stairs) add(tr("stairs", "سلالم"))
                                    if (path.accessible) add(tr("accessible", "مناسب للكراسي المتحركة"))
                                    if (path.restricted) add(tr("restricted", "مقيّد"))
                                    if (path.isStreetConnector) add(tr("street connection", "وصلة بالشارع"))
                                }.joinToString(" · ")
                                Text(flags, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { pendingDeletePath = path }) {
                                Icon(Icons.Filled.Delete, contentDescription = tr("Delete", "حذف"), tint = PointRed)
                            }
                        }
                    }
                }
            }
        }

        if (showAddPath) {
            AddPathDialog(
                places = compoundPlaces,
                onDismiss = { showAddPath = false },
                onCreate = { path ->
                    onAddPath(path.copy(compoundId = compound.id))
                    showAddPath = false
                }
            )
        }
    }

    if (showCreate) {
        TextEntryDialog(
            title = tr("New compound", "مجمع جديد"),
            label = tr("Compound name", "اسم المجمع"),
            onConfirm = { name ->
                if (name.isNotBlank()) onCreateCompound(name)
                showCreate = false
            },
            onDismiss = { showCreate = false }
        )
    }

    pendingDeleteCompound?.let { compound ->
        ConfirmDialog(
            title = tr("Delete this compound?", "حذف هذا المجمع؟"),
            text = tr(
                "The compound and its paths will be removed. Its saved points stay in Saved Places.",
                "سيُحذف المجمع ومساراته. تبقى نقاطه في الأماكن المحفوظة."
            ),
            onConfirm = {
                onDeleteCompound(compound)
                if (open?.id == compound.id) open = null
                pendingDeleteCompound = null
            },
            onDismiss = { pendingDeleteCompound = null }
        )
    }

    pendingDeletePath?.let { path ->
        ConfirmDialog(
            title = tr("Delete this path?", "حذف هذا المسار؟"),
            text = tr("Routing inside the compound will no longer use it.", "لن يستخدم التوجيه هذا المسار بعد الآن."),
            onConfirm = {
                onDeletePath(path.id)
                pendingDeletePath = null
            },
            onDismiss = { pendingDeletePath = null }
        )
    }
}

@Composable
private fun AddPathDialog(
    places: List<SavedLocation>,
    onDismiss: () -> Unit,
    onCreate: (UserCreatedPath) -> Unit
) {
    var from by remember { mutableStateOf(places.firstOrNull()) }
    var to by remember { mutableStateOf(places.getOrNull(1)) }
    var twoWay by remember { mutableStateOf(true) }
    var stairs by remember { mutableStateOf(false) }
    var accessible by remember { mutableStateOf(true) }
    var restricted by remember { mutableStateOf(false) }
    var connector by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }
    var manualLength by remember { mutableStateOf("") }
    var fromMenu by remember { mutableStateOf(false) }
    var toMenu by remember { mutableStateOf(false) }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("New pedestrian path", "مسار مشي جديد")) },
        text = {
            Column(modifier = Modifier.height(420.dp).verticalScroll(rememberScrollState())) {
                Text(tr("From", "من"), style = MaterialTheme.typography.labelLarge)
                OutlinedButton(onClick = { fromMenu = true }) { Text(from?.name ?: "--") }
                androidx.compose.material3.DropdownMenu(expanded = fromMenu, onDismissRequest = { fromMenu = false }) {
                    places.forEach { place ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(place.name) },
                            onClick = { from = place; fromMenu = false }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(tr("To", "إلى"), style = MaterialTheme.typography.labelLarge)
                OutlinedButton(onClick = { toMenu = true }) { Text(to?.name ?: "--") }
                androidx.compose.material3.DropdownMenu(expanded = toMenu, onDismissRequest = { toMenu = false }) {
                    places.forEach { place ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(place.name) },
                            onClick = { to = place; toMenu = false }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                SwitchRow(tr("Walkable both ways", "في الاتجاهين"), twoWay) { twoWay = it }
                SwitchRow(tr("Has stairs", "به سلالم"), stairs) {
                    stairs = it
                    if (it) accessible = false
                }
                SwitchRow(tr("Accessible (ramp or level)", "مناسب للكراسي المتحركة (منحدر)"), accessible) { accessible = it }
                SwitchRow(tr("Restricted access", "دخول مقيّد"), restricted) { restricted = it }
                SwitchRow(tr("Connection to the street network", "وصلة بشبكة الشوارع"), connector) { connector = it }
                OutlinedTextField(
                    value = manualLength,
                    onValueChange = { manualLength = it },
                    label = { Text(tr("Measured length in metres (optional)", "الطول بالمتر (اختياري)")) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(tr("Notes: gate, stairs, obstacle", "ملاحظات: بوابة، سلالم، عائق")) }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = from != null && to != null && from?.id != to?.id,
                onClick = {
                    val a = from!!
                    val b = to!!
                    onCreate(
                        UserCreatedPath(
                            id = UUID.randomUUID().toString(),
                            compoundId = null,
                            name = "${a.name} → ${b.name}",
                            fromLocationId = a.id,
                            fromLat = a.lat,
                            fromLon = a.lon,
                            toLocationId = b.id,
                            toLat = b.lat,
                            toLon = b.lon,
                            bidirectional = twoWay,
                            manualLengthM = manualLength.toDoubleOrNull(),
                            notes = notes,
                            accessible = accessible,
                            restricted = restricted,
                            stairs = stairs,
                            isStreetConnector = connector,
                            createdAt = System.currentTimeMillis()
                        )
                    )
                }
            ) { Text(tr("Add path", "إضافة")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "إلغاء")) } }
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
