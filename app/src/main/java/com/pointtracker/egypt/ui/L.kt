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

/**
 * Puts the unit into the language on screen. Only the unit moves: the digits, the decimal point
 * and the sign are the same run in both languages, so a value never changes meaning with the
 * language. The longer units are replaced first so " m/s" is not caught by " m".
 */
fun localizeUnits(base: String, arabic: Boolean): String =
    if (!arabic) base
    else base
        .replace(" km/h", " كم/س")
        .replace(" m/s", " م/ث")
        .replace(" km", " كم")
        .replace(" m", " م")

/** A distance in the units the language on screen uses: km and m in English, كم and م in Arabic. */
@Composable
fun distanceText(meters: Double?, oneDecimalUnder10: Boolean = true): String =
    localizeUnits(com.pointtracker.egypt.core.Geo.formatDistance(meters, oneDecimalUnder10), LocalArabic.current)

/** The accuracy the phone reports, with the unit in the language on screen. */
@Composable
fun accuracyText(meters: Float?): String =
    localizeUnits(com.pointtracker.egypt.core.Geo.formatAccuracy(meters), LocalArabic.current)

/** Speed with the unit in the language on screen. */
@Composable
fun speedText(mps: Double): String =
    localizeUnits(String.format(java.util.Locale.US, "%.1f m/s", mps), LocalArabic.current)
