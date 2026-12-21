package com.riseup.alarm.ui.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

class RiseupContrastTest {

    @Test
    fun textPrimaryOnBackground_meetsAaaThreshold() {
        val darkRatio = contrastRatio(
            RiseupPalette.DARK_TEXT_PRIMARY_HEX,
            RiseupPalette.DARK_BACKGROUND_HEX,
        )
        val lightRatio = contrastRatio(
            RiseupPalette.LIGHT_TEXT_PRIMARY_HEX,
            RiseupPalette.LIGHT_BACKGROUND_HEX,
        )
        println(String.format("Dark textPrimary (#F0F7F2) on background (#0A100C): %.2f:1", darkRatio))
        println(String.format("Light textPrimary (#0F1A13) on background (#F3F8F4): %.2f:1", lightRatio))
        assertTrue("Dark textPrimary/background $darkRatio < 7.0", darkRatio >= 7.0)
        assertTrue("Light textPrimary/background $lightRatio < 7.0", lightRatio >= 7.0)
    }

    @Test
    fun textMutedOnSurface_meetsWcagAa() {
        val darkRatio = contrastRatio(
            RiseupPalette.DARK_TEXT_MUTED_HEX,
            RiseupPalette.DARK_SURFACE_HEX,
        )
        val lightRatio = contrastRatio(
            RiseupPalette.LIGHT_TEXT_MUTED_HEX,
            RiseupPalette.LIGHT_SURFACE_HEX,
        )
        println(String.format("Dark textMuted (#9BB2A3) on surface (#111A14): %.2f:1", darkRatio))
        println(String.format("Light textMuted (#4B5F52) on surface (#FFFFFF): %.2f:1", lightRatio))
        assertTrue("Dark textMuted/surface $darkRatio < 4.5", darkRatio >= 4.5)
        assertTrue("Light textMuted/surface $lightRatio < 4.5", lightRatio >= 4.5)
    }

    @Test
    fun onAccentOnAccent_meetsWcagAaInBothThemes() {
        val darkRatio = contrastRatio(
            RiseupPalette.DARK_ON_ACCENT_HEX,
            RiseupPalette.DARK_ACCENT_HEX,
        )
        val lightRatio = contrastRatio(
            RiseupPalette.LIGHT_ON_ACCENT_HEX,
            RiseupPalette.LIGHT_ACCENT_HEX,
        )
        val darkAltRatio = contrastRatio(
            RiseupPalette.DARK_ON_ACCENT_HEX,
            RiseupPalette.DARK_ACCENT_ALT_HEX,
        )
        val lightAltRatio = contrastRatio(
            RiseupPalette.LIGHT_ON_ACCENT_HEX,
            RiseupPalette.LIGHT_ACCENT_ALT_HEX,
        )
        println(String.format("Dark onAccent (#052E12) on accent (#22C55E): %.2f:1", darkRatio))
        println(String.format("Light onAccent (#FFFFFF) on accent (#15803D): %.2f:1", lightRatio))
        println(String.format("Dark onAccent (#052E12) on accentAlt (#B6F23A): %.2f:1 (info)", darkAltRatio))
        println(String.format("Light onAccent (#FFFFFF) on accentAlt (#65A30D): %.2f:1 (info)", lightAltRatio))
        assertTrue("Dark onAccent/accent $darkRatio < 4.5", darkRatio >= 4.5)
        assertTrue("Light onAccent/accent $lightRatio < 4.5", lightRatio >= 4.5)
    }

    @Test
    fun accentAndDangerOnBackground_meetUiContrastThreshold() {
        val darkAccent = contrastRatio(
            RiseupPalette.DARK_ACCENT_HEX,
            RiseupPalette.DARK_BACKGROUND_HEX,
        )
        val lightAccent = contrastRatio(
            RiseupPalette.LIGHT_ACCENT_HEX,
            RiseupPalette.LIGHT_BACKGROUND_HEX,
        )
        val darkDanger = contrastRatio(
            RiseupPalette.DARK_DANGER_HEX,
            RiseupPalette.DARK_BACKGROUND_HEX,
        )
        val lightDanger = contrastRatio(
            RiseupPalette.LIGHT_DANGER_HEX,
            RiseupPalette.LIGHT_BACKGROUND_HEX,
        )
        println(String.format("Dark accent (#22C55E) on background (#0A100C): %.2f:1", darkAccent))
        println(String.format("Light accent (#15803D) on background (#F3F8F4): %.2f:1", lightAccent))
        println(String.format("Dark danger (#FF5A5F) on background (#0A100C): %.2f:1", darkDanger))
        println(String.format("Light danger (#D63D43) on background (#F3F8F4): %.2f:1", lightDanger))
        assertTrue("Dark accent/background $darkAccent < 3.0", darkAccent >= 3.0)
        assertTrue("Light accent/background $lightAccent < 3.0", lightAccent >= 3.0)
        assertTrue("Dark danger/background $darkDanger < 3.0", darkDanger >= 3.0)
        assertTrue("Light danger/background $lightDanger < 3.0", lightDanger >= 3.0)
    }

    @Test
    fun lightAccentOnSurface_meetsWcagAa() {
        val ratio = contrastRatio(
            RiseupPalette.LIGHT_ACCENT_HEX,
            RiseupPalette.LIGHT_SURFACE_HEX,
        )
        println(String.format("Light accent (#15803D) on surface (#FFFFFF): %.2f:1", ratio))
        assertTrue("Light accent/surface $ratio < 4.5", ratio >= 4.5)
    }

    private fun contrastRatio(foregroundHex: Long, backgroundHex: Long): Double {
        val lumA = relativeLuminance(foregroundHex)
        val lumB = relativeLuminance(backgroundHex)
        val lighter = max(lumA, lumB)
        val darker = min(lumA, lumB)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(argb: Long): Double {
        val r = srgbToLinear(((argb shr 16) and 0xFFL).toInt())
        val g = srgbToLinear(((argb shr 8) and 0xFFL).toInt())
        val b = srgbToLinear((argb and 0xFFL).toInt())
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun srgbToLinear(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
}
