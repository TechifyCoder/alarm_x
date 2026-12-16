package com.riseup.alarm.ui.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

class RiseupContrastTest {

    @Test
    fun darkTextMutedOnSurface_meetsWcagAa() {
        val ratio = contrastRatio(
            RiseupPalette.DARK_TEXT_MUTED_HEX,
            RiseupPalette.DARK_SURFACE_HEX,
        )
        println(String.format("Dark textMuted (#9AA3B2) on surface (#14171F): %.2f:1", ratio))
        assertTrue("Expected >= 4.5:1, got $ratio", ratio >= 4.5)
    }

    @Test
    fun lightTextMutedOnSurface_meetsWcagAa() {
        val ratio = contrastRatio(
            RiseupPalette.LIGHT_TEXT_MUTED_HEX,
            RiseupPalette.LIGHT_SURFACE_HEX,
        )
        println(String.format("Light textMuted (#525B6B) on surface (#FFFFFF): %.2f:1", ratio))
        assertTrue("Expected >= 4.5:1, got $ratio", ratio >= 4.5)
    }

    @Test
    fun onAccentOnAccent_meetsWcagAa() {
        val ratio = contrastRatio(
            RiseupPalette.ON_ACCENT_HEX,
            RiseupPalette.ACCENT_HEX,
        )
        println(String.format("onAccent (#0B0D12) on accent (#FF6A3D): %.2f:1", ratio))
        assertTrue("Expected >= 4.5:1, got $ratio", ratio >= 4.5)
    }

    @Test
    fun textPrimaryOnBackground_meetsWcagAaInBothThemes() {
        val darkRatio = contrastRatio(
            RiseupPalette.DARK_TEXT_PRIMARY_HEX,
            RiseupPalette.DARK_BACKGROUND_HEX,
        )
        val lightRatio = contrastRatio(
            RiseupPalette.LIGHT_TEXT_PRIMARY_HEX,
            RiseupPalette.LIGHT_BACKGROUND_HEX,
        )
        println(String.format("Dark textPrimary on background: %.2f:1", darkRatio))
        println(String.format("Light textPrimary on background: %.2f:1", lightRatio))
        assertTrue("Dark ratio $darkRatio < 4.5", darkRatio >= 4.5)
        assertTrue("Light ratio $lightRatio < 4.5", lightRatio >= 4.5)
    }

    @Test
    fun lightAccentOnSurface_printRatio() {
        val ratio = contrastRatio(
            RiseupPalette.ACCENT_HEX,
            RiseupPalette.LIGHT_SURFACE_HEX,
        )
        println(String.format("Light accent (#FF6A3D) on surface (#FFFFFF): %.2f:1", ratio))
        assertTrue(ratio > 0.0)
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
