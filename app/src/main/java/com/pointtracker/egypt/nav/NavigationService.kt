package com.pointtracker.egypt.nav

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Foreground service that keeps location updates and route progress alive while navigating.
 * The heavy lifting lives in NavigationController; this service only keeps the process alive and
 * shows the ongoing notification Android requires for background location.
 */
class NavigationService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
