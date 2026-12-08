package com.pointtracker.egypt.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** True when the interface is Arabic; provided by the theme so every screen recomposes on change. */
val LocalArabic = compositionLocalOf { false }

/**
 * Bilingual text helper. English is the default; Arabic is one setting away and every string in the
 * app goes through here, so nothing is left half translated.
 */
@Composable
fun tr(english: String, arabic: String): String = if (LocalArabic.current) arabic else english

fun trStatic(arabic: Boolean, english: String, arabicText: String): String =
    if (arabic) arabicText else english

private const val LRI = "\u2066"
private const val PDI = "\u2069"

/**
 * Wraps a value so an Arabic paragraph cannot reorder it. Coordinates, sizes and speeds are
 * left-to-right runs; without this the bidi algorithm puts the minus sign in the wrong place and
 * flips latitude and longitude around.
 */
fun ltr(text: String): String = LRI + text + PDI

/** A distance in the units the language on screen uses: km and m in English, كم and م in Arabic. */
@Composable
fun distanceText(meters: Double?, oneDecimalUnder10: Boolean = true): String {
    val base = com.pointtracker.egypt.core.Geo.formatDistance(meters, oneDecimalUnder10)
    return if (LocalArabic.current) base.replace(" km", " كم").replace(" m", " م") else base
}

/** The accuracy the phone reports, with the unit in the language on screen. */
@Composable
fun accuracyText(meters: Float?): String {
    val base = com.pointtracker.egypt.core.Geo.formatAccuracy(meters)
    return if (LocalArabic.current) base.replace(" m", " م") else base
}
