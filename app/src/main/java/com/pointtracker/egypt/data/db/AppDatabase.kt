package com.pointtracker.egypt.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SavedLocation::class,
        LocationCategory::class,
        LocationPhoto::class,
        Compound::class,
        CompoundZone::class,
        UserCreatedPath::class,
        WalkingRoute::class,
        RouteSegment::class,
        WalkingHistory::class,
        GpsHistory::class,
        OfflineMapPackage::class,
        UserSettings::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun savedLocationDao(): SavedLocationDao
    abstract fun locationCategoryDao(): LocationCategoryDao
    abstract fun locationPhotoDao(): LocationPhotoDao
    abstract fun compoundDao(): CompoundDao
    abstract fun userPathDao(): UserPathDao
    abstract fun walkingRouteDao(): WalkingRouteDao
    abstract fun walkingHistoryDao(): WalkingHistoryDao
    abstract fun gpsHistoryDao(): GpsHistoryDao
    abstract fun offlineMapPackageDao(): OfflineMapPackageDao
    abstract fun userSettingsDao(): UserSettingsDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "pointtracker.db")
                .fallbackToDestructiveMigration()
                .build()
                .also { instance = it }
        }
    }
}
