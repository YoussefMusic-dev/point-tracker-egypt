package com.pointtracker.egypt.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.db.Compound
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.UserCreatedPath
import com.pointtracker.egypt.data.map.MapDataStore
import com.pointtracker.egypt.data.routing.CompoundPathStatus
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
import com.pointtracker.egypt.ui.ltr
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
    statuses: Map<String, CompoundPathStatus>,
    selectedCompoundId: String? = null,
    onSelectCompound: (String?) -> Unit = {},
    onCreateCompound: (String) -> Unit,
    onDeleteCompound: (Compound) -> Unit,
    onAddPlaceInCompound: (Compound) -> Unit,
    onAddPath: (UserCreatedPath) -> Unit,
    onDeletePath: (String) -> Unit
) {
    // which compound is open lives above this screen, so it survives a trip to the place editor
    val open: Compound? = compounds.firstOrNull { it.id == selectedCompoundId }
    var showCreate by remember { mutableStateOf(false) }
    var showAddPath by remember { mutableStateOf(false) }
    var pendingDeleteCompound by remember { mutableStateOf<Compound?>(null) }
    var pendingDeletePath by remember { mutableStateOf<UserCreatedPath?>(null) }
    var detailPath by remember { mutableStateOf<UserCreatedPath?>(null) }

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
                                        TextButton(onClick = { onSelectCompound(compound.id) }) { Text(tr("Open", "فتح")) }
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
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(compound.name) },
                    navigationIcon = {
                        IconButton(onClick = { onSelectCompound(null) }) {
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
                    Text(
                        if (compoundPlaces.isEmpty()) {
                            tr(
                                "No points in this compound yet. Save Point A here at each corner.",
                                "لا توجد نقاط في هذا المجمع بعد. احفظ النقطة أ هنا عند كل ركن."
                            )
                        } else {
                            tr(
                                "${compoundPlaces.size} points: " + compoundPlaces.joinToString(", ") { it.name },
                                "${compoundPlaces.size} نقاط: " + compoundPlaces.joinToString("، ") { it.name }
                            )
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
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
                    if (compoundPaths.isNotEmpty() &&
                        compoundPaths.none { statuses[it.id]?.joined == true }
                    ) {
                        Spacer(Modifier.height(8.dp))
                        InfoBanner(
                            tr(
                                "This compound is not joined to the street network yet, so a walk between here and the street goes around it. Draw a path from a compound point to a point on the street and switch on \"Connection to the street network\".",
                                "هذا المجمع غير موصول بشبكة الشوارع بعد، لذلك المشي بينه وبين الشارع يدور حوله. ارسم مساراً من نقطة في المجمع إلى نقطة على الشارع وشغّل \"وصلة بشبكة الشوارع\"."
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    compoundPaths.forEach { path ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { detailPath = path }
                        ) {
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
                                        if (path.isStreetConnector) add(tr("street connection", "وصلة بالشوارع"))
                                    }.joinToString(" · ")
                                    Text(flags, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (path.isStreetConnector) {
                                        Text(
                                            connectionLine(statuses[path.id]),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (statuses[path.id]?.joined == true) PointPurple else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(onClick = { pendingDeletePath = path }) {
                                    Icon(Icons.Filled.Delete, contentDescription = tr("Delete", "حذف"), tint = PointRed)
                                }
                            }
                        }
                    }                }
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
                if (open?.id == compound.id) onSelectCompound(null)
                pendingDeleteCompound = null
            },
            onDismiss = { pendingDeleteCompound = null }
        )
    }

    detailPath?.let { path ->
        val status = statuses[path.id]
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { detailPath = null },
            title = { Text(path.name.ifBlank { tr("Compound path", "مسار في المجمع") }) },
            text = {
                Column {
                    KeyValueRow(tr("Length", "الطول"), distanceText(
                        path.manualLengthM
                            ?: Geo.distanceMeters(path.fromLat, path.fromLon, path.toLat, path.toLon)
                    ))
                    KeyValueRow(
                        tr("Direction", "الاتجاه"),
                        if (path.bidirectional) tr("Both ways", "في الاتجاهين") else tr("One way", "اتجاه واحد")
                    )
                    if (path.stairs) KeyValueRow(tr("Stairs", "سلالم"), tr("Yes", "نعم"))
                    if (path.restricted) KeyValueRow(tr("Restricted access", "دخول مقيّد"), tr("Yes", "نعم"))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (path.isStreetConnector) {
                            connectionLine(status)
                        } else {
                            tr(
                                "This path stays inside the compound. It does not reach a street by itself.",
                                "هذا المسار داخل المجمع فقط، ولا يصل إلى الشارع بنفسه."
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { detailPath = null }) { Text(tr("Close", "إغلاق")) }
            }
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
                OutlinedButton(onClick = { fromMenu = true }, modifier = Modifier.testTag("path-from")) {
                    Text(from?.name ?: "--")
                }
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
                OutlinedButton(onClick = { toMenu = true }, modifier = Modifier.testTag("path-to")) {
                    Text(to?.name ?: "--")
                }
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
                modifier = Modifier.testTag("path-confirm"),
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

/** One plain sentence about a compound connection and the street network, in the language on screen. */
@Composable
private fun connectionLine(status: CompoundPathStatus?): String {
    if (status == null) {
        return tr("Checking this connection against the map data", "جارٍ فحص هذا المسار مقابل بيانات الخريطة")
    }
    if (status.noMapData) {
        return tr(
            "No offline street map covers this spot, so this connection cannot be checked against a street network.",
            "لا توجد خريطة شوارع بدون إنترنت تغطي هذا المكان، لذلك لا يمكن فحص هذا المسار مقابل شبكة الشوارع."
        )
    }
    val street = status.streetName?.takeIf { it.isNotBlank() }
    return if (status.joined) {
        val gap = ltr("${(status.gapM ?: 0.0).toInt()}")
        if (street != null) {
            tr(
                "Joined to the street network at $street, $gap m from the compound point.",
                "موصول بشبكة الشوارع عند $street، على بُعد $gap م من نقطة المجمع."
            )
        } else {
            tr(
                "Joined to the street network, $gap m from the compound point.",
                "موصول بشبكة الشوارع، على بُعد $gap م من نقطة المجمع."
            )
        }
    } else {
        val nearest = ltr("${(status.nearestStreetM ?: 0.0).toInt()}")
        tr(
            "Not joined to the street network: the nearest walkable street is $nearest m away. A walk between this compound and the street will go around it until a connection reaches a street.",
            "غير موصول بشبكة الشوارع: أقرب شارع للمشي على بُعد $nearest م. المشي بين هذا المجمع والشارع سيدور حوله حتى يصل مسار إلى شارع."
        )
    }
}
