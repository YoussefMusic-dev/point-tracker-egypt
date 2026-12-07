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
