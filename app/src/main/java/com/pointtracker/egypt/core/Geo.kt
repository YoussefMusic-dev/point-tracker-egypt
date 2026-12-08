package com.pointtracker.egypt.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geodesic helpers. Distances use the Vincenty inverse formula on the WGS84 ellipsoid
 * (sub-millimetre agreement with Karney for the short distances this app cares about),
 * with a haversine fallback for the rare non-convergent case.
 */
object Geo {
    const val EARTH_A = 6378137.0
    const val EARTH_F = 1.0 / 298.257223563
    const val EARTH_B = EARTH_A * (1.0 - EARTH_F)

    fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371008.8
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * asin(min(1.0, sqrt(a)))
    }

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (lat1 == lat2 && lon1 == lon2) return 0.0
        var u1 = atan2((1 - EARTH_F) * sin(Math.toRadians(lat1)), cos(Math.toRadians(lat1)))
        var u2 = atan2((1 - EARTH_F) * sin(Math.toRadians(lat2)), cos(Math.toRadians(lat2)))
        val l = Math.toRadians(normalizeLon(lon2 - lon1))
        var lambda = l
        var iter = 0
        val sinU1 = sin(u1); val cosU1 = cos(u1)
        val sinU2 = sin(u2); val cosU2 = cos(u2)
        var cosSqAlpha: Double
        var sinSigma: Double
        var cos2SigmaM: Double
        var cosSigma: Double
        var sigma: Double
        do {
            val sinLambda = sin(lambda)
            val cosLambda = cos(lambda)
            sinSigma = sqrt((cosU2 * sinLambda) * (cosU2 * sinLambda) +
                (cosU1 * sinU2 - sinU1 * cosU2 * cosLambda) * (cosU1 * sinU2 - sinU1 * cosU2 * cosLambda))
            if (sinSigma == 0.0) return 0.0
            cosSigma = sinU1 * sinU2 + cosU1 * cosU2 * cosLambda
            sigma = atan2(sinSigma, cosSigma)
            val sinAlpha = cosU1 * cosU2 * sinLambda / sinSigma
            cosSqAlpha = 1 - sinAlpha * sinAlpha
            cos2SigmaM = if (cosSqAlpha != 0.0) cosSigma - 2 * sinU1 * sinU2 / cosSqAlpha else 0.0
            val c = EARTH_F / 16 * cosSqAlpha * (4 + EARTH_F * (4 - 3 * cosSqAlpha))
            val lambdaPrev = lambda
            lambda = l + (1 - c) * EARTH_F * sinAlpha *
                (sigma + c * sinSigma * (cos2SigmaM + c * cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM)))
            if (abs(lambda - lambdaPrev) < 1e-12) break
            iter++
        } while (iter < 200)
        if (iter >= 200) return haversine(lat1, lon1, lat2, lon2)
        val uSq = cosSqAlpha * (EARTH_A * EARTH_A - EARTH_B * EARTH_B) / (EARTH_B * EARTH_B)
        val a = 1 + uSq / 16384 * (4096 + uSq * (-768 + uSq * (320 - 175 * uSq)))
        val b = uSq / 1024 * (256 + uSq * (-128 + uSq * (74 - 47 * uSq)))
        val deltaSigma = b * sinSigma * (cos2SigmaM + b / 4 *
            (cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM) -
                b / 6 * cos2SigmaM * (-3 + 4 * sinSigma * sinSigma) * (-3 + 4 * cos2SigmaM * cos2SigmaM)))
        return EARTH_B * a * (sigma - deltaSigma)
    }

    fun normalizeLon(lon: Double): Double {
        var l = lon
        while (l > 180) l -= 360
        while (l < -180) l += 360
        return l
    }

    fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(normalizeLon(lon2 - lon1))
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** Point at [distanceMeters] from (lat, lon) along [bearing]. */
    fun destination(lat: Double, lon: Double, bearing: Double, distanceMeters: Double): Pair<Double, Double> {
        val d = distanceMeters / EARTH_A
        val brg = Math.toRadians(bearing)
        val p1 = Math.toRadians(lat)
        val l1 = Math.toRadians(lon)
        val p2 = asin(sin(p1) * cos(d) + cos(p1) * sin(d) * cos(brg))
        val l2 = l1 + atan2(sin(brg) * sin(d) * cos(p1), cos(d) - sin(p1) * sin(p2))
        return Pair(Math.toDegrees(p2), normalizeLon(Math.toDegrees(l2)))
    }

    data class Projection(val t: Double, val distanceMeters: Double, val lat: Double, val lon: Double)

    /**
     * Projects point p onto segment a-b locally (planar approximation valid at walking scale),
     * returning the fraction along the segment, the perpendicular distance in metres, and the
     * projected coordinates.
     */
    fun projectOnSegment(
        pLat: Double, pLon: Double,
        aLat: Double, aLon: Double,
        bLat: Double, bLon: Double
    ): Projection {
        val cosLat = cos(Math.toRadians((aLat + bLat) / 2.0))
        val ax = 0.0
        val ay = 0.0
        val bx = (bLon - aLon) * cosLat
        val by = (bLat - aLat)
        val px = (pLon - aLon) * cosLat
        val py = (pLat - aLat)
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else ((px - ax) * dx + (py - ay) * dy) / len2
        val tc = max(0.0, min(1.0, t))
        val cx = ax + tc * dx
        val cy = ay + tc * dy
        val distDeg = sqrt((px - cx) * (px - cx) + (py - cy) * (py - cy))
        val distM = distDeg * 111319.49079327358
        val lat = aLat + tc * (bLat - aLat)
        val lon = aLon + tc * (bLon - aLon)
        return Projection(tc, distM, lat, lon)
    }

    /** Web-Mercator normalised Y for a latitude, 0..1 from north to south. */
    fun mercatorY(lat: Double): Double {
        val s = sin(Math.toRadians(lat.coerceIn(-85.05112878, 85.05112878)))
        return 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)
    }

    fun mercatorYToLat(y: Double): Double {
        val n = Math.PI * (1 - 2 * y)
        return Math.toDegrees(atan2(0.5 * (Math.exp(n) - Math.exp(-n)), 1.0))
    }

    /** Keeps a value a left-to-right run so Arabic text cannot reorder it. */
    private fun iso(text: String): String = "\u2066" + text + "\u2069"

    /** Distance text: one decimal under 10 m, whole metres to 999 m, km with metres above. */
    fun formatDistance(meters: Double?, oneDecimalUnder10: Boolean = true): String {
        if (meters == null || meters.isNaN()) return "--"
        return iso(when {
            meters < 10.0 -> if (oneDecimalUnder10)
                String.format(Locale.US, "%.1f m", meters)
            else
                String.format(Locale.US, "%.0f m", meters)
            meters < 1000.0 -> String.format(Locale.US, "%.0f m", meters)
            meters < 10000.0 -> String.format(Locale.US, "%.2f km", meters / 1000.0)
            else -> String.format(Locale.US, "%.1f km", meters / 1000.0)
        })
    }

    fun formatKmAndMeters(meters: Double): String {
        if (meters < 1000.0) return iso(String.format(Locale.US, "%.0f m", meters))
        val km = (meters / 1000.0).toInt()
        val rest = (meters - km * 1000.0).toInt()
        return iso("$km km $rest m")
    }

    /** Full precision coordinate text: 7 decimals is ~1.1 cm at the equator. */
    fun formatCoord(value: Double): String = String.format(Locale.US, "%.7f", value)

    fun formatLatLon(lat: Double, lon: Double): String =
        // Five decimals is about a metre, which is finer than the fix itself and short enough
        // to sit on one line in the Arabic header.
        iso(String.format(Locale.US, "%.5f, %.5f", lat, lon))

    fun formatAccuracy(meters: Float?): String =
        if (meters == null || meters <= 0f) "--" else iso(String.format(Locale.US, "±%.1f m", meters))

    fun formatDuration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        return iso(if (h > 0) String.format(Locale.US, "%d h %02d min", h, m) else String.format(Locale.US, "%d min", m))
    }
}
