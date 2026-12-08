package com.pointtracker.egypt.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.db.LocationCategory
import com.pointtracker.egypt.ui.categoryLabel
import com.pointtracker.egypt.data.db.LocationPhoto
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.repo.LocationWithDistance
import com.pointtracker.egypt.ui.components.ConfirmDialog
import com.pointtracker.egypt.ui.components.EmptyState
import com.pointtracker.egypt.ui.components.KeyValueRow
import com.pointtracker.egypt.ui.components.SectionCard
import com.pointtracker.egypt.ui.theme.PointBlue
import com.pointtracker.egypt.ui.theme.PointRed
import com.pointtracker.egypt.ui.distanceText
import com.pointtracker.egypt.ui.accuracyText
import com.pointtracker.egypt.ui.tr
import androidx.compose.material3.ExperimentalMaterial3Api
import java.io.File
import java.util.UUID

enum class PlaceSort { NAME, CREATED, DISTANCE }

@Composable
fun SavedPlacesScreen(
    places: List<LocationWithDistance>,
    categories: List<LocationCategory>,
    onOpenPlace: (SavedLocation) -> Unit,
    onAddPlace: () -> Unit,
    onSetAsPointB: (SavedLocation) -> Unit,
    onDelete: (SavedLocation) -> Unit,
    hasGps: Boolean
) {
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(PlaceSort.DISTANCE) }
    var categoryFilter by remember { mutableStateOf<String?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<SavedLocation?>(null) }

    val filtered = remember(places, query, sort, categoryFilter) {
        val base = places.filter { entry ->
            (query.isBlank() || entry.location.name.contains(query, ignoreCase = true) ||
                entry.location.notes.contains(query, ignoreCase = true) ||
                entry.location.tags.contains(query, ignoreCase = true) ||
                entry.location.description.contains(query, ignoreCase = true) ||
                (entry.location.buildingLabel ?: "").contains(query, ignoreCase = true) ||
                (entry.location.zoneLabel ?: "").contains(query, ignoreCase = true)) &&
                (categoryFilter == null || entry.location.categoryId == categoryFilter)
        }
        when (sort) {
            PlaceSort.NAME -> base.sortedBy { it.location.name.lowercase() }
            PlaceSort.CREATED -> base.sortedByDescending { it.location.createdAt }
            PlaceSort.DISTANCE -> base.sortedBy { it.distanceM ?: Double.MAX_VALUE }
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = onAddPlace, containerColor = PointBlue) {
                Icon(Icons.Filled.Add, contentDescription = tr("Add place", "إضافة مكان"), tint = Color.White)
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(tr("Search name, notes, tags, zone", "بحث بالاسم أو الملاحظات أو الوسوم")) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                singleLine = true
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    AssistChip(
                        onClick = { showSortMenu = true },
                        label = {
                            Text(
                                when (sort) {
                                    PlaceSort.NAME -> tr("Sort: name", "ترتيب: الاسم")
                                    PlaceSort.CREATED -> tr("Sort: newest", "ترتيب: الأحدث")
                                    PlaceSort.DISTANCE -> tr("Sort: nearest", "ترتيب: الأقرب")
                                }
                            )
                        }
                    )
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(tr("Name", "الاسم")) },
                            onClick = { sort = PlaceSort.NAME; showSortMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text(tr("Newest first", "الأحدث أولاً")) },
                            onClick = { sort = PlaceSort.CREATED; showSortMenu = false }
                        )
                        DropdownMenuItem(
                            text = { Text(tr("Nearest to Point A", "الأقرب إلى النقطة أ")) },
                            onClick = { sort = PlaceSort.DISTANCE; showSortMenu = false }
                        )
                    }
                }
                AssistChip(
                    onClick = { categoryFilter = null },
                    label = { Text(tr("All", "الكل")) },
                    enabled = categoryFilter != null
                )
                categories.take(6).forEach { category ->
                    AssistChip(
                        onClick = { categoryFilter = if (categoryFilter == category.id) null else category.id },
                        label = { Text(categoryLabel(category), maxLines = 1, softWrap = false) }
                    )
                }
            }
            if (filtered.isEmpty()) {
                EmptyState(
                    tr("No saved places yet", "لا توجد أماكن محفوظة بعد"),
                    tr(
                        "Stand at a place, then tap Save Point A. Nothing is merged or hidden, however close two places are.",
                        "قف في المكان ثم اضغط حفظ النقطة أ. لا يتم دمج أو إخفاء أي مكان مهما كان قريباً."
                    )
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered, key = { it.location.id }) { entry ->
                        PlaceRow(
                            entry = entry,
                            categoryName = categories.firstOrNull { it.id == entry.location.categoryId }?.let { categoryLabel(it) },
                            onClick = { onOpenPlace(entry.location) },
                            onSetB = { onSetAsPointB(entry.location) },
                            onDelete = { pendingDelete = entry.location }
                        )
                    }
                    item { Spacer(Modifier.height(80.dp)) }
                }
            }
        }
    }

    pendingDelete?.let { place ->
        ConfirmDialog(
            title = tr("Delete this place?", "حذف هذا المكان؟"),
            text = tr(
                "“${place.name}” will be removed. This cannot be undone.",
                "سيتم حذف «${place.name}». لا يمكن التراجع."
            ),
            onConfirm = {
                onDelete(place)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun PlaceRow(
    entry: LocationWithDistance,
    categoryName: String?,
    onClick: () -> Unit,
    onSetB: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .background(Color(entry.location.colorArgb), CircleShape)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.location.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    Geo.formatLatLon(entry.location.lat, entry.location.lon),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val subtitle = buildList {
                    if (categoryName != null) add(categoryName)
                    entry.location.buildingLabel?.let { add(it) }
                    entry.location.zoneLabel?.let { add(it) }
                    entry.location.floorLabel?.let { add(tr("Floor $it", "دور $it")) }
                }.joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    entry.distanceM?.let { distanceText(it) } ?: "--",
                    style = MaterialTheme.typography.titleMedium,
                    color = PointBlue
                )
                Row {
                    TextButton(onClick = onSetB) { Text(tr("Set B", "وجهة")) }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = tr("Delete", "حذف"), tint = PointRed)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceEditScreen(
    place: SavedLocation?,
    currentLat: Double?,
    currentLon: Double?,
    currentAccuracy: Float?,
    currentAltitude: Double?,
    categories: List<LocationCategory>,
    photos: List<LocationPhoto>,
    compoundId: String? = null,
    onBack: () -> Unit,
    onSave: (SavedLocation) -> Unit,
    onDelete: ((SavedLocation) -> Unit)?,
    onAddPhoto: (String) -> Unit,
    onDeletePhoto: (LocationPhoto) -> Unit
) {
    val context = LocalContext.current
    val isNew = place == null
    var name by remember { mutableStateOf(place?.name ?: "") }
    var description by remember { mutableStateOf(place?.description ?: "") }
    var notes by remember { mutableStateOf(place?.notes ?: "") }
    var tags by remember { mutableStateOf(place?.tags ?: "") }
    var floor by remember { mutableStateOf(place?.floorLabel ?: "") }
    var building by remember { mutableStateOf(place?.buildingLabel ?: "") }
    var zone by remember { mutableStateOf(place?.zoneLabel ?: "") }
    var entrance by remember { mutableStateOf(place?.entranceLabel ?: "") }
    var latText by remember { mutableStateOf(place?.lat?.let { Geo.formatCoord(it) } ?: currentLat?.let { Geo.formatCoord(it) } ?: "") }
    var lonText by remember { mutableStateOf(place?.lon?.let { Geo.formatCoord(it) } ?: currentLon?.let { Geo.formatCoord(it) } ?: "") }
    var categoryId by remember { mutableStateOf(place?.categoryId) }
    var colorArgb by remember { mutableStateOf(place?.colorArgb ?: 0xFF1E88E5.toInt()) }
    var showDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val photoCopyError = tr("Could not copy the photo", "تعذر نسخ الصورة")

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            try {
                val dir = File(context.filesDir, "photos").apply { mkdirs() }
                val target = File(dir, "${UUID.randomUUID()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                onAddPhoto(target.absolutePath)
            } catch (_: Throwable) {
                error = photoCopyError
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) tr("New saved place", "مكان محفوظ جديد") else tr("Edit place", "تعديل المكان")) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = tr("Back", "رجوع"))
                    }
                },
                actions = {
                    TextButton(onClick = {
                        val lat = latText.toDoubleOrNull()
                        val lon = lonText.toDoubleOrNull()
                        if (name.isBlank()) {
                            error = "Give the place a name"
                        } else if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                            error = "Latitude and longitude must be valid numbers"
                        } else {
                            val now = System.currentTimeMillis()
                            onSave(
                                SavedLocation(
                                    id = place?.id ?: UUID.randomUUID().toString(),
                                    name = name.trim(),
                                    description = description.trim(),
                                    categoryId = categoryId,
                                    tags = tags.trim(),
                                    notes = notes.trim(),
                                    colorArgb = colorArgb,
                                    iconKey = place?.iconKey ?: "pin",
                                    photoPath = photos.firstOrNull()?.filePath ?: place?.photoPath,
                                    floorLabel = floor.ifBlank { null },
                                    buildingLabel = building.ifBlank { null },
                                    zoneLabel = zone.ifBlank { null },
                                    entranceLabel = entrance.ifBlank { null },
                                    altitudeM = place?.altitudeM ?: currentAltitude,
                                    lat = lat,
                                    lon = lon,
                                    recordedAccuracyM = place?.recordedAccuracyM ?: currentAccuracy,
                                    compoundId = place?.compoundId ?: compoundId,
                                    createdAt = place?.createdAt ?: now,
                                    updatedAt = now,
                                    isPointB = place?.isPointB ?: false,
                                    sortOrder = place?.sortOrder ?: 0
                                )
                            )
                        }
                    }) { Text(tr("Save", "حفظ")) }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
        ) {
            if (error != null) {
                Text(error!!, color = PointRed, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(tr("Name", "الاسم")) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text(tr("Description", "الوصف")) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text(tr("Category", "التصنيف"), style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column {
                    categories.take(5).forEach { category ->
                        AssistChip(
                            onClick = { categoryId = category.id },
                            label = {
                                Text(
                                    (if (categoryId == category.id) "✓ " else "") + category.name
                                )
                            }
                        )
                    }
                }
                Column {
                    categories.drop(5).forEach { category ->
                        AssistChip(
                            onClick = { categoryId = category.id },
                            label = {
                                Text(
                                    (if (categoryId == category.id) "✓ " else "") + category.name
                                )
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(tr("Colour", "اللون"), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    0xFF1E88E5, 0xFFD32F2F, 0xFF2E7D32, 0xFF6A1B9A, 0xFFEF6C00, 0xFF00897B, 0xFF546E7A
                ).forEach { color ->
                    Box(
                        modifier = Modifier
                            .size(if (colorArgb == color.toInt()) 30.dp else 24.dp)
                            .background(Color(color.toInt()), CircleShape)
                            .clickable { colorArgb = color.toInt() }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = latText,
                onValueChange = { latText = it },
                label = { Text(tr("Latitude (7 decimals kept exactly)", "خط العرض (7 أرقام عشرية كما هي)")) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = lonText,
                onValueChange = { lonText = it },
                label = { Text(tr("Longitude (7 decimals kept exactly)", "خط الطول (7 أرقام عشرية كما هي)")) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (currentAccuracy != null && isNew) {
                Text(
                    tr("Recorded accuracy: ", "دقة التسجيل: ") + accuracyText(currentAccuracy),
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = building,
                    onValueChange = { building = it },
                    label = { Text(tr("Building", "المبنى")) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = floor,
                    onValueChange = { floor = it },
                    label = { Text(tr("Floor", "الدور")) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = zone,
                    onValueChange = { zone = it },
                    label = { Text(tr("Zone", "المنطقة")) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = entrance,
                    onValueChange = { entrance = it },
                    label = { Text(tr("Entrance", "المدخل")) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = tags,
                onValueChange = { tags = it },
                label = { Text(tr("Tags (comma separated)", "وسوم مفصولة بفاصلة")) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(tr("Notes", "ملاحظات")) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            SectionCard(title = tr("Photos", "الصور")) {
                if (photos.isEmpty()) {
                    Text(
                        tr("No photos attached", "لا توجد صور"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    photos.forEach { photo ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                File(photo.filePath).name,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            IconButton(onClick = { onDeletePhoto(photo) }) {
                                Icon(Icons.Filled.Delete, contentDescription = tr("Remove", "إزالة"), tint = PointRed)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Button(onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text(tr("Add photo", "إضافة صورة")) }
            }
            Spacer(Modifier.height(12.dp))
            if (place != null && onDelete != null) {
                Button(
                    onClick = { showDelete = true },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = PointRed)
                ) { Text(tr("Delete this place", "حذف هذا المكان")) }
            }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (showDelete && place != null && onDelete != null) {
        ConfirmDialog(
            title = tr("Delete this place?", "حذف هذا المكان؟"),
            text = tr("This cannot be undone.", "لا يمكن التراجع عن هذا الإجراء."),
            onConfirm = {
                showDelete = false
                onDelete(place)
            },
            onDismiss = { showDelete = false }
        )
    }
}
