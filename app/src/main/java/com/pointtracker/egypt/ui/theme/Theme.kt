package com.pointtracker.egypt.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

val PointBlue = Color(0xFF0B5FA5)
val PointBlueDark = Color(0xFF0A4C84)
val PointTeal = Color(0xFF0E9F8E)
val PointAmber = Color(0xFFE0A100)
val PointRed = Color(0xFFD32F2F)
val PointGreen = Color(0xFF2E7D32)
val PointPurple = Color(0xFF6A1B9A)

val SurfaceLight = Color(0xFFF7F9FB)
val SurfaceDark = Color(0xFF11161C)

private val LightColors = lightColorScheme(
    primary = PointBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6F5),
    onPrimaryContainer = Color(0xFF04243F),
    secondary = PointTeal,
    onSecondary = Color.White,
    tertiary = PointAmber,
    background = SurfaceLight,
    onBackground = Color(0xFF15202B),
    surface = Color.White,
    onSurface = Color(0xFF15202B),
    surfaceVariant = Color(0xFFE6ECF2),
    onSurfaceVariant = Color(0xFF44525F),
    error = PointRed,
    outline = Color(0xFFB6C2CE)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FB6E6),
    onPrimary = Color(0xFF04243F),
    primaryContainer = Color(0xFF12456F),
    onPrimaryContainer = Color(0xFFD6E6F5),
    secondary = Color(0xFF63D3C2),
    onSecondary = Color(0xFF00332C),
    tertiary = Color(0xFFF0C24B),
    background = SurfaceDark,
    onBackground = Color(0xFFE3E9EF),
    surface = Color(0xFF18202A),
    onSurface = Color(0xFFE3E9EF),
    surfaceVariant = Color(0xFF26313C),
    onSurfaceVariant = Color(0xFFB8C4D0),
    error = Color(0xFFFF8A80),
    outline = Color(0xFF44525F)
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp)
)

@Composable
fun PointTrackerTheme(
    darkTheme: Boolean,
    arabic: Boolean,
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DarkColors else LightColors
    val context = LocalContext.current
    val activity = context as? Activity
    SideEffect {
        if (activity != null) {
            val window = activity.window
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !darkTheme
            window.statusBarColor = colors.background.toArgb()
        }
    }
    CompositionLocalProvider(
        LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
        com.pointtracker.egypt.ui.LocalArabic provides arabic
    ) {
        MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
    }
}

@Composable
fun defaultDark(): Boolean = isSystemInDarkTheme()

val CardCorner = 18.dp
