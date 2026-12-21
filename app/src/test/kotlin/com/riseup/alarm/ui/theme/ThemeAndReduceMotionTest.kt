package com.riseup.alarm.ui.theme

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.ui.home.formatRepeatSummary
import com.riseup.alarm.ui.ringing.RINGING_GLOW_STATIC_ALPHA
import com.riseup.alarm.ui.ringing.ringingGlowColorPair
import com.riseup.alarm.ui.ringing.shouldAnimateRingingGlow
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAndReduceMotionTest {

    @Test
    fun reduceMotion_defaultsFalseAndPersists() = runTest {
        val tempDir = Files.createTempDirectory("riseup_reduce_motion").toFile()
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(tempDir, "settings.preferences_pb") },
            )
            val store = SettingsStore(dataStore)
            assertFalse(store.settings.first().reduceMotion)

            store.setReduceMotion(true)
            assertTrue(store.settings.first().reduceMotion)

            store.setReduceMotion(false)
            assertFalse(store.settings.first().reduceMotion)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun ringingGlow_respectsReduceMotionVisibilityAndRelapseColors() {
        assertEquals(0.60f, RINGING_GLOW_STATIC_ALPHA, 0.0001f)
        assertTrue(shouldAnimateRingingGlow(reduceMotion = false, isScreenVisible = true))
        assertFalse(shouldAnimateRingingGlow(reduceMotion = true, isScreenVisible = true))
        assertFalse(shouldAnimateRingingGlow(reduceMotion = false, isScreenVisible = false))
        assertFalse(shouldAnimateRingingGlow(reduceMotion = true, isScreenVisible = false))

        val normalPair = ringingGlowColorPair(RingReason.ALARM, RiseupDarkColors)
        assertEquals(RiseupDarkColors.accent, normalPair.first)
        assertEquals(RiseupDarkColors.accentAlt, normalPair.second)

        val relapsePair = ringingGlowColorPair(RingReason.RELAPSE, RiseupDarkColors)
        assertEquals(RiseupDarkColors.danger, relapsePair.first)
        assertEquals(RiseupDarkColors.accent, relapsePair.second)
    }

    @Test
    fun formatRepeatSummary_handlesAllCases() {
        assertEquals("Once", formatRepeatSummary(0))
        assertEquals("Every day", formatRepeatSummary(0b1111111))
        assertEquals("Weekdays", formatRepeatSummary(0b0011111))
        assertEquals("Mon Tue Wed", formatRepeatSummary(0b0000111))
        assertEquals("Sat Sun", formatRepeatSummary(0b1100000))
    }

    @Test
    fun timeLargeToken_matchesSpec() {
        assertEquals(40f, RiseupTypeScale.TimeLarge.fontSize.value, 0.001f)
        assertEquals("tnum", RiseupTypeScale.TimeLarge.fontFeatureSettings)
    }
}
