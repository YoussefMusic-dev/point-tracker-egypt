package com.pointtracker.egypt.data.repo

import android.content.Context
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.db.AppDatabase
import com.pointtracker.egypt.data.db.Compound
import com.pointtracker.egypt.data.db.CompoundZone
import com.pointtracker.egypt.data.db.GpsHistory
import com.pointtracker.egypt.data.db.LocationCategory
import com.pointtracker.egypt.data.db.LocationPhoto
import com.pointtracker.egypt.data.db.RouteSegment
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.UserCreatedPath
import com.pointtracker.egypt.data.db.UserSettings
import com.pointtracker.egypt.data.db.WalkingHistory
import com.pointtracker.egypt.data.db.WalkingRoute
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

data class LocationWithDistance(val location: SavedLocation, val distanceM: Double?)

class AppRepository(private val db: AppDatabase, private val context: Context) {
    val locations = db.savedLocationDao()
    val categories = db.locationCategoryDao()
    val photos = db.locationPhotoDao()
    val compounds = db.compoundDao()
    val paths = db.userPathDao()
    val routes = db.walkingRouteDao()
    val history = db.walkingHistoryDao()
    val gps = db.gpsHistoryDao()
    val packages = db.offlineMapPackageDao()
    val settings = db.userSettingsDao()

    fun observeSettings(): Flow<UserSettings> =
        settings.observe().map { it ?: UserSettings() }

    suspend fun ensureSettings(): UserSettings {
        val existing = settings.get()
        if (existing != null) return existing
        val fresh = UserSettings()
        settings.upsert(fresh)
        return fresh
    }

    suspend fun saveSettings(settings: UserSettings) = this.settings.upsert(settings)

    suspend fun seedCategoriesIfEmpty() {
        if (categories.count() > 0) return
        val builtIns = listOf(
            LocationCategory("cat-gate", "Gate", 0xFFD32F2F.toInt(), "gate", 0, true),
            LocationCategory("cat-building", "Building", 0xFF1E88E5.toInt(), "building", 1, true),
            LocationCategory("cat-entrance", "Entrance", 0xFF00897B.toInt(), "entrance", 2, true),
            LocationCategory("cat-parking", "Parking", 0xFF6D4C41.toInt(), "parking", 3, true),
            LocationCategory("cat-shop", "Shop", 0xFF8E24AA.toInt(), "shop", 4, true),
            LocationCategory("cat-food", "Food", 0xFFEF6C00.toInt(), "food", 5, true),
            LocationCategory("cat-facility", "Facility", 0xFF3949AB.toInt(), "facility", 6, true),
            LocationCategory("cat-meeting", "Meeting point", 0xFF2E7D32.toInt(), "meeting", 7, true),
            LocationCategory("cat-other", "Other", 0xFF546E7A.toInt(), "pin", 8, true)
        )
        builtIns.forEach { categories.upsert(it) }
    }

    suspend fun saveLocation(location: SavedLocation) {
        locations.upsert(location)
    }

    suspend fun newLocation(
        name: String,
        lat: Double,
        lon: Double,
        accuracyM: Float?,
        categoryId: String? = null,
        description: String = "",
        notes: String = "",
        tags: String = "",
        colorArgb: Int = 0xFF1E88E5.toInt(),
        iconKey: String = "pin",
        floorLabel: String? = null,
        buildingLabel: String? = null,
        zoneLabel: String? = null,
        entranceLabel: String? = null,
        altitudeM: Double? = null,
        compoundId: String? = null
    ): SavedLocation {
        val now = System.currentTimeMillis()
        val item = SavedLocation(
            id = UUID.randomUUID().toString(),
            name = name,
            description = description,
            categoryId = categoryId,
            tags = tags,
            notes = notes,
            colorArgb = colorArgb,
            iconKey = iconKey,
            floorLabel = floorLabel,
            buildingLabel = buildingLabel,
            zoneLabel = zoneLabel,
            entranceLabel = entranceLabel,
            altitudeM = altitudeM,
            lat = lat,
            lon = lon,
            recordedAccuracyM = accuracyM,
            compoundId = compoundId,
            createdAt = now,
            updatedAt = now
        )
        locations.upsert(item)
        return item
    }

    /**
     * Deletes a saved place, and the compound paths that started or ended at it. A path whose point
     * is gone would otherwise keep routing through coordinates the user can no longer see, so it goes
     * with the place and the count comes back so the app can say what it removed.
     */
    suspend fun deleteLocation(id: String): Int {
        val usedBy = paths.byLocation(id)
        usedBy.forEach { paths.deleteById(it.id) }
        val photosFor = photos.forLocation(id)
        photosFor.forEach { photo ->
            runCatching { java.io.File(photo.filePath).delete() }
            photos.deleteById(photo.id)
        }
        locations.deleteById(id)
        return usedBy.size
    }

    /** Deletes a compound and the paths that belong to it, leaving its saved points in Saved Places. */
    suspend fun deleteCompound(id: String): Int {
        val own = paths.byCompound(id)
        own.forEach { paths.deleteById(it.id) }
        compounds.deleteById(id)
        return own.size
    }

    /** Nearest saved places to a coordinate, closest first. Never hides a point. */
    suspend fun nearby(lat: Double, lon: Double, limit: Int = 50, maxRadiusM: Double = 50_000.0): List<LocationWithDistance> {
        val all = locations.all()
        return all.map { LocationWithDistance(it, Geo.distanceMeters(lat, lon, it.lat, it.lon)) }
            .filter { (it.distanceM ?: Double.MAX_VALUE) <= maxRadiusM }
            .sortedBy { it.distanceM ?: Double.MAX_VALUE }
            .take(limit)
    }

    /** Places that sit close enough together that the user may want to check they are distinct. */
    suspend fun nearDuplicates(lat: Double, lon: Double, radiusM: Double = 3.0): List<SavedLocation> {
        val all = locations.all()
        return all.filter { Geo.distanceMeters(lat, lon, it.lat, it.lon) <= radiusM }
    }

    suspend fun addPhoto(locationId: String, filePath: String, caption: String = ""): LocationPhoto {
        val photo = LocationPhoto(
            id = UUID.randomUUID().toString(),
            locationId = locationId,
            filePath = filePath,
            caption = caption,
            createdAt = System.currentTimeMillis()
        )
        photos.upsert(photo)
        return photo
    }

    suspend fun newCompound(name: String, lat: Double, lon: Double, description: String = ""): Compound {
        val now = System.currentTimeMillis()
        val compound = Compound(
            id = UUID.randomUUID().toString(),
            name = name,
            description = description,
            centerLat = lat,
            centerLon = lon,
            createdAt = now,
            updatedAt = now
        )
        compounds.upsert(compound)
        return compound
    }

    suspend fun newPath(path: UserCreatedPath) = paths.upsert(path)

    suspend fun newZone(zone: CompoundZone) = compounds.upsertZone(zone)

    suspend fun newRoute(name: String, stops: List<RouteSegment>, notes: String = "", compoundId: String? = null): WalkingRoute {
        val now = System.currentTimeMillis()
        val route = WalkingRoute(
            id = UUID.randomUUID().toString(),
            name = name,
            notes = notes,
            compoundId = compoundId,
            createdAt = now,
            updatedAt = now
        )
        routes.upsert(route)
        routes.upsertSegments(stops.mapIndexed { index, segment -> segment.copy(routeId = route.id, orderIndex = index) })
        return route
    }

    suspend fun replaceRouteStops(routeId: String, stops: List<RouteSegment>) {
        routes.deleteSegments(routeId)
        routes.upsertSegments(stops.mapIndexed { index, segment -> segment.copy(routeId = routeId, orderIndex = index) })
    }

    suspend fun deleteRoute(routeId: String) {
        routes.deleteSegments(routeId)
        routes.deleteById(routeId)
    }

    suspend fun saveHistory(history: WalkingHistory) = this.history.upsert(history)

    suspend fun recordFixes(fixes: List<GpsHistory>) {
        if (fixes.isNotEmpty()) gps.insertAll(fixes)
    }

    suspend fun deleteAllUserData() {
        locations.deleteAll()
        paths.deleteAll()
        history.deleteAll()
        gps.deleteAll()
        photos.all().forEach { runCatching { java.io.File(it.filePath).delete() } }
        routes.all().forEach { routes.deleteSegments(it.id) }
        compounds.all().forEach { compounds.deleteById(it.id) }
    }

    suspend fun pathList(): List<UserCreatedPath> = paths.all()

    suspend fun locationMap(): Map<String, SavedLocation> = locations.all().associateBy { it.id }

    suspend fun routeSegmentsFor(routeId: String): List<RouteSegment> = routes.segments(routeId)
}
