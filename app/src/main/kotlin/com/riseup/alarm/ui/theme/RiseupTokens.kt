package com.riseup.alarm.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Exact hex palette constants shared by Compose themes and JVM unit tests.
 * [ACCENT_ALT_HEX] is reserved strictly for the Home hero card and the ringing screen.
 */
object RiseupPalette {
    const val DARK_BACKGROUND_HEX = 0xFF0B0D12L
    const val DARK_SURFACE_HEX = 0xFF14171FL
    const val DARK_SURFACE_HIGH_HEX = 0xFF1B1F2AL
    const val DARK_OUTLINE_HEX = 0xFF2A2F3CL
    const val DARK_TEXT_PRIMARY_HEX = 0xFFF2F4F8L
    const val DARK_TEXT_MUTED_HEX = 0xFF9AA3B2L

    const val LIGHT_BACKGROUND_HEX = 0xFFF5F6F8L
    const val LIGHT_SURFACE_HEX = 0xFFFFFFFFL
    const val LIGHT_SURFACE_HIGH_HEX = 0xFFECEFF4L
    const val LIGHT_OUTLINE_HEX = 0xFFD5DAE3L
    const val LIGHT_TEXT_PRIMARY_HEX = 0xFF0B0D12L
    const val LIGHT_TEXT_MUTED_HEX = 0xFF525B6BL

    const val ACCENT_HEX = 0xFFFF6A3DL
    const val ACCENT_ALT_HEX = 0xFFFFB347L
    const val SUCCESS_HEX = 0xFF3DF2C0L
    const val DANGER_HEX = 0xFFFF4D5EL
    const val ON_ACCENT_HEX = 0xFF0B0D12L
}

@Immutable
data class RiseupColors(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val outline: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val accent: Color,
    /** Reserved strictly for the Home hero card and the ringing screen. */
    val accentAlt: Color,
    val success: Color,
    val danger: Color,
    val onAccent: Color,
)

val RiseupDarkColors = RiseupColors(
    background = Color(RiseupPalette.DARK_BACKGROUND_HEX),
    surface = Color(RiseupPalette.DARK_SURFACE_HEX),
    surfaceHigh = Color(RiseupPalette.DARK_SURFACE_HIGH_HEX),
    outline = Color(RiseupPalette.DARK_OUTLINE_HEX),
    textPrimary = Color(RiseupPalette.DARK_TEXT_PRIMARY_HEX),
    textMuted = Color(RiseupPalette.DARK_TEXT_MUTED_HEX),
    accent = Color(RiseupPalette.ACCENT_HEX),
    accentAlt = Color(RiseupPalette.ACCENT_ALT_HEX),
    success = Color(RiseupPalette.SUCCESS_HEX),
    danger = Color(RiseupPalette.DANGER_HEX),
    onAccent = Color(RiseupPalette.ON_ACCENT_HEX),
)

val RiseupLightColors = RiseupColors(
    background = Color(RiseupPalette.LIGHT_BACKGROUND_HEX),
    surface = Color(RiseupPalette.LIGHT_SURFACE_HEX),
    surfaceHigh = Color(RiseupPalette.LIGHT_SURFACE_HIGH_HEX),
    outline = Color(RiseupPalette.LIGHT_OUTLINE_HEX),
    textPrimary = Color(RiseupPalette.LIGHT_TEXT_PRIMARY_HEX),
    textMuted = Color(RiseupPalette.LIGHT_TEXT_MUTED_HEX),
    accent = Color(RiseupPalette.ACCENT_HEX),
    accentAlt = Color(RiseupPalette.ACCENT_ALT_HEX),
    success = Color(RiseupPalette.SUCCESS_HEX),
    danger = Color(RiseupPalette.DANGER_HEX),
    onAccent = Color(RiseupPalette.ON_ACCENT_HEX),
)

val LocalRiseupColors = staticCompositionLocalOf { RiseupDarkColors }

object RiseupSpacing {
    val Space4 = 4.dp
    val Space8 = 8.dp
    val Space12 = 12.dp
    val Space16 = 16.dp
    val Space24 = 24.dp
    val Space32 = 32.dp
}

object RiseupRadii {
    val Small = 12.dp
    val Medium = 20.dp
    val Large = 28.dp
}

val RiseupShapes = Shapes(
    extraSmall = RoundedCornerShape(RiseupRadii.Small),
    small = RoundedCornerShape(RiseupRadii.Small),
    medium = RoundedCornerShape(RiseupRadii.Medium),
    large = RoundedCornerShape(RiseupRadii.Large),
    extraLarge = RoundedCornerShape(RiseupRadii.Large),
)

object RiseupTypeScale {
    val Display = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 72.sp,
        lineHeight = 80.sp,
        fontFeatureSettings = "tnum",
    )
    val Title = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    )
    val Body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    )
    val Label = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
}

/**
 * All Material 3 typography slots intentionally map onto the 4 Riseup sizes (72, 22, 16, 12 sp).
 */
val RiseupTypography = Typography(
    displayLarge = RiseupTypeScale.Display,
    displayMedium = RiseupTypeScale.Display,
    displaySmall = RiseupTypeScale.Display,
    headlineLarge = RiseupTypeScale.Title,
    headlineMedium = RiseupTypeScale.Title,
    headlineSmall = RiseupTypeScale.Title,
    titleLarge = RiseupTypeScale.Title,
    titleMedium = RiseupTypeScale.Title,
    titleSmall = RiseupTypeScale.Body,
    bodyLarge = RiseupTypeScale.Body,
    bodyMedium = RiseupTypeScale.Body,
    bodySmall = RiseupTypeScale.Label,
    labelLarge = RiseupTypeScale.Label,
    labelMedium = RiseupTypeScale.Label,
    labelSmall = RiseupTypeScale.Label,
)
