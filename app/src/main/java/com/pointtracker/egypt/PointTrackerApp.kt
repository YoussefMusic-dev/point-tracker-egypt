package com.pointtracker.egypt

import android.app.Application
import android.content.Context
import com.pointtracker.egypt.data.db.AppDatabase
import com.pointtracker.egypt.data.map.MapPackageRepository
import com.pointtracker.egypt.data.repo.AppRepository
import com.pointtracker.egypt.location.LocationEngine
import com.pointtracker.egypt.nav.NavigationController

class PointTrackerApp : Application() {

    lateinit var database: AppDatabase
        private set
    lateinit var repository: AppRepository
        private set
    lateinit var locationEngine: LocationEngine
        private set
    lateinit var mapPackages: MapPackageRepository
        private set
    lateinit var mapDataStore: com.pointtracker.egypt.data.map.MapDataStore
        private set
    lateinit var router: com.pointtracker.egypt.data.routing.PedestrianRouter
        private set
    lateinit var navigation: NavigationController
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        database = AppDatabase.get(this)
        repository = AppRepository(database, this)
        locationEngine = LocationEngine(this)
        mapPackages = MapPackageRepository(this, database)
        mapDataStore = com.pointtracker.egypt.data.map.MapDataStore(java.io.File(filesDir, "maps").apply { mkdirs() })
        router = com.pointtracker.egypt.data.routing.PedestrianRouter(mapDataStore)
        navigation = NavigationController()
    }

    companion object {
        @Volatile
        private var instance: PointTrackerApp? = null

        fun from(context: Context): PointTrackerApp =
            context.applicationContext as PointTrackerApp

        fun get(): PointTrackerApp = instance
            ?: throw IllegalStateException("Application not initialised")
    }
}
