package com.pointtracker.egypt.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.pointtracker.egypt.core.FixSample
import com.pointtracker.egypt.core.GpsFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LivePosition(
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val altitudeM: Double?,
    val speedMps: Float?,
    val bearingDeg: Float?,
    val timestampMs: Long,
    val provider: String,
    val isMock: Boolean
)

data class LocationState(
    val permissionGranted: Boolean = false,
    val tracking: Boolean = false,
    val live: LivePosition? = null,
    val displayed: LivePosition? = null,
    val frozen: Boolean = false,
    val acceptedCount: Long = 0,
    val rejectedCount: Long = 0,
    val lastRejectReason: String? = null,
    val satellitesUsed: Int = 0,
    val satellitesVisible: Int = 0,
    val engine: String = "idle",
    /** Why the position is not what it should be, as a code the screen turns into words. */
    val notice: LocationNotice? = null
)

/** Everything the map screen has to be able to say about the position, in either language. */
enum class LocationNotice {
    PERMISSION_MISSING,
    FUSED_FALLBACK,
    NO_PROVIDER,
    GPS_OFF,
    LISTENER_FAILED,
    GPS_JUMP_IGNORED,
    MOCK_LOCATION
}

/**
 * Live GPS acquisition.
 *
 * The fused provider is used when the device has Google Play services, with a direct
 * GPS_PROVIDER listener running alongside it as the fallback and as the source of satellite counts.
 * Every raw fix is handed to the recorder; the filtered position is only what the screen shows.
 * A mock provider fix is never presented as a real GPS position.
 */
class LocationEngine(private val context: Context) {

    private val _state = MutableStateFlow(LocationState())
    val state: StateFlow<LocationState> = _state.asStateFlow()

    private val filter = GpsFilter()
    private var fused: FusedLocationProviderClient? = null
    private var fusedCallback: LocationCallback? = null
    private var managerListener: LocationListener? = null
    private var gnssCallback: GnssStatus.Callback? = null
    private val locationManager: LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private var intervalMs: Long = 1000
    private var minDistanceM: Float = 0f
    private var precisionMode: Boolean = false
    private var maxSpeedMps: Double = 4.5

    var onFixRecorded: ((FixSample) -> Unit)? = null

    private var frozenPosition: LivePosition? = null

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasFinePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun start(intervalMs: Long = 1000, minDistanceM: Float = 0f, precisionMode: Boolean = false, maxSpeedMps: Double = 4.5) {
        if (!hasPermission()) {
            _state.value = _state.value.copy(permissionGranted = false, tracking = false, notice = LocationNotice.PERMISSION_MISSING)
            return
        }
        this.intervalMs = intervalMs.coerceIn(500, 60_000)
        this.minDistanceM = minDistanceM
        this.precisionMode = precisionMode
        this.maxSpeedMps = maxSpeedMps
        _state.value = _state.value.copy(permissionGranted = true, tracking = true, notice = null)

        startGnssStatus()
        startFused()
        startPlatformFallback()
    }

    @SuppressLint("MissingPermission")
    private fun startFused() {
        if (fusedCallback != null) return
        val client = try {
            LocationServices.getFusedLocationProviderClient(context)
        } catch (_: Throwable) {
            null
        }
        if (client == null) {
            _state.value = _state.value.copy(engine = "platform")
            return
        }
        fused = client
        val priority = if (precisionMode) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_HIGH_ACCURACY
        val request = LocationRequest.Builder(priority, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs)
            .setMinUpdateDistanceMeters(minDistanceM)
            .setWaitForAccurateLocation(false)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { handleLocation(it, "fused") }
            }
        }
        fusedCallback = callback
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            _state.value = _state.value.copy(engine = "fused+gps")
        } catch (t: Throwable) {
            _state.value = _state.value.copy(engine = "platform", notice = LocationNotice.FUSED_FALLBACK)
        }
        try {
            client.lastLocation.addOnSuccessListener { loc -> loc?.let { handleLocation(it, "fused") } }
        } catch (_: Throwable) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun startPlatformFallback() {
        val lm = locationManager ?: return
        if (managerListener != null) return
        if (!lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
            _state.value = _state.value.copy(notice = LocationNotice.NO_PROVIDER)
            return
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = handleLocation(location, location.provider ?: "gps")
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {
                _state.value = _state.value.copy(notice = LocationNotice.GPS_OFF)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
        }
        managerListener = listener
        try {
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                intervalMs,
                minDistanceM,
                listener,
                Looper.getMainLooper()
            )
            lm.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER,
                5000L,
                0f,
                listener,
                Looper.getMainLooper()
            )
        } catch (t: Throwable) {
            _state.value = _state.value.copy(notice = LocationNotice.LISTENER_FAILED)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGnssStatus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val lm = locationManager ?: return
        if (gnssCallback != null) return
        val callback = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                var visible = 0
                var used = 0
                for (i in 0 until status.satelliteCount) {
                    visible++
                    if (status.usedInFix(i)) used++
                }
                _state.value = _state.value.copy(satellitesVisible = visible, satellitesUsed = used)
            }
        }
        gnssCallback = callback
        try {
            lm.registerGnssStatusCallback(callback, null)
        } catch (_: Throwable) {
        }
    }

    fun stop() {
        try {
            fusedCallback?.let { cb -> fused?.removeLocationUpdates(cb) }
        } catch (_: Throwable) {
        }
        fusedCallback = null
        try {
            managerListener?.let { l -> locationManager?.removeUpdates(l) }
        } catch (_: Throwable) {
        }
        managerListener = null
        try {
            gnssCallback?.let { c -> locationManager?.unregisterGnssStatusCallback(c) }
        } catch (_: Throwable) {
        }
        gnssCallback = null
        _state.value = _state.value.copy(tracking = false, engine = "idle")
    }

    private fun handleLocation(location: Location, source: String) {
        val position = LivePosition(
            lat = location.latitude,
            lon = location.longitude,
            accuracyM = if (location.hasAccuracy()) location.accuracy else 0f,
            altitudeM = if (location.hasAltitude()) location.altitude else null,
            speedMps = if (location.hasSpeed()) location.speed else null,
            bearingDeg = LocationProbe.bearingDegOverride ?: if (location.hasBearing()) location.bearing else null,
            timestampMs = if (location.time > 0) location.time else System.currentTimeMillis(),
            provider = location.provider ?: source,
            isMock = isMock(location)
        )
        val sample = FixSample(
            lat = position.lat,
            lon = position.lon,
            accuracyM = position.accuracyM,
            timestampMs = position.timestampMs,
            speedMps = position.speedMps,
            bearingDeg = position.bearingDeg,
            altitudeM = position.altitudeM,
            provider = position.provider,
            accepted = true,
            rejectReason = null
        )
        val (accepted, reason) = filter.evaluate(sample)
        val recorded = sample.copy(accepted = accepted, rejectReason = reason)
        onFixRecorded?.invoke(recorded)

        val current = _state.value
        if (!accepted) {
            _state.value = current.copy(
                rejectedCount = current.rejectedCount + 1,
                lastRejectReason = reason,
                notice = if (reason == "jump") LocationNotice.GPS_JUMP_IGNORED else current.notice
            )
            return
        }
        filter.updateStationary(recorded)
        val displayed = frozenPosition ?: position
        _state.value = current.copy(
            live = position,
            displayed = displayed,
            acceptedCount = current.acceptedCount + 1,
            lastRejectReason = null,
            notice = if (position.isMock) LocationNotice.MOCK_LOCATION else null
        )
    }

    private fun isMock(location: Location): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) location.isMock else {
            @Suppress("DEPRECATION")
            location.isFromMockProvider
        }
    }

    fun freezePointA() {
        frozenPosition = _state.value.displayed
        _state.value = _state.value.copy(frozen = frozenPosition != null)
    }

    fun unfreezePointA() {
        frozenPosition = null
        _state.value = _state.value.copy(frozen = false, displayed = _state.value.live)
    }

    /** Point A as the rest of the app should treat it: live unless the user froze it. */
    fun pointA(): LivePosition? = _state.value.displayed

    fun liveFix(): LivePosition? = _state.value.live

    fun currentFilter(): GpsFilter = filter
}
