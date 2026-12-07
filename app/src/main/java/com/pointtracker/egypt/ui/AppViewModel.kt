package com.pointtracker.egypt.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pointtracker.egypt.PointTrackerApp
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.core.SeparationConfidence
import com.pointtracker.egypt.data.db.GpsHistory
import com.pointtracker.egypt.data.db.OfflineMapPackage
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.UserCreatedPath
import com.pointtracker.egypt.data.db.UserSettings
import com.pointtracker.egypt.data.map.CatalogEntry
import com.pointtracker.egypt.data.map.DownloadProgress
import com.pointtracker.egypt.data.repo.LocationWithDistance
import com.pointtracker.egypt.data.routing.RouteResult
import com.pointtracker.egypt.location.LocationState
import com.pointtracker.egypt.nav.NavigationDestination
import com.pointtracker.egypt.nav.NavigationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class PrecisionSample(val lat: Double, val lon: Double, val accuracyM: Float, val ts: Long)

data class PrecisionSession(
    val samples: List<PrecisionSample> = emptyList(),
    val target: Int = 10,
    val running: Boolean = false
) {
    val count: Int get() = samples.size
    val meanLat: Double get() = if (samples.isEmpty()) 0.0 else samples.sumOf { it.lat } / samples.size
    val meanLon: Double get() = if (samples.isEmpty()) 0.0 else samples.sumOf { it.lon } / samples.size
    val bestAccuracy: Float? get() = samples.minOfOrNull { it.accuracyM }
    val meanAccuracy: Float? get() = if (samples.isEmpty()) null else samples.sumOf { it.accuracyM.toDouble() }.div(samples.size).toFloat()
    val spreadM: Double
        get() {
            if (samples.size < 2) return 0.0
            val mLat = meanLat
            val mLon = meanLon
            return samples.maxOf { Geo.distanceMeters(mLat, mLon, it.lat, it.lon) }
        }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PointTrackerApp
    private val repo = app.repository
    val mapRepository = app.mapPackages
    val mapData = app.mapDataStore
    private val _mapVersion = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** Bumped whenever the installed packages change, so the map reads its tiles again. */
    val mapVersion: kotlinx.coroutines.flow.StateFlow<Int> = _mapVersion
    val router = app.router
    val locationEngine = app.locationEngine
    private val navigation = app.navigation

    val locationState: StateFlow<LocationState> = locationEngine.state
    val navState: StateFlow<NavigationState> = navigation.state

    val settings: StateFlow<UserSettings> = repo.observeSettings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    val places: StateFlow<List<SavedLocation>> = repo.locations.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val categories = repo.categories.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val compounds = repo.compounds.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val routes = repo.routes.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val history = repo.history.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val mapPackages = repo.packages.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val downloadProgress: StateFlow<Map<String, DownloadProgress>> = mapRepository.progress

    private val _pointB = MutableStateFlow<NavigationDestination?>(null)
    val pointB: StateFlow<NavigationDestination?> = _pointB.asStateFlow()

    private val _route = MutableStateFlow<RouteResult?>(null)
    val route: StateFlow<RouteResult?> = _route.asStateFlow()

    private val _routing = MutableStateFlow(false)
    val routing: StateFlow<Boolean> = _routing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _precision = MutableStateFlow(PrecisionSession())
    val precision: StateFlow<PrecisionSession> = _precision.asStateFlow()

    private val _catalog = MutableStateFlow<List<CatalogEntry>>(emptyList())
    val catalog: StateFlow<List<CatalogEntry>> = _catalog.asStateFlow()

    val nearby: StateFlow<List<LocationWithDistance>> = combine(
        places,
        locationState,
        settings
    ) { places, location, _ ->
        val position = location.displayed
        if (position == null) {
            places.map { LocationWithDistance(it, null) }
        } else {
            places.map { LocationWithDistance(it, Geo.distanceMeters(position.lat, position.lon, it.lat, it.lon)) }
                .sortedBy { it.distanceM ?: Double.MAX_VALUE }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var routeJob: Job? = null
    private var sessionId: String = UUID.randomUUID().toString()
    private var fixBuffer = ArrayList<GpsHistory>()
    private var lastRecordedFix: Long = 0

    init {
        viewModelScope.launch {
            repo.seedCategoriesIfEmpty()
            val current = repo.ensureSettings()
            startLocation(current)
            mapRepository.reconcile()
            mapData.reload(mapRepository.installedFiles())
            _mapVersion.value = mapData.dataVersion
            _catalog.value = mapRepository.bundledCatalog()
        }
        locationEngine.onFixRecorded = { fix ->
            val now = System.currentTimeMillis()
            if (now - lastRecordedFix > 400) {
                lastRecordedFix = now
                synchronized(fixBuffer) {
                    fixBuffer.add(
                        GpsHistory(
                            sessionId = sessionId,
                            ts = fix.timestampMs,
                            lat = fix.lat,
                            lon = fix.lon,
                            accuracyM = fix.accuracyM,
                            speedMps = fix.speedMps,
                            bearingDeg = fix.bearingDeg,
                            altitudeM = fix.altitudeM,
                            provider = fix.provider,
                            accepted = fix.accepted,
                            rejectReason = fix.rejectReason
                        )
                    )
                }
            }
            val position = if (fix.accepted) locationEngine.liveFix() else null
            if (position != null) {
                val shouldRecalc = navigation.onFix(position)
                if (_precision.value.running && _precision.value.count < _precision.value.target) {
                    val sample = PrecisionSample(fix.lat, fix.lon, fix.accuracyM, fix.timestampMs)
                    val session = _precision.value
                    _precision.value = session.copy(
                        samples = session.samples + sample,
                        running = session.samples.size + 1 < session.target
                    )
                }
                if (shouldRecalc) {
                    recalculateRoute()
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(5000)
                flushFixes()
            }
        }
    }

    private suspend fun flushFixes() {
        val batch: List<GpsHistory>
        synchronized(fixBuffer) {
            if (fixBuffer.isEmpty()) return
            batch = ArrayList(fixBuffer)
            fixBuffer.clear()
        }
        withContext(Dispatchers.IO) { repo.recordFixes(batch) }
    }

    fun startLocation(settings: UserSettings) {
        locationEngine.start(
            intervalMs = settings.updateIntervalMs,
            minDistanceM = settings.minUpdateDistanceM,
            precisionMode = settings.precisionMode,
            maxSpeedMps = settings.maxSpeedFilterMps
        )
        navigation.configureArrivalRadius(settings.arrivalRadiusM)
    }

    fun stopLocation() = locationEngine.stop()

    fun clearMessage() {
        _message.value = null
    }

    fun setMessage(text: String?) {
        _message.value = text
    }

    fun freezePointA() = locationEngine.freezePointA()

    fun unfreezePointA() = locationEngine.unfreezePointA()

    fun setPointBFromTap(lat: Double, lon: Double, name: String? = null) {
        _pointB.value = NavigationDestination(null, name ?: "", lat, lon)
        recalculateRoute()
    }

    fun setPointBFromPlace(place: SavedLocation) {
        _pointB.value = NavigationDestination(place.id, place.name, place.lat, place.lon)
        viewModelScope.launch { repo.locations.markPointB(place.id) }
        recalculateRoute()
    }

    fun clearPointB() {
        _pointB.value = null
        _route.value = null
        navigation.stop()
    }

    fun recalculateRoute() {
        val destination = _pointB.value ?: return
        val position = locationEngine.pointA() ?: run {
            _route.value = null
            return
        }
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            _routing.value = true
            val result = withContext(Dispatchers.Default) {
                val paths = repo.pathList()
                val saved = repo.locationMap()
                val prepared = router.prepare(
                    position.lat, position.lon, destination.lat, destination.lon, paths, saved
                )
                if (!prepared) {
                    RouteResult(
                        emptyList(), 0.0, 0.0, emptyList(),
                        error = com.pointtracker.egypt.data.routing.RouteError.NO_MAP_DATA,
                        errorDetail = "No offline map package covers this area yet. Open Offline Maps and install one."
                    )
                } else {
                    router.route(
                        position.lat, position.lon, destination.lat, destination.lon,
                        walkingSpeedMps = settings.value.walkingSpeedMps
                    )
                }
            }
            _route.value = result
            _routing.value = false
            if (navigation.current().active) navigation.updateRoute(result)
        }
    }

    /**
     * Debug probe used by the on-device checks: loads the walking network around a coordinate and
     * reports what the router actually sees there, so "not near a walkable path" can be explained
     * with numbers instead of a guess.
     */
    fun routeProbe(lat: Double, lon: Double): String {
        val paths = kotlinx.coroutines.runBlocking { repo.pathList() }
        val saved = kotlinx.coroutines.runBlocking { repo.locationMap() }
        val prepared = router.prepare(lat, lon, lat + 0.0015, lon + 0.0015, paths, saved)
        val result = router.route(lat, lon, lat + 0.0015, lon + 0.0015)
        return "prepared=" + prepared +
            " nodes=" + router.loadedNodeCount() + " edges=" + router.loadedEdgeCount() +
            " error=" + result.error + " startSnapM=" + result.startSnapDistanceM +
            " detail=" + result.errorDetail
    }

    fun startNavigation() {
        val destination = _pointB.value ?: return
        val position = locationEngine.pointA() ?: return
        if (_route.value == null) recalculateRoute()
        navigation.configureArrivalRadius(settings.value.arrivalRadiusM)
        navigation.setDestination(destination, _route.value)
        sessionId = UUID.randomUUID().toString()
        if (position.let { Geo.distanceMeters(it.lat, it.lon, destination.lat, destination.lon) } < settings.value.arrivalRadiusM) {
            _message.value = "You are already within the arrival radius of Point B"
        }
    }

    fun pauseNavigation() = navigation.pause()
    fun resumeNavigation() = navigation.resume()

    fun stopNavigation(saveHistory: Boolean = true) {
        val state = navigation.current()
        navigation.stop()
        if (saveHistory && state.active && state.walkedM > 5.0) {
            viewModelScope.launch {
                val destination = state.destination
                val track = ArrayList<GpsHistory>()
                synchronized(fixBuffer) { track.addAll(fixBuffer) }
                val history = com.pointtracker.egypt.data.db.WalkingHistory(
                    id = UUID.randomUUID().toString(),
                    startedAt = state.startedAt,
                    endedAt = System.currentTimeMillis(),
                    startLat = state.route?.points?.firstOrNull()?.lat ?: 0.0,
                    startLon = state.route?.points?.firstOrNull()?.lon ?: 0.0,
                    endLat = state.lastFix?.lat,
                    endLon = state.lastFix?.lon,
                    destinationLocationId = destination?.locationId,
                    destinationName = destination?.name ?: "",
                    distanceM = state.walkedM,
                    straightLineM = state.straightToDestinationM,
                    durationS = state.elapsedMs / 1000,
                    avgSpeedMps = if (state.elapsedMs > 0) state.walkedM / (state.elapsedMs / 1000.0) else 0.0,
                    maxSpeedMps = track.maxOfOrNull { it.speedMps ?: 0f }?.toDouble() ?: 0.0,
                    deviations = state.deviations,
                    trackJson = encodeTrack(track),
                    visitedLocationIds = "",
                    usedRouteIds = ""
                )
                repo.saveHistory(history)
            }
        }
    }

    private fun encodeTrack(track: List<GpsHistory>): String =
        track.filter { it.accepted }.joinToString(";") { "${it.lat},${it.lon},${it.ts}" }

    fun startPrecisionSession(target: Int = 10) {
        _precision.value = PrecisionSession(samples = emptyList(), target = target, running = true)
    }

    fun cancelPrecisionSession() {
        _precision.value = PrecisionSession()
    }

    fun savePointAAsPlace(
        name: String,
        description: String,
        categoryId: String?,
        tags: String,
        notes: String,
        colorArgb: Int,
        iconKey: String,
        floor: String?,
        building: String?,
        zone: String?,
        entrance: String?,
        compoundId: String? = null,
        lat: Double? = null,
        lon: Double? = null,
        accuracyM: Float? = null,
        altitudeM: Double? = null,
        onDone: (SavedLocation?) -> Unit = {}
    ) {
        viewModelScope.launch {
            val position = locationEngine.pointA()
            val finalLat = lat ?: position?.lat
            val finalLon = lon ?: position?.lon
            if (finalLat == null || finalLon == null) {
                _message.value = "No GPS position yet, so nothing was saved"
                onDone(null)
                return@launch
            }
            val near = repo.nearDuplicates(finalLat, finalLon, 2.0)
            val item = repo.newLocation(
                name = name.ifBlank { "Point ${places.value.size + 1}" },
                lat = finalLat,
                lon = finalLon,
                accuracyM = accuracyM ?: position?.accuracyM,
                categoryId = categoryId,
                description = description,
                notes = notes,
                tags = tags,
                colorArgb = colorArgb,
                iconKey = iconKey,
                floorLabel = floor,
                buildingLabel = building,
                zoneLabel = zone,
                entranceLabel = entrance,
                altitudeM = altitudeM ?: position?.altitudeM,
                compoundId = compoundId
            )
            _message.value = if (near.isEmpty())
                "Saved: ${item.name}"
            else
                "Saved: ${item.name}. It sits within 2 m of ${near.size} other saved place(s); both are kept as separate points."
            onDone(item)
        }
    }

    fun saveSettings(updated: UserSettings) {
        viewModelScope.launch {
            repo.saveSettings(updated)
            startLocation(updated)
            _message.value = "Settings saved"
        }
    }

    fun deleteAllData(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.deleteAllUserData()
            _pointB.value = null
            _route.value = null
            navigation.stop()
            _message.value = "Deleted all saved places, compounds, routes and walking history from this phone. Offline map packages were kept."
            onDone()
        }
    }

    fun createPlace(item: SavedLocation, photoPaths: List<String> = emptyList(), onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.saveLocation(item)
            photoPaths.forEach { repo.addPhoto(item.id, it) }
            val near = repo.nearDuplicates(item.lat, item.lon, 2.0).filter { it.id != item.id }
            _message.value = if (near.isEmpty()) "Saved: ${item.name}"
            else "Saved: ${item.name}. Kept separate from ${near.size} nearby saved point(s)."
            onDone()
        }
    }

    fun updatePlace(item: SavedLocation, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.locations.update(item.copy(updatedAt = System.currentTimeMillis()))
            if (_pointB.value?.locationId == item.id) {
                _pointB.value = NavigationDestination(item.id, item.name, item.lat, item.lon)
                recalculateRoute()
            }
            onDone()
        }
    }

    fun deletePlace(item: SavedLocation, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.deleteLocation(item.id)
            if (_pointB.value?.locationId == item.id) clearPointB()
            _message.value = "Deleted ${item.name}"
            onDone()
        }
    }

    fun separationConfidence(separationM: Double, accuracyM: Float?): SeparationConfidence =
        locationEngine.currentFilter().separationConfidence(separationM, accuracyM)

    fun addPath(path: UserCreatedPath, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.newPath(path)
            onDone()
        }
    }

    fun deletePath(id: String) {
        viewModelScope.launch { repo.paths.deleteById(id) }
    }

    fun pathsForCompound(compoundId: String?): StateFlow<List<UserCreatedPath>> =
        if (compoundId == null) repo.paths.observeAll()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        else repo.paths.observeByCompound(compoundId)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun refreshPackages() {
        viewModelScope.launch {
            mapRepository.reconcile()
            mapData.reload(mapRepository.installedFiles())
            _mapVersion.value = mapData.dataVersion
            recalculateRoute()
        }
    }

    fun downloadPackage(entry: CatalogEntry) {
        viewModelScope.launch {
            val result = mapRepository.download(entry)
            if (result.isSuccess) {
                mapRepository.reconcile()
                mapData.reload(mapRepository.installedFiles())
                _mapVersion.value = mapData.dataVersion
                _message.value = "${entry.name} installed and verified"
                recalculateRoute()
            } else {
                _message.value = result.exceptionOrNull()?.message ?: "Download failed"
            }
        }
    }

    fun cancelDownload(id: String) = mapRepository.cancelDownload(id)

    fun deletePackage(id: String) {
        viewModelScope.launch {
            mapRepository.delete(id)
            mapRepository.reconcile()
            mapData.reload(mapRepository.installedFiles())
            _mapVersion.value = mapData.dataVersion
            _message.value = "Package removed"
        }
    }

    fun verifyPackage(id: String) {
        viewModelScope.launch {
            val (ok, detail) = mapRepository.verify(id)
            _message.value = if (ok) "Package verified: $detail" else "Package problem: $detail"
        }
    }

    /** The smallest package that covers the user's position, or the smallest city when there is no fix yet. */
    fun recommendPackage(lat: Double?, lon: Double?): CatalogEntry? {
        val candidates = _catalog.value.filter { it.id != "egypt" && it.sizeBytes > 0 }
        if (candidates.isEmpty()) return null
        if (lat == null || lon == null) {
            return candidates.firstOrNull { it.id == "cairo-city" } ?: candidates.minByOrNull { it.sizeBytes }
        }
        val containing = candidates.filter { lat >= it.minLat && lat <= it.maxLat && lon >= it.minLon && lon <= it.maxLon }
        val pool = if (containing.isNotEmpty()) containing else candidates
        return pool.minByOrNull { it.sizeBytes }
    }

    fun egyptPackage(): CatalogEntry? = _catalog.value.firstOrNull { it.id == "egypt" }

    fun installedCoverage(): List<OfflineMapPackage> = mapPackages.value.filter { it.state == "installed" }

    override fun onCleared() {
        super.onCleared()
        viewModelScope.launch { flushFixes() }
    }
}
