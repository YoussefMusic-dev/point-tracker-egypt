package com.pointtracker.egypt.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedLocationDao {
    @Query("SELECT * FROM saved_locations ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SavedLocation>>

    @Query("SELECT * FROM saved_locations ORDER BY name COLLATE NOCASE ASC")
    fun observeAllByName(): Flow<List<SavedLocation>>

    @Query("SELECT * FROM saved_locations WHERE compoundId = :compoundId ORDER BY createdAt DESC")
    fun observeByCompound(compoundId: String): Flow<List<SavedLocation>>

    @Query("SELECT * FROM saved_locations WHERE id = :id")
    suspend fun byId(id: String): SavedLocation?

    @Query("SELECT * FROM saved_locations WHERE id = :id")
    fun observeById(id: String): Flow<SavedLocation?>

    @Query("SELECT * FROM saved_locations")
    suspend fun all(): List<SavedLocation>

    @Query("SELECT * FROM saved_locations WHERE name LIKE '%' || :q || '%' OR description LIKE '%' || :q || '%' OR tags LIKE '%' || :q || '%' OR notes LIKE '%' || :q || '%' OR IFNULL(buildingLabel,'') LIKE '%' || :q || '%' OR IFNULL(zoneLabel,'') LIKE '%' || :q || '%' OR IFNULL(entranceLabel,'') LIKE '%' || :q || '%' ORDER BY name COLLATE NOCASE ASC")
    fun search(q: String): Flow<List<SavedLocation>>

    @Query("SELECT * FROM saved_locations WHERE lat BETWEEN :minLat AND :maxLat AND lon BETWEEN :minLon AND :maxLon")
    suspend fun inBox(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double): List<SavedLocation>

    @Query("SELECT * FROM saved_locations WHERE categoryId = :categoryId")
    fun byCategory(categoryId: String): Flow<List<SavedLocation>>

    @Query("SELECT COUNT(*) FROM saved_locations")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SavedLocation)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SavedLocation>)

    @Update
    suspend fun update(item: SavedLocation)

    @Delete
    suspend fun delete(item: SavedLocation)

    @Query("DELETE FROM saved_locations WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE saved_locations SET isPointB = 0")
    suspend fun clearPointB()

    @Query("UPDATE saved_locations SET isPointB = 1 WHERE id = :id")
    suspend fun markPointB(id: String)

    @Query("DELETE FROM saved_locations")
    suspend fun deleteAll()
}

@Dao
interface LocationCategoryDao {
    @Query("SELECT * FROM location_categories ORDER BY sortOrder ASC, name ASC")
    fun observeAll(): Flow<List<LocationCategory>>

    @Query("SELECT * FROM location_categories ORDER BY sortOrder ASC, name ASC")
    suspend fun all(): List<LocationCategory>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LocationCategory)

    @Query("DELETE FROM location_categories WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustom(id: String)

    @Query("SELECT COUNT(*) FROM location_categories")
    suspend fun count(): Int
}

@Dao
interface LocationPhotoDao {
    @Query("SELECT * FROM location_photos WHERE locationId = :locationId ORDER BY createdAt ASC")
    fun observeFor(locationId: String): Flow<List<LocationPhoto>>

    @Query("SELECT * FROM location_photos WHERE locationId = :locationId")
    suspend fun forLocation(locationId: String): List<LocationPhoto>

    @Query("SELECT * FROM location_photos")
    suspend fun all(): List<LocationPhoto>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LocationPhoto)

    @Query("DELETE FROM location_photos WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface CompoundDao {
    @Query("SELECT * FROM compounds ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<Compound>>

    @Query("SELECT * FROM compounds")
    suspend fun all(): List<Compound>

    @Query("SELECT * FROM compounds WHERE id = :id")
    suspend fun byId(id: String): Compound?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: Compound)

    @Query("DELETE FROM compounds WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM compound_zones WHERE compoundId = :compoundId ORDER BY name ASC")
    fun observeZones(compoundId: String): Flow<List<CompoundZone>>

    @Query("SELECT * FROM compound_zones WHERE compoundId = :compoundId")
    suspend fun zones(compoundId: String): List<CompoundZone>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertZone(zone: CompoundZone)

    @Query("DELETE FROM compound_zones WHERE id = :id")
    suspend fun deleteZone(id: String)
}

@Dao
interface UserPathDao {
    @Query("SELECT * FROM user_created_paths ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<UserCreatedPath>>

    @Query("SELECT * FROM user_created_paths")
    suspend fun all(): List<UserCreatedPath>

    @Query("SELECT * FROM user_created_paths WHERE compoundId = :compoundId")
    fun observeByCompound(compoundId: String): Flow<List<UserCreatedPath>>

    @Query("SELECT * FROM user_created_paths WHERE compoundId = :compoundId")
    suspend fun byCompound(compoundId: String): List<UserCreatedPath>

    /** Paths that start or end at one saved place, so deleting the place can say what it took with it. */
    @Query("SELECT * FROM user_created_paths WHERE fromLocationId = :locationId OR toLocationId = :locationId")
    suspend fun byLocation(locationId: String): List<UserCreatedPath>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: UserCreatedPath)

    @Query("DELETE FROM user_created_paths WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM user_created_paths")
    suspend fun deleteAll()
}

@Dao
interface WalkingRouteDao {
    @Query("SELECT * FROM walking_routes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<WalkingRoute>>

    @Query("SELECT * FROM walking_routes")
    suspend fun all(): List<WalkingRoute>

    @Query("SELECT * FROM walking_routes WHERE id = :id")
    suspend fun byId(id: String): WalkingRoute?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WalkingRoute)

    @Query("DELETE FROM walking_routes WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM route_segments WHERE routeId = :routeId ORDER BY orderIndex ASC")
    fun observeSegments(routeId: String): Flow<List<RouteSegment>>

    @Query("SELECT * FROM route_segments WHERE routeId = :routeId ORDER BY orderIndex ASC")
    suspend fun segments(routeId: String): List<RouteSegment>

    @Query("SELECT * FROM route_segments ORDER BY routeId, orderIndex ASC")
    suspend fun allSegments(): List<RouteSegment>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSegment(item: RouteSegment)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSegments(items: List<RouteSegment>)

    @Query("DELETE FROM route_segments WHERE routeId = :routeId")
    suspend fun deleteSegments(routeId: String)
}

@Dao
interface WalkingHistoryDao {
    @Query("SELECT * FROM walking_history ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<WalkingHistory>>

    @Query("SELECT * FROM walking_history ORDER BY startedAt DESC")
    suspend fun all(): List<WalkingHistory>

    @Query("SELECT * FROM walking_history WHERE id = :id")
    suspend fun byId(id: String): WalkingHistory?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WalkingHistory)

    @Query("DELETE FROM walking_history WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM walking_history")
    suspend fun deleteAll()
}

@Dao
interface GpsHistoryDao {
    @Query("SELECT * FROM gps_history WHERE sessionId = :sessionId ORDER BY ts ASC")
    suspend fun forSession(sessionId: String): List<GpsHistory>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<GpsHistory>)

    @Query("DELETE FROM gps_history WHERE sessionId = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Query("DELETE FROM gps_history")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM gps_history")
    suspend fun count(): Int
}

@Dao
interface OfflineMapPackageDao {
    @Query("SELECT * FROM offline_map_packages ORDER BY name ASC")
    fun observeAll(): Flow<List<OfflineMapPackage>>

    @Query("SELECT * FROM offline_map_packages")
    suspend fun all(): List<OfflineMapPackage>

    @Query("SELECT * FROM offline_map_packages WHERE id = :id")
    suspend fun byId(id: String): OfflineMapPackage?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: OfflineMapPackage)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<OfflineMapPackage>)

    @Query("DELETE FROM offline_map_packages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM offline_map_packages")
    suspend fun deleteAll()
}

@Dao
interface UserSettingsDao {
    @Query("SELECT * FROM user_settings WHERE id = 1")
    fun observe(): Flow<UserSettings?>

    @Query("SELECT * FROM user_settings WHERE id = 1")
    suspend fun get(): UserSettings?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: UserSettings)
}
