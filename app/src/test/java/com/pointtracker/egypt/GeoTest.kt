package com.pointtracker.egypt

import com.pointtracker.egypt.core.Geo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {

    @Test
    fun equatorDegreeMatchesWgs84() {
        val d = Geo.distanceMeters(0.0, 0.0, 0.0, 1.0)
        assertEquals(111_319.49, d, 1.0)
    }

    @Test
    fun meridianDegreeMatchesWgs84() {
        val d = Geo.distanceMeters(0.0, 0.0, 1.0, 0.0)
        assertEquals(110_574.39, d, 1.0)
    }

    @Test
    fun distanceIsSymmetric() {
        val a = Geo.distanceMeters(30.0444, 31.2357, 30.04441, 31.23571)
        val b = Geo.distanceMeters(30.04441, 31.23571, 30.0444, 31.2357)
        assertEquals(a, b, 1e-6)
    }

    @Test
    fun oneCentimetreIsResolved() {
        // 1e-7 degrees of latitude is about 1.1 cm; the point of the app is that this stays visible.
        val d = Geo.distanceMeters(30.0, 31.0, 30.0000001, 31.0)
        assertTrue("expected about 1.1 cm, got $d", d > 0.010 && d < 0.012)
    }

    @Test
    fun zeroDistanceForIdenticalPoints() {
        assertEquals(0.0, Geo.distanceMeters(30.0, 31.0, 30.0, 31.0), 0.0)
    }

    @Test
    fun twoNearbyPointsStayDistinct() {
        // 5 metres apart, the case the user cares about: identity of two stored points.
        val lat = 30.0444
        val lon = 31.2357
        val (lat2, lon2) = Geo.destination(lat, lon, 90.0, 5.0)
        val d = Geo.distanceMeters(lat, lon, lat2, lon2)
        assertEquals(5.0, d, 0.05)
        assertTrue("coordinates must not collapse", lat2 != lat || lon2 != lon)
    }

    @Test
    fun bearingRoundTrip() {
        val (lat, lon) = Geo.destination(30.0, 31.0, 45.0, 100.0)
        assertEquals(45.0, Geo.bearingDeg(30.0, 31.0, lat, lon), 0.01)
    }

    /** Display strings carry bidi isolate marks so Arabic cannot reorder them; compare the text itself. */
    private fun visible(text: String): String = text.replace("\u2066", "").replace("\u2069", "")

    @Test
    fun formatDistanceBands() {
        assertEquals("5.2 m", visible(Geo.formatDistance(5.234)))
        assertEquals("5 m", visible(Geo.formatDistance(5.234, oneDecimalUnder10 = false)))
        assertEquals("999 m", visible(Geo.formatDistance(999.4)))
        assertEquals("1.23 km", visible(Geo.formatDistance(1234.5)))
        assertEquals("12.3 km", visible(Geo.formatDistance(12345.0)))
        assertEquals("--", Geo.formatDistance(null))
    }

    @Test
    fun displayValuesAreIsolatedFromArabicDirection() {
        val text = Geo.formatLatLon(30.1234568, 31.2357000)
        assertEquals("\u2066", text.substring(0, 1))
        assertEquals("\u2069", text.substring(text.length - 1))
        assertEquals("30.12346, 31.23570", visible(text))
        assertEquals("±5.0 m", visible(Geo.formatAccuracy(5.0f)))
        assertEquals("5 m", visible(Geo.formatKmAndMeters(5.0)))
        assertEquals("2 min", visible(Geo.formatDuration(120)))
    }

    @Test
    fun exportsKeepSevenDecimalsAndTheHeaderShowsFive() {
        // exports carry full precision; the header shows about a metre so both points fit one line
        assertEquals("30.1234568", Geo.formatCoord(30.123456789))
        assertEquals("31.23570", visible(Geo.formatLatLon(31.2357, 31.2357)).substring(10))
    }

    @Test
    fun projectionOntoSegment() {
        val p = Geo.projectOnSegment(30.0005, 31.0, 30.0, 31.0, 30.001, 31.0)
        assertEquals(0.5, p.t, 0.01)
        assertEquals(30.0005, p.lat, 1e-9)
        assertTrue("perpendicular distance should be near zero, got ${p.distanceMeters}", p.distanceMeters < 0.5)
    }

    @Test
    fun mercatorRoundTrip() {
        val y = Geo.mercatorY(30.0444)
        assertEquals(30.0444, Geo.mercatorYToLat(y), 1e-9)
    }
}
