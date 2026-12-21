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
 * [ACCENT_ALT_HEX] and [LIGHT_ACCENT_ALT_HEX] are reserved strictly for the Home hero card
 * gradient and the ringing glow.
 */
object RiseupPalette {
    const val DARK_BACKGROUND_HEX = 0xFF0A100CL
    const val DARK_SURFACE_HEX = 0xFF111A14L
    const val DARK_SURFACE_HIGH_HEX = 0xFF18241CL
    const val DARK_OUTLINE_HEX = 0xFF25382CL
    const val DARK_TEXT_PRIMARY_HEX = 0xFFF0F7F2L
    const val DARK_TEXT_MUTED_HEX = 0xFF9BB2A3L
    const val DARK_ACCENT_HEX = 0xFF22C55EL
    const val DARK_ACCENT_ALT_HEX = 0xFFB6F23AL
    const val DARK_SUCCESS_HEX = 0xFF22C55EL
    const val DARK_DANGER_HEX = 0xFFFF5A5FL
    const val DARK_ON_ACCENT_HEX = 0xFF052E12L

    const val LIGHT_BACKGROUND_HEX = 0xFFF3F8F4L
    const val LIGHT_SURFACE_HEX = 0xFFFFFFFFL
    const val LIGHT_SURFACE_HIGH_HEX = 0xFFE8F0EAL
    const val LIGHT_OUTLINE_HEX = 0xFFCBD8CEL
    const val LIGHT_TEXT_PRIMARY_HEX = 0xFF0F1A13L
    const val LIGHT_TEXT_MUTED_HEX = 0xFF4B5F52L
    const val LIGHT_ACCENT_HEX = 0xFF15803DL
    const val LIGHT_ACCENT_ALT_HEX = 0xFF65A30DL
    const val LIGHT_SUCCESS_HEX = 0xFF15803DL
    const val LIGHT_DANGER_HEX = 0xFFD63D43L
    const val LIGHT_ON_ACCENT_HEX = 0xFFFFFFFFL

    const val ACCENT_HEX = DARK_ACCENT_HEX
    const val ACCENT_ALT_HEX = DARK_ACCENT_ALT_HEX
    const val SUCCESS_HEX = DARK_SUCCESS_HEX
    const val DANGER_HEX = DARK_DANGER_HEX
    const val ON_ACCENT_HEX = DARK_ON_ACCENT_HEX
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
    accent = Color(RiseupPalette.DARK_ACCENT_HEX),
    accentAlt = Color(RiseupPalette.DARK_ACCENT_ALT_HEX),
    success = Color(RiseupPalette.DARK_SUCCESS_HEX),
    danger = Color(RiseupPalette.DARK_DANGER_HEX),
    onAccent = Color(RiseupPalette.DARK_ON_ACCENT_HEX),
)

val RiseupLightColors = RiseupColors(
    background = Color(RiseupPalette.LIGHT_BACKGROUND_HEX),
    surface = Color(RiseupPalette.LIGHT_SURFACE_HEX),
    surfaceHigh = Color(RiseupPalette.LIGHT_SURFACE_HIGH_HEX),
    outline = Color(RiseupPalette.LIGHT_OUTLINE_HEX),
    textPrimary = Color(RiseupPalette.LIGHT_TEXT_PRIMARY_HEX),
    textMuted = Color(RiseupPalette.LIGHT_TEXT_MUTED_HEX),
    accent = Color(RiseupPalette.LIGHT_ACCENT_HEX),
    accentAlt = Color(RiseupPalette.LIGHT_ACCENT_ALT_HEX),
    success = Color(RiseupPalette.LIGHT_SUCCESS_HEX),
    danger = Color(RiseupPalette.LIGHT_DANGER_HEX),
    onAccent = Color(RiseupPalette.LIGHT_ON_ACCENT_HEX),
)

val LocalRiseupColors = staticCompositionLocalOf { RiseupDarkColors }
val LocalReduceMotion = staticCompositionLocalOf { false }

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
    val TimeLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 40.sp,
        lineHeight = 46.sp,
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
