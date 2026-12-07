package com.pointtracker.egypt.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Saved locations are identified by their own id, never by their coordinates. Two rows may hold
 * identical or near-identical coordinates on purpose; nothing in the schema or the code merges them.
 */
@Entity(
    tableName = "saved_locations",
    indices = [Index("lat", "lon"), Index("name"), Index("compoundId"), Index("categoryId")]
)
data class SavedLocation(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val categoryId: String? = null,
    val tags: String = "",
    val notes: String = "",
    val colorArgb: Int = 0xFF1E88E5.toInt(),
    val iconKey: String = "pin",
    val photoPath: String? = null,
    val floorLabel: String? = null,
    val buildingLabel: String? = null,
    val zoneLabel: String? = null,
    val entranceLabel: String? = null,
    val altitudeM: Double? = null,
    val lat: Double,
    val lon: Double,
    val recordedAccuracyM: Float? = null,
    val compoundId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val isPointB: Boolean = false,
    val sortOrder: Int = 0
)

@Entity(tableName = "location_categories")
data class LocationCategory(
    @PrimaryKey val id: String,
    val name: String,
    val colorArgb: Int,
    val iconKey: String = "pin",
    val sortOrder: Int = 0,
    val isBuiltIn: Boolean = false
)

@Entity(
    tableName = "location_photos",
    indices = [Index("locationId")]
)
data class LocationPhoto(
    @PrimaryKey val id: String,
    val locationId: String,
    val filePath: String,
    val caption: String = "",
    val createdAt: Long
)

@Entity(tableName = "compounds")
data class Compound(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val centerLat: Double,
    val centerLon: Double,
    val colorArgb: Int = 0xFF7B1FA2.toInt(),
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "compound_zones",
    indices = [Index("compoundId")]
)
data class CompoundZone(
    @PrimaryKey val id: String,
    val compoundId: String,
    val name: String,
    val notes: String = "",
    val polygonJson: String = "",
    val colorArgb: Int = 0x337B1FA2,
    val createdAt: Long
)

/** A pedestrian path the user drew between two points, inside a compound or to join one to the street network. */
@Entity(
    tableName = "user_created_paths",
    indices = [Index("compoundId"), Index("fromLocationId"), Index("toLocationId")]
)
data class UserCreatedPath(
    @PrimaryKey val id: String,
    val compoundId: String? = null,
    val name: String = "",
    val fromLocationId: String? = null,
    val fromLat: Double,
    val fromLon: Double,
    val toLocationId: String? = null,
    val toLat: Double,
    val toLon: Double,
    val bidirectional: Boolean = true,
    val manualLengthM: Double? = null,
    val notes: String = "",
    val accessible: Boolean = true,
    val restricted: Boolean = false,
    val stairs: Boolean = false,
    val isStreetConnector: Boolean = false,
    val createdAt: Long
)

@Entity(tableName = "walking_routes")
data class WalkingRoute(
    @PrimaryKey val id: String,
    val name: String,
    val notes: String = "",
    val compoundId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val isFavourite: Boolean = false
)

@Entity(
    tableName = "route_segments",
    indices = [Index("routeId")]
)
data class RouteSegment(
    @PrimaryKey val id: String,
    val routeId: String,
    val orderIndex: Int,
    val fromLocationId: String? = null,
    val fromLat: Double,
    val fromLon: Double,
    val toLocationId: String? = null,
    val toLat: Double,
    val toLon: Double,
    val manualDistanceM: Double? = null,
    val label: String = ""
)

@Entity(tableName = "walking_history")
data class WalkingHistory(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val startLat: Double,
    val startLon: Double,
    val endLat: Double? = null,
    val endLon: Double? = null,
    val destinationLocationId: String? = null,
    val destinationName: String = "",
    val distanceM: Double = 0.0,
    val straightLineM: Double = 0.0,
    val durationS: Long = 0,
    val avgSpeedMps: Double = 0.0,
    val maxSpeedMps: Double = 0.0,
    val deviations: Int = 0,
    val trackJson: String = "",
    val visitedLocationIds: String = "",
    val usedRouteIds: String = ""
)

@Entity(
    tableName = "gps_history",
    indices = [Index("sessionId"), Index("ts")]
)
data class GpsHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val ts: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val speedMps: Float? = null,
    val bearingDeg: Float? = null,
    val altitudeM: Double? = null,
    val provider: String = "",
    val accepted: Boolean = true,
    val rejectReason: String? = null
)

@Entity(tableName = "offline_map_packages")
data class OfflineMapPackage(
    @PrimaryKey val id: String,
    val name: String,
    val regionId: String,
    val kind: String,
    val version: String = "",
    val sizeBytes: Long = 0,
    val installedSizeBytes: Long = 0,
    val minLat: Double = 0.0,
    val minLon: Double = 0.0,
    val maxLat: Double = 0.0,
    val maxLon: Double = 0.0,
    val state: String = "not_installed",
    val filePath: String = "",
    val downloadUrl: String = "",
    val checksum: String = "",
    val installedAt: Long? = null,
    val updatedAt: Long? = null,
    val hasRouting: Boolean = false,
    val hasBuildings: Boolean = false,
    val attribution: String = "",
    val errorMessage: String? = null
)

@Entity(tableName = "user_settings")
data class UserSettings(
    @PrimaryKey val id: Int = 1,
    val language: String = "en",
    val darkTheme: Boolean = false,
    val followSystemTheme: Boolean = false,
    val updateIntervalMs: Long = 1000,
    val minUpdateDistanceM: Float = 0f,
    val arrivalRadiusM: Double = 25.0,
    val precisionMode: Boolean = false,
    val maxSpeedFilterMps: Double = 4.5,
    val voiceGuidance: Boolean = false,
    val vibration: Boolean = false,
    val proximityAlerts: Boolean = false,
    val proximityAlertDistanceM: Double = 100.0,
    val walkingSpeedMps: Double = 1.35,
    val showAccuracyCircle: Boolean = true,
    val keepScreenOn: Boolean = true,
    val onboardingDone: Boolean = false,
    val autoFollowPointA: Boolean = true
)
