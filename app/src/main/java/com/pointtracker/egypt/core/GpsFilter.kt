package com.pointtracker.egypt.core

import kotlin.math.abs
import kotlin.math.max

/** A single accepted or rejected location fix, kept so the app can explain its own filtering. */
data class FixSample(
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val timestampMs: Long,
    val speedMps: Float?,
    val bearingDeg: Float?,
    val altitudeM: Double?,
    val provider: String,
    val accepted: Boolean,
    val rejectReason: String?
)

/**
 * Noise handling for the live track.
 *
 * Rules the app lives by: the raw fix is always recorded, the filtered position is a separate
 * value used for display and progress, saved locations are never altered, and nothing is ever
 * averaged so aggressively that two nearby places collapse into one.
 */
class GpsFilter(
    private val maxSpeedMps: Double = 4.5,
    private val jumpAllowanceMeters: Double = 15.0
) {
    private var lastAccepted: FixSample? = null
    private var stationarySinceMs: Long? = null

    fun reset() {
        lastAccepted = null
        stationarySinceMs = null
    }

    fun lastAccepted(): FixSample? = lastAccepted

    /**
     * Returns the accepted flag and reason. A fix is rejected only when it is physically
     * implausible (implied speed above the limit beyond the reported accuracy) or when a worse
     * fix arrives within a very short window of a better one at nearly the same place.
     */
    fun evaluate(sample: FixSample): Pair<Boolean, String?> {
        val prev = lastAccepted
        if (sample.accuracyM <= 0f || sample.accuracyM > 2000f) {
            return Pair(false, "accuracy_unusable")
        }
        if (prev == null) {
            lastAccepted = sample
            return Pair(true, null)
        }
        val dtSec = max(0.001, (sample.timestampMs - prev.timestampMs) / 1000.0)
        val dist = Geo.distanceMeters(prev.lat, prev.lon, sample.lat, sample.lon)
        val impliedSpeed = dist / dtSec
        val tolerance = sample.accuracyM + prev.accuracyM + jumpAllowanceMeters
        if (dist > tolerance && impliedSpeed > maxSpeedMps) {
            return Pair(false, "jump")
        }
        if (dist < 0.4 && sample.accuracyM > prev.accuracyM + 6f && dtSec < 3.0) {
            return Pair(false, "worse_fix")
        }
        lastAccepted = sample
        return Pair(true, null)
    }

    /**
     * Confidence that two coordinates separated by [separationMeters] are actually different
     * places given the current horizontal accuracy. Purely arithmetic, no invented precision.
     */
    fun separationConfidence(separationMeters: Double, accuracyM: Float?): SeparationConfidence {
        val acc = accuracyM?.toDouble() ?: return SeparationConfidence.UNKNOWN
        if (acc <= 0.0) return SeparationConfidence.UNKNOWN
        val ratio = separationMeters / acc
        return when {
            ratio >= 2.0 -> SeparationConfidence.HIGH
            ratio >= 1.0 -> SeparationConfidence.MEDIUM
            ratio >= 0.5 -> SeparationConfidence.LOW
            else -> SeparationConfidence.UNRELIABLE
        }
    }

    /** Stationary detection from speed and displacement, used for track simplification only. */
    fun updateStationary(sample: FixSample): Boolean {
        val speed = sample.speedMps
        val still = (speed != null && speed < 0.35f) || sample.accuracyM > 25f
        stationarySinceMs = if (still) (stationarySinceMs ?: sample.timestampMs) else null
        return still
    }

    fun isStationaryLong(nowMs: Long, thresholdMs: Long = 8000): Boolean {
        val since = stationarySinceMs ?: return false
        return abs(nowMs - since) >= thresholdMs
    }
}

enum class SeparationConfidence { HIGH, MEDIUM, LOW, UNRELIABLE, UNKNOWN }
