package com.pointtracker.egypt

import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.ui.components.headingArrowAngle
import com.pointtracker.egypt.ui.localizeUnits
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The unit follows the language on screen; the digits never change. The offline screen once read
 * "236 م" beside "2.03 km", so these pin both languages down.
 */
class UnitsTest {

    @Test
    fun englishKeepsLatinUnits() {
        assertEquals("236 m", localizeUnits("236 m", false))
        assertEquals("2.03 km", localizeUnits("2.03 km", false))
        assertEquals("0.1 m/s", localizeUnits("0.1 m/s", false))
    }

    @Test
    fun arabicUsesArabicUnits() {
        assertEquals("236 م", localizeUnits("236 m", true))
        assertEquals("2.03 كم", localizeUnits("2.03 km", true))
        assertEquals("0.1 م/ث", localizeUnits("0.1 m/s", true))
        assertEquals("12 كم/س", localizeUnits("12 km/h", true))
    }

    @Test
    fun theFormattersThemselvesStayLatin() {
        // what the exporters and the raw formatters emit never depends on the screen language
        val m = Geo.formatDistance(236.0).replace("\u2066", "").replace("\u2069", "")
        assertEquals("236 m", m)
        val acc = Geo.formatAccuracy(3.0f).replace("\u2066", "").replace("\u2069", "")
        assertEquals("±3.0 m", acc)
        assertEquals("±3.0 م", localizeUnits(acc, true))
    }

    @Test
    fun theHeadingArrowPointsWhereItShould() {
        // on the map: the phone's own bearing
        assertEquals(45f, headingArrowAngle(45f, true, 100f, 100f), 0.01f)
        // off the map: towards the position, clockwise from north
        assertEquals(90f, headingArrowAngle(0f, false, 50f, 0f), 0.01f)    // due east
        assertEquals(180f, headingArrowAngle(0f, false, 0f, 50f), 0.01f)   // due south
        assertEquals(0f, headingArrowAngle(0f, false, 0f, -50f), 0.01f)    // due north
        assertEquals(270f, headingArrowAngle(0f, false, -50f, 0f), 0.01f)  // due west
    }
}
