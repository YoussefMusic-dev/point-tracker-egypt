package com.pointtracker.egypt.nav

import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.routing.RoutePoint
import com.pointtracker.egypt.data.routing.RouteResult
import com.pointtracker.egypt.location.LivePosition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max

data class NavigationDestination(
    val locationId: String?,
    val name: String,
    val lat: Double,
    val lon: Double
)

data class NavigationState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val destination: NavigationDestination? = null,
    val route: RouteResult? = null,
    val routeDistanceM: Double = 0.0,
    val remainingM: Double = 0.0,
    val walkedM: Double = 0.0,
    val straightToDestinationM: Double = 0.0,
    val progress: Float = 0f,
    val offRoute: Boolean = false,
    val deviations: Int = 0,
    val arrived: Boolean = false,
    val startedAt: Long = 0L,
    val elapsedMs: Long = 0L,
    val currentSpeedMps: Double = 0.0,
    /** The walk's own average speed so far: what the arrival time uses when the phone reads 0. */
    val averageSpeedMps: Double = 0.0,
    val etaSeconds: Long = 0L,
    val accuracyM: Float? = null,
    val recalculating: Boolean = false,
    val message: String? = null,
    val lastFix: LivePosition? = null
)

/**
 * Live navigation state: progress along the planned walking route, off-route detection, arrival,
 * and the numbers the main screen shows. It never derives remaining distance from the straight line
 * when a route exists; the straight line is carried separately so the two can never be confused.
 */
class NavigationController {

    private val _state = MutableStateFlow(NavigationState())
    val state: StateFlow<NavigationState> = _state.asStateFlow()

    private var lastFix: LivePosition? = null
    private var offRouteStreak = 0
    private var lastProjectionIndex = 0
    private var arrivalRadiusM = 25.0
    private var pauseAccumulatedMs = 0L
    private var pauseStartedAt = 0L
    private var lastWalkedFix: LivePosition? = null

    fun configureArrivalRadius(radiusM: Double) {
        arrivalRadiusM = radiusM.coerceIn(3.0, 500.0)
    }

    fun setDestination(destination: NavigationDestination, route: RouteResult?) {
        _state.value = NavigationState(
            active = route != null && route.ok,
            destination = destination,
            route = route,
            routeDistanceM = route?.distanceM ?: 0.0,
            remainingM = route?.distanceM ?: 0.0,
            straightToDestinationM = lastFix?.let {
                Geo.distanceMeters(it.lat, it.lon, destination.lat, destination.lon)
            } ?: 0.0,
            startedAt = System.currentTimeMillis(),
            message = route?.errorDetail
        )
        offRouteStreak = 0
        lastProjectionIndex = 0
        lastWalkedFix = null
    }

    fun updateRoute(route: RouteResult?) {
        val current = _state.value
        if (route == null || !route.ok) {
            _state.value = current.copy(recalculating = false, message = route?.errorDetail ?: "No route")
            return
        }
        _state.value = current.copy(
            route = route,
            routeDistanceM = route.distanceM,
            remainingM = route.distanceM,
            offRoute = false,
            recalculating = false,
            message = null
        )
        offRouteStreak = 0
        lastProjectionIndex = 0
    }

    fun stop() {
        _state.value = NavigationState()
        lastFix = null
        lastWalkedFix = null
        offRouteStreak = 0
        lastProjectionIndex = 0
    }

    fun pause() {
        if (!_state.value.active || _state.value.paused) return
        pauseStartedAt = System.currentTimeMillis()
        _state.value = _state.value.copy(paused = true)
    }

    fun resume() {
        if (!_state.value.paused) return
        if (pauseStartedAt > 0) pauseAccumulatedMs += System.currentTimeMillis() - pauseStartedAt
        pauseStartedAt = 0
        _state.value = _state.value.copy(paused = false)
    }

    /** Feeds one accepted fix. Returns true when the route should be recalculated. */
    fun onFix(position: LivePosition): Boolean {
        lastFix = position
        val current = _state.value
        val destination = current.destination
        val route = current.route
        val straight = destination?.let {
            Geo.distanceMeters(position.lat, position.lon, it.lat, it.lon)
        } ?: 0.0

        if (destination == null) {
            _state.value = current.copy(lastFix = position, accuracyM = position.accuracyM, straightToDestinationM = straight)
            return false
        }

        if (!current.active) {
            _state.value = current.copy(
                lastFix = position,
                accuracyM = position.accuracyM,
                straightToDestinationM = straight
            )
            return false
        }

        if (current.paused) {
            _state.value = current.copy(lastFix = position, accuracyM = position.accuracyM, straightToDestinationM = straight)
            return false
        }

        // walked distance accumulates from real accepted movement only
        var walked = current.walkedM
        val previous = lastWalkedFix
        if (previous != null) {
            val step = Geo.distanceMeters(previous.lat, previous.lon, position.lat, position.lon)
            if (step in 0.2..80.0) walked += step
        }
        lastWalkedFix = position

        var arrived = straight <= arrivalRadiusM
        var remaining = current.remainingM
        var offRoute = current.offRoute
        var shouldRecalc = false

        if (route != null && route.ok && route.points.size >= 2) {
            val projection = project(position, route.points)
            val alongM = projection.alongM
            remaining = (route.distanceM - alongM).coerceAtLeast(0.0)
            lastProjectionIndex = projection.segmentIndex
            val tolerance = max(18.0, position.accuracyM * 2.0)
            if (projection.offDistanceM > tolerance) {
                offRouteStreak++
                if (offRouteStreak >= 3) {
                    offRoute = true
                    shouldRecalc = true
                }
            } else {
                offRouteStreak = 0
                offRoute = false
            }
            if (remaining <= arrivalRadiusM) arrived = true
        }

        val elapsed = System.currentTimeMillis() - current.startedAt - pauseAccumulatedMs
        val speed = if (position.speedMps != null && position.speedMps > 0f) position.speedMps.toDouble() else current.currentSpeedMps
        // Standing still must not erase the arrival time: the phone reports 0 m/s whenever the
        // walker stops, which is exactly when a picture gets taken. Fall back to the walk's own
        // average speed, so the estimate keeps working and only resets if the walk never moved.
        val averageSpeed = if (elapsed > 5000 && walked > 5.0) walked / (elapsed / 1000.0) else 0.0
        val speedForEta = when {
            speed > 0.3 -> speed
            averageSpeed > 0.3 -> averageSpeed
            else -> 0.0
        }
        val eta = if (speedForEta > 0.0 && remaining > 1.0) (remaining / speedForEta).toLong() else 0L

        _state.value = current.copy(
            lastFix = position,
            accuracyM = position.accuracyM,
            straightToDestinationM = straight,
            walkedM = walked,
            remainingM = remaining,
            progress = if (current.routeDistanceM > 0) (1f - (remaining / current.routeDistanceM)).toFloat().coerceIn(0f, 1f) else 0f,
            offRoute = offRoute,
            deviations = current.deviations + if (shouldRecalc && !current.recalculating) 1 else 0,
            arrived = arrived,
            elapsedMs = elapsed,
            currentSpeedMps = speed,
            averageSpeedMps = averageSpeed,
            etaSeconds = eta,
            recalculating = shouldRecalc
        )
        if (shouldRecalc) offRouteStreak = 0
        return shouldRecalc
    }

    data class ProjectionResult(val alongM: Double, val offDistanceM: Double, val segmentIndex: Int)

    /** Distance along the polyline and perpendicular distance to it, measured geodesically. */
    fun project(position: LivePosition, points: List<RoutePoint>): ProjectionResult {
        var bestOff = Double.MAX_VALUE
        var bestAlong = 0.0
        var bestIndex = 0
        var cumulative = 0.0
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val segmentLength = Geo.distanceMeters(a.lat, a.lon, b.lat, b.lon)
            val proj = Geo.projectOnSegment(position.lat, position.lon, a.lat, a.lon, b.lat, b.lon)
            if (proj.distanceMeters < bestOff) {
                bestOff = proj.distanceMeters
                bestAlong = cumulative + segmentLength * proj.t
                bestIndex = i
            }
            cumulative += segmentLength
        }
        return ProjectionResult(bestAlong, bestOff, bestIndex)
    }

    fun current(): NavigationState = _state.value
}
