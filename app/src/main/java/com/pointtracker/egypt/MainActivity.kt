package com.pointtracker.egypt

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pointtracker.egypt.data.db.Compound
import com.pointtracker.egypt.data.db.LocationPhoto
import com.pointtracker.egypt.data.db.RouteSegment
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.UserCreatedPath
import com.pointtracker.egypt.data.db.UserSettings
import com.pointtracker.egypt.export.ImportExport
import com.pointtracker.egypt.export.ImportNotice
import com.pointtracker.egypt.export.ImportResult
import com.pointtracker.egypt.ui.AppViewModel
import com.pointtracker.egypt.ui.screens.CompareScreen
import com.pointtracker.egypt.ui.screens.CompoundsScreen
import com.pointtracker.egypt.ui.screens.HistoryScreen
import com.pointtracker.egypt.ui.screens.MapScreen
import com.pointtracker.egypt.ui.screens.OfflineMapsScreen
import com.pointtracker.egypt.ui.screens.PlaceEditScreen
import com.pointtracker.egypt.ui.screens.PrecisionScreen
import com.pointtracker.egypt.ui.screens.RoutesScreen
import com.pointtracker.egypt.ui.screens.SavedPlacesScreen
import com.pointtracker.egypt.ui.screens.SettingsScreen
import com.pointtracker.egypt.ui.theme.PointTrackerTheme
import com.pointtracker.egypt.ui.LocalArabic
import com.pointtracker.egypt.ui.ltr
import com.pointtracker.egypt.ui.packageLabel
import com.pointtracker.egypt.ui.tr
import com.pointtracker.egypt.ui.trStatic
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: AppViewModel = viewModel()
            val settings by vm.settings.collectAsState()
            val dark = if (settings.followSystemTheme) isSystemInDarkTheme() else settings.darkTheme
            PointTrackerTheme(darkTheme = dark, arabic = settings.language == "ar") {
                Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    AppRoot(vm)
                }
            }
        }
    }
}

private const val TAB_MAP = 0
private const val TAB_PLACES = 1
private const val TAB_ROUTES = 2
private const val TAB_COMPOUNDS = 3
private const val TAB_HISTORY = 4

private const val SCREEN_NONE = ""
private const val SCREEN_MAPS = "maps"
private const val SCREEN_SETTINGS = "settings"
private const val SCREEN_PRECISION = "precision"
private const val SCREEN_COMPARE = "compare"
private const val SCREEN_PLACE = "place"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(vm: AppViewModel) {
    val isArabic = LocalArabic.current
    val context = LocalContext.current
    val app = PointTrackerApp.from(context)
    val scope = rememberCoroutineScope()

    val settings by vm.settings.collectAsState()
    val places by vm.places.collectAsState()
    val categories by vm.categories.collectAsState()
    val compounds by vm.compounds.collectAsState()
    val routes by vm.routes.collectAsState()
    val history by vm.history.collectAsState()
    val packages by vm.mapPackages.collectAsState()
    val progress by vm.downloadProgress.collectAsState()
    val catalog by vm.catalog.collectAsState()
    val nearby by vm.nearby.collectAsState()
    val locationState by vm.locationState.collectAsState()
    val navState by vm.navState.collectAsState()
    val pointB by vm.pointB.collectAsState()
    val route by vm.route.collectAsState()
    val routing by vm.routing.collectAsState()
    val message by vm.message.collectAsState()
    val precision by vm.precision.collectAsState()
    val mapVersion by vm.mapVersion.collectAsState()
    val compoundPathStatus by vm.compoundPathStatus.collectAsState()

    var tab by rememberSaveable { mutableStateOf(TAB_MAP) }
    var screen by rememberSaveable { mutableStateOf(SCREEN_NONE) }
    var editingPlaceId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingCompoundId by rememberSaveable { mutableStateOf<String?>(null) }
    var openCompoundId by rememberSaveable { mutableStateOf<String?>(null) }

    var visibleMessage by remember { mutableStateOf<String?>(null) }
    val pendingPhotos = remember(editingPlaceId, editingCompoundId) { mutableStateListOf<LocationPhoto>() }

    val allPaths by produceState(initialValue = emptyList<UserCreatedPath>(), compounds, routes) {
        app.repository.paths.observeAll().collect { value = it }
    }
    var gpsFixCount by remember { mutableStateOf(0) }
    LaunchedEffect(places, history) { gpsFixCount = app.repository.gps.count() }
    var segmentsByRoute by remember { mutableStateOf<Map<String, List<RouteSegment>>>(emptyMap()) }
    LaunchedEffect(routes) {
        segmentsByRoute = routes.associate { it.id to app.repository.routes.segments(it.id) }
    }
    // every time the compound network or the installed map data changes, check each street
    // connection against the tiles again, so the sentence on the screen matches the map
    LaunchedEffect(allPaths, mapVersion) { vm.refreshCompoundPathStatus(allPaths) }

    val editPhotos by produceState(initialValue = emptyList<LocationPhoto>(), editingPlaceId) {
        val id = editingPlaceId
        if (id == null) {
            value = emptyList()
        } else {
            app.repository.photos.observeFor(id).collect { value = it }
        }
    }

    // The message is part of the layout, not drawn over it: while it is up the screen below it moves
    // down, so no distance, coordinate, route line, path row or button is ever hidden behind it.
    LaunchedEffect(message) {
        val text = message
        if (text != null) {
            visibleMessage = text
            vm.clearMessage()
            delay(4500)
            visibleMessage = null
        }
    }

    val activity = context as? Activity
    DisposableEffect(settings.keepScreenOn) {
        if (settings.keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val fine = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (!fine) {
            vm.setMessage(trStatic(isArabic, "Location permission was not granted, so Point A cannot update. Enable it in Android settings, then reopen the app.", "لم يُمنح إذن الموقع، لذلك لن تتحدث النقطة أ. فعّل الإذن من إعدادات أندرويد ثم افتح التطبيق مرة أخرى."))
        }
    }
    LaunchedEffect(Unit) {
        val wanted = ArrayList<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            wanted.add(Manifest.permission.ACCESS_FINE_LOCATION)
            wanted.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (wanted.isNotEmpty()) permissionLauncher.launch(wanted.toTypedArray())
    }

    fun importMessage(result: ImportResult): String = when (result.notice) {
        ImportNotice.IMPORTED -> {
            val added = result.placesAdded
            val skipped = result.skipped
            trStatic(
                isArabic,
                "Imported $added place(s)" + if (skipped > 0) ", skipped $skipped" else "",
                "تم استيراد $added مكان محفوظ" + if (skipped > 0) "، وتم تجاهل $skipped" else ""
            )
        }
        ImportNotice.NO_PLACES -> trStatic(
            isArabic,
            "No places found in that file",
            "لا توجد أماكن في هذا الملف"
        )
        ImportNotice.COULD_NOT_READ -> trStatic(
            isArabic,
            "Could not read the chosen file",
            "تعذر قراءة الملف المختار"
        )
        ImportNotice.RESTORED -> trStatic(
            isArabic,
            "Restored ${result.placesAdded} place(s)",
            "تمت استعادة ${result.placesAdded} مكان محفوظ"
        )
        ImportNotice.COULD_NOT_READ_BACKUP -> trStatic(
            isArabic,
            "Could not read the backup file",
            "تعذر قراءة ملف النسخة الاحتياطية"
        )
        ImportNotice.RESTORE_FAILED -> trStatic(
            isArabic,
            "The backup could not be restored",
            "تعذر استعادة النسخة الاحتياطية"
        )
    }

    fun exportMessage(kind: String, result: Result<Int>) {
        result.fold(
            onSuccess = { count -> vm.setMessage(trStatic(isArabic, "Exported $count saved place(s) as $kind", "تم تصدير $count مكان محفوظ بصيغة $kind")) },
            onFailure = { vm.setMessage(trStatic(isArabic, "$kind export failed: the file could not be written", "فشل تصدير $kind: تعذر كتابة الملف")) }
        )
    }

    val exportGpx = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gpx+xml")
    ) { uri: Uri? -> if (uri != null) exportMessage("GPX", ImportExport.exportGpx(context, uri, places)) }

    val exportKml = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.google-earth.kml+xml")
    ) { uri: Uri? -> if (uri != null) exportMessage("KML", ImportExport.exportKml(context, uri, places)) }

    val exportGeoJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/geo+json")
    ) { uri: Uri? -> if (uri != null) exportMessage("GeoJSON", ImportExport.exportGeoJson(context, uri, places)) }

    val exportCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? -> if (uri != null) exportMessage("CSV", ImportExport.exportCsv(context, uri, places)) }

    val backupZip = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                ImportExport.exportBackup(context, uri, app.database).fold(
                    onSuccess = { count -> vm.setMessage(trStatic(isArabic, "Backup written with $count saved place(s)", "تم إنشاء نسخة احتياطية فيها $count مكان محفوظ")) },
                    onFailure = { vm.setMessage(trStatic(isArabic, "Backup failed", "فشل إنشاء النسخة الاحتياطية")) }
                )
            }
        }
    }

    val importFile = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val result = ImportExport.importFile(context, uri, app.database)
                vm.setMessage(importMessage(result))
            }
        }
    }

    val restoreZip = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val result = ImportExport.restoreBackup(context, uri, app.database)
                vm.setMessage(importMessage(result))
            }
        }
    }

    fun openNewPlace(compoundId: String?) {
        editingPlaceId = null
        editingCompoundId = compoundId
        screen = SCREEN_PLACE
    }

    fun openPlace(item: SavedLocation) {
        editingPlaceId = item.id
        editingCompoundId = item.compoundId
        screen = SCREEN_PLACE
    }

    var firstRunPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(settings.onboardingDone, packages.size, catalog.size) {
        if (!settings.onboardingDone && packages.none { it.state == "installed" } && catalog.isNotEmpty()) {
            firstRunPrompt = true
        }
    }

    fun sizeText(bytes: Long): String = ltr(String.format(java.util.Locale.US, "%.1f MB", bytes / 1_000_000.0))

    if (firstRunPrompt) {
        val position = locationState.displayed
        val suggestion = vm.recommendPackage(position?.lat, position?.lon)
        val egypt = vm.egyptPackage()
        val suggestionName = suggestion?.let { packageLabel(it.id, it.name) } ?: ""
        val egyptName = egypt?.let { packageLabel(it.id, it.name) } ?: ""
        AlertDialog(
            onDismissRequest = {
                firstRunPrompt = false
                vm.saveSettings(settings.copy(onboardingDone = true))
            },
            title = { Text(tr("Install a map to start", "حمّل خريطة للبدء")) },
            text = {
                Column {
                    Text(
                        tr(
                            "Point Tracker works with no internet, but the map data has to be on the phone first. Nothing is installed yet.",
                            "التطبيق يعمل بدون إنترنت، لكن بيانات الخريطة يجب أن تكون على الهاتف أولاً. لا توجد بيانات جاهزة بعد."
                        )
                    )
                    Spacer(Modifier.height(10.dp))
                    if (suggestion != null) {
                        Text(
                            tr(
                                "Closest to you: $suggestionName, ${sizeText(suggestion.sizeBytes)}",
                                "الأقرب لك: $suggestionName، ${sizeText(suggestion.sizeBytes)}"
                            )
                        )
                    }
                    if (egypt != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            tr(
                                "Or the whole country: $egyptName, ${sizeText(egypt.sizeBytes)}",
                                "أو البلد كله: $egyptName، ${sizeText(egypt.sizeBytes)}"
                            )
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    suggestion?.let { vm.downloadPackage(it) }
                    firstRunPrompt = false
                    vm.saveSettings(settings.copy(onboardingDone = true))
                }) {
                    Text(if (suggestion != null) tr("Download $suggestionName", "تحميل $suggestionName") else tr("Open offline maps", "الخرائط"))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    firstRunPrompt = false
                    screen = SCREEN_MAPS
                    vm.saveSettings(settings.copy(onboardingDone = true))
                }) {
                    Text(tr("Choose another area", "اختر منطقة أخرى"))
                }
            }
        )
    }

    when (screen) {
        SCREEN_MAPS -> OfflineMapsScreen(
            catalog = catalog,
            installed = packages,
            progress = progress,
            onDownload = { vm.downloadPackage(it) },
            onCancel = { vm.cancelDownload(it) },
            onDelete = { vm.deletePackage(it) },
            onVerify = { vm.verifyPackage(it) },
            onRefresh = { vm.refreshPackages() },
            onBack = { screen = SCREEN_NONE }
        )

        SCREEN_SETTINGS -> SettingsScreen(
            settings = settings,
            placesCount = places.size,
            historyCount = history.size,
            gpsFixCount = gpsFixCount,
            installedPackages = packages.count { it.state == "installed" },
            onSave = { updated: UserSettings -> vm.saveSettings(updated) },
            onExportGpx = { exportGpx.launch("point-tracker-places.gpx") },
            onExportKml = { exportKml.launch("point-tracker-places.kml") },
            onExportGeoJson = { exportGeoJson.launch("point-tracker-places.geojson") },
            onExportCsv = { exportCsv.launch("point-tracker-places.csv") },
            onImport = { importFile.launch(arrayOf("*/*")) },
            onBackup = { backupZip.launch("point-tracker-backup.zip") },
            onRestore = { restoreZip.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
            onDeleteAll = { vm.deleteAllData() },
            onOpenPermissionHelp = {
                vm.setMessage(trStatic(isArabic, "If Point A stays empty: open Android Settings, Apps, Point Tracker Egypt, Permissions, Location, and allow precise location. Then reopen the app.", "لو ظلت النقطة أ فارغة: افتح إعدادات أندرويد، التطبيقات، متتبع النقاط مصر، الأذونات، الموقع، واسمح بالموقع الدقيق. ثم افتح التطبيق مرة أخرى."))
            },
            onBack = { screen = SCREEN_NONE }
        )

        SCREEN_PRECISION -> PrecisionScreen(
            locationState = locationState,
            session = precision,
            onBack = { screen = SCREEN_NONE },
            onStart = { vm.startPrecisionSession() },
            onCancel = { vm.cancelPrecisionSession() },
            onSave = { name: String, lat: Double, lon: Double, accuracy: Float ->
                vm.savePointAAsPlace(
                    name = name,
                    description = "",
                    categoryId = null,
                    tags = "",
                    notes = "Saved from precision recording",
                    colorArgb = 0xFF6A1B9A.toInt(),
                    iconKey = "pin",
                    floor = null,
                    building = null,
                    zone = null,
                    entrance = null,
                    lat = lat,
                    lon = lon,
                    accuracyM = accuracy
                ) { saved ->
                    if (saved != null) {
                        vm.cancelPrecisionSession()
                        screen = SCREEN_NONE
                    }
                }
            }
        )

        SCREEN_COMPARE -> CompareScreen(
            places = places,
            locationState = locationState,
            onBack = { screen = SCREEN_NONE }
        )

        SCREEN_PLACE -> PlaceEditScreen(
            place = editingPlaceId?.let { id -> places.firstOrNull { it.id == id } },
            currentLat = locationState.displayed?.lat,
            currentLon = locationState.displayed?.lon,
            currentAccuracy = locationState.displayed?.accuracyM,
            currentAltitude = locationState.displayed?.altitudeM,
            categories = categories,
            photos = if (editingPlaceId != null) editPhotos else pendingPhotos.toList(),
            compoundId = editingCompoundId,
            onBack = { screen = SCREEN_NONE },
            onSave = { item: SavedLocation ->
                // a corner added to a compound goes back to that compound, so the next corner is one tap away
                val backToCompound = editingCompoundId
                val after = {
                    screen = SCREEN_NONE
                    if (backToCompound != null) {
                        tab = TAB_COMPOUNDS
                        openCompoundId = backToCompound
                    }
                }
                if (editingPlaceId != null) {
                    vm.updatePlace(item) { after() }
                } else {
                    vm.createPlace(item, pendingPhotos.map { it.filePath }) { after() }
                }
            },
            onDelete = if (editingPlaceId != null) {
                { item: SavedLocation -> vm.deletePlace(item) { screen = SCREEN_NONE } }
            } else null,
            onAddPhoto = { path: String ->
                val id = editingPlaceId
                if (id != null) {
                    scope.launch { app.repository.addPhoto(id, path) }
                } else {
                    pendingPhotos.add(
                        LocationPhoto(
                            id = UUID.randomUUID().toString(),
                            locationId = "",
                            filePath = path,
                            createdAt = System.currentTimeMillis()
                        )
                    )
                }
            },
            onDeletePhoto = { photo: LocationPhoto ->
                val id = editingPlaceId
                if (id != null) {
                    scope.launch { app.repository.photos.deleteById(photo.id) }
                } else {
                    pendingPhotos.remove(photo)
                }
            }
        )

        else -> Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(tr("Point Tracker Egypt", "متتبع النقاط - مصر")) },
                    actions = {
                        TextButton(onClick = { screen = SCREEN_MAPS }) {
                            Text(tr("Offline maps", "الخرائط"))
                        }
                        IconButton(onClick = { screen = SCREEN_SETTINGS }) {
                            Icon(Icons.Filled.Settings, contentDescription = tr("Settings", "الإعدادات"))
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == TAB_MAP,
                        onClick = { tab = TAB_MAP },
                        icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                        label = { TabLabel(tr("Map", "الخريطة")) }
                    )
                    NavigationBarItem(
                        selected = tab == TAB_PLACES,
                        onClick = { tab = TAB_PLACES },
                        icon = { Icon(Icons.Filled.Place, contentDescription = null) },
                        label = { TabLabel(tr("Places", "الأماكن")) }
                    )
                    NavigationBarItem(
                        selected = tab == TAB_ROUTES,
                        onClick = { tab = TAB_ROUTES },
                        icon = { Icon(Icons.Filled.List, contentDescription = null) },
                        label = { TabLabel(tr("Routes", "المسارات")) }
                    )
                    NavigationBarItem(
                        selected = tab == TAB_COMPOUNDS,
                        onClick = { tab = TAB_COMPOUNDS },
                        icon = { Icon(Icons.Filled.Star, contentDescription = null) },
                        label = { TabLabel(tr("Compounds", "المجمعات")) }
                    )
                    NavigationBarItem(
                        selected = tab == TAB_HISTORY,
                        onClick = { tab = TAB_HISTORY },
                        icon = { Icon(Icons.Filled.DateRange, contentDescription = null) },
                        label = { TabLabel(tr("History", "السجل")) }
                    )
                }
            }
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                visibleMessage?.let { text -> MessageBar(text) }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    TAB_MAP -> MapScreen(
                        locationState = locationState,
                        pointB = pointB,
                        route = route,
                        routing = routing,
                        navState = navState,
                        places = places,
                        mapData = vm.mapData,
                        mapVersion = mapVersion,
                        userPaths = allPaths,
                        showAccuracy = settings.showAccuracyCircle,
                        onSetPointBFromTap = { lat, lon -> vm.setPointBFromTap(lat, lon) },
                        onSetPointBFromPlace = { place -> vm.setPointBFromPlace(place) },
                        onSetPointBFromCoords = { lat, lon -> vm.setPointBFromTap(lat, lon) },
                        onClearPointB = { vm.clearPointB() },
                        onFreezeA = { vm.freezePointA() },
                        onUnfreezeA = { vm.unfreezePointA() },
                        onSavePointA = { openNewPlace(null) },
                        onOpenPrecision = { screen = SCREEN_PRECISION },
                        onOpenCompare = { screen = SCREEN_COMPARE },
                        onStartNavigation = { vm.startNavigation() },
                        onStopNavigation = { vm.stopNavigation() },
                        onPauseNavigation = { vm.pauseNavigation() },
                        onResumeNavigation = { vm.resumeNavigation() },
                        onOpenMaps = { screen = SCREEN_MAPS },
                        onOpenPlaces = { tab = TAB_PLACES }
                    )

                    TAB_PLACES -> SavedPlacesScreen(
                        places = nearby,
                        categories = categories,
                        onOpenPlace = { openPlace(it) },
                        onAddPlace = { openNewPlace(null) },
                        onSetAsPointB = { place ->
                            vm.setPointBFromPlace(place)
                            tab = TAB_MAP
                        },
                        onDelete = { place -> vm.deletePlace(place) },
                        hasGps = locationState.displayed != null
                    )

                    TAB_ROUTES -> RoutesScreen(
                        routes = routes,
                        segmentsByRoute = segmentsByRoute,
                        places = places,
                        walkingSpeedMps = settings.walkingSpeedMps,
                        onCreateRoute = { name: String, stops: List<RouteSegment> ->
                            scope.launch {
                                app.repository.newRoute(name, stops)
                                vm.setMessage(trStatic(isArabic, "Saved route $name", "تم حفظ المسار $name"))
                            }
                        },
                        onDeleteRoute = { item ->
                            scope.launch {
                                app.repository.deleteRoute(item.id)
                                vm.setMessage(trStatic(isArabic, "Deleted route ${item.name}", "تم حذف المسار ${item.name}"))
                            }
                        },
                        onNavigateTo = { place ->
                            vm.setPointBFromPlace(place)
                            tab = TAB_MAP
                        }
                    )

                    TAB_COMPOUNDS -> CompoundsScreen(
                        compounds = compounds,
                        places = places,
                        paths = allPaths,
                        mapData = vm.mapData,
                        position = locationState.displayed,
                        statuses = compoundPathStatus,
                        selectedCompoundId = openCompoundId,
                        onSelectCompound = { openCompoundId = it },
                        onCreateCompound = { name: String ->
                            val position = locationState.displayed
                            scope.launch {
                                val compound: Compound = app.repository.newCompound(
                                    name = name,
                                    lat = position?.lat ?: 0.0,
                                    lon = position?.lon ?: 0.0
                                )
                                vm.setMessage(trStatic(isArabic, "Created compound ${compound.name}", "تم إنشاء المجمع ${compound.name}"))
                            }
                        },
                        onDeleteCompound = { compound: Compound -> vm.deleteCompound(compound) },
                        onAddPlaceInCompound = { compound: Compound -> openNewPlace(compound.id) },
                        onAddPath = { path -> vm.addPath(path) },
                        onDeletePath = { id -> vm.deletePath(id) }
                    )

                    else -> HistoryScreen(
                        history = history,
                        mapData = vm.mapData,
                        onDelete = { item ->
                            scope.launch {
                                app.repository.history.deleteById(item.id)
                                vm.setMessage(trStatic(isArabic, "Deleted that walk from history", "تم حذف هذا المشوار من السجل"))
                            }
                        }
                    )
                }
                }
            }
        }
    }
}

/** A message bar that takes its own space in the layout instead of covering what is underneath. */
@Composable
private fun MessageBar(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.inverseOnSurface,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }
}

/**
 * A bottom-bar label that always fits on one line. "Compounds" is too long for its slot at the
 * smallest width the app supports: left alone it broke in half ("Compou nds"), and simply
 * forbidding the wrap cut it off. So the label is measured and the text shrinks until it fits.
 */
@Composable
private fun TabLabel(text: String) {
    val measurer = rememberTextMeasurer()
    val base = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp)
    BoxWithConstraints {
        val slot = constraints.maxWidth
        val size = remember(text, slot) {
            var candidate = 12f
            while (candidate > 8.5f) {
                val laid = measurer.measure(
                    text = AnnotatedString(text),
                    style = base.copy(fontSize = candidate.sp),
                    maxLines = 1,
                    softWrap = false
                )
                if (laid.size.width <= slot) break
                candidate -= 0.5f
            }
            candidate.sp
        }
        Text(
            text = text,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            style = base.copy(fontSize = size),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
