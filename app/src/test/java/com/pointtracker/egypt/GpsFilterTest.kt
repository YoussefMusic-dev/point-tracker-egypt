package com.pointtracker.egypt

import com.pointtracker.egypt.core.FixSample
import com.pointtracker.egypt.core.GpsFilter
import com.pointtracker.egypt.core.SeparationConfidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsFilterTest {

    private fun fix(
        lat: Double,
        lon: Double,
        accuracy: Float,
        ts: Long,
        speed: Float? = null
    ) = FixSample(
        lat = lat,
        lon = lon,
        accuracyM = accuracy,
        timestampMs = ts,
        speedMps = speed,
        bearingDeg = null,
        altitudeM = null,
        provider = "gps",
        accepted = true,
        rejectReason = null
    )

    @Test
    fun firstFixIsAccepted() {
        val filter = GpsFilter()
        val (ok, reason) = filter.evaluate(fix(30.0, 31.0, 8f, 1_000))
        assertTrue(ok)
        assertNull(reason)
    }

    @Test
    fun unusableAccuracyIsRejected() {
        val filter = GpsFilter()
        val (ok, reason) = filter.evaluate(fix(30.0, 31.0, 0f, 1_000))
        assertFalse(ok)
        assertEquals("accuracy_unusable", reason)
    }

    @Test
    fun absurdAccuracyIsRejected() {
        val filter = GpsFilter()
        val (ok, _) = filter.evaluate(fix(30.0, 31.0, 2500f, 1_000))
        assertFalse(ok)
    }

    @Test
    fun impossibleJumpIsRejected() {
        val filter = GpsFilter()
        filter.evaluate(fix(30.0, 31.0, 5f, 0))
        // about 111 m in one second: 111 m/s, far past the 4.5 m/s limit
        val (ok, reason) = filter.evaluate(fix(30.001, 31.0, 5f, 1_000))
        assertFalse(ok)
        assertEquals("jump", reason)
    }

    @Test
    fun normalWalkIsAccepted() {
        val filter = GpsFilter()
        filter.evaluate(fix(30.0, 31.0, 5f, 0))
        // about 1.4 m in one second
        val (ok, _) = filter.evaluate(fix(30.0000126, 31.0, 5f, 1_000))
        assertTrue(ok)
    }

    @Test
    fun jumpWithinAccuracyToleranceIsAccepted() {
        val filter = GpsFilter()
        filter.evaluate(fix(30.0, 31.0, 30f, 0))
        // 20 m in one second, but the reported accuracy alone allows 30 m
        val (ok, _) = filter.evaluate(fix(30.00018, 31.0, 30f, 1_000))
        assertTrue(ok)
    }

    @Test
    fun worseFixAtSameSpotIsRejected() {
        val filter = GpsFilter()
        filter.evaluate(fix(30.0, 31.0, 5f, 0))
        val (ok, reason) = filter.evaluate(fix(30.0, 31.0, 20f, 1_000))
        assertFalse(ok)
        assertEquals("worse_fix", reason)
    }

    @Test
    fun separationConfidenceBands() {
        val filter = GpsFilter()
        assertEquals(SeparationConfidence.HIGH, filter.separationConfidence(20.0, 5f))
        assertEquals(SeparationConfidence.MEDIUM, filter.separationConfidence(5.0, 5f))
        assertEquals(SeparationConfidence.LOW, filter.separationConfidence(3.0, 5f))
        assertEquals(SeparationConfidence.UNRELIABLE, filter.separationConfidence(1.0, 5f))
        assertEquals(SeparationConfidence.UNKNOWN, filter.separationConfidence(5.0, null))
        assertEquals(SeparationConfidence.UNKNOWN, filter.separationConfidence(5.0, 0f))
    }

    @Test
    fun fiveMetreSeparationIsNeverCalledHighConfidenceAtPhoneAccuracy() {
        // The honest display rule: at 8 m accuracy, 5 m apart is not a confident separation.
        val filter = GpsFilter()
        val confidence = filter.separationConfidence(5.0, 8f)
        assertTrue(confidence != SeparationConfidence.HIGH)
    }

    @Test
    fun stationaryDetection() {
        val filter = GpsFilter()
        assertTrue(filter.updateStationary(fix(30.0, 31.0, 5f, 0, speed = 0.1f)))
        assertTrue(filter.isStationaryLong(9_000))
        assertFalse(filter.updateStationary(fix(30.0, 31.0, 5f, 10_000, speed = 1.4f)))
        assertFalse(filter.isStationaryLong(20_000))
    }

    @Test
    fun resetClearsState() {
        val filter = GpsFilter()
        filter.evaluate(fix(30.0, 31.0, 5f, 0))
        filter.reset()
        assertNull(filter.lastAccepted())
    }
}
