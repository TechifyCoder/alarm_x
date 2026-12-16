package com.riseup.alarm.diag

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DevConfigTest {

    @Test
    fun defaults_matchSpecification() {
        val defaults = DevConfig()
        assertEquals(280, defaults.stepMinIntervalMs)
        assertEquals(1500, defaults.stepMaxIntervalMs)
        assertEquals(3.0f, defaults.stepGyroMax, 0.0001f)
        assertEquals(1.0f, defaults.stepAccelMin, 0.0001f)
        assertEquals(110, defaults.spotMinCadenceSpm)
        assertEquals(10_000, defaults.spotWindowMs)
        assertEquals(1200, defaults.squatMinCycleMs)
        assertEquals(4000, defaults.squatMaxCycleMs)
        assertEquals(1.5f, defaults.squatMinPeak, 0.0001f)
        assertEquals(2.5f, defaults.squatGyroMax, 0.0001f)
        assertEquals(35, defaults.squatTiltMaxDeg)
        assertEquals(0.43f, defaults.strideFactor, 0.0001f)
        assertEquals(3, defaults.headingSmoothSteps)
    }

    @Test
    fun clamped_enforcesAllMinAndMaxBoundaries() {
        val belowMin = DevConfig(
            stepMinIntervalMs = 10,
            stepMaxIntervalMs = 100,
            stepGyroMax = 0.1f,
            stepAccelMin = 0.0f,
            spotMinCadenceSpm = 20,
            spotWindowMs = 1000,
            squatMinCycleMs = 100,
            squatMaxCycleMs = 500,
            squatMinPeak = 0.1f,
            squatGyroMax = 0.2f,
            squatTiltMaxDeg = 1,
            strideFactor = 0.10f,
            headingSmoothSteps = 0,
        ).clamped()

        assertEquals(150, belowMin.stepMinIntervalMs)
        assertEquals(800, belowMin.stepMaxIntervalMs)
        assertEquals(1.0f, belowMin.stepGyroMax, 0.0001f)
        assertEquals(0.3f, belowMin.stepAccelMin, 0.0001f)
        assertEquals(80, belowMin.spotMinCadenceSpm)
        assertEquals(5_000, belowMin.spotWindowMs)
        assertEquals(600, belowMin.squatMinCycleMs)
        assertEquals(2000, belowMin.squatMaxCycleMs)
        assertEquals(0.5f, belowMin.squatMinPeak, 0.0001f)
        assertEquals(1.0f, belowMin.squatGyroMax, 0.0001f)
        assertEquals(10, belowMin.squatTiltMaxDeg)
        assertEquals(0.35f, belowMin.strideFactor, 0.0001f)
        assertEquals(1, belowMin.headingSmoothSteps)

        val aboveMax = DevConfig(
            stepMinIntervalMs = 999,
            stepMaxIntervalMs = 9999,
            stepGyroMax = 12.0f,
            stepAccelMin = 9.0f,
            spotMinCadenceSpm = 300,
            spotWindowMs = 99_000,
            squatMinCycleMs = 9000,
            squatMaxCycleMs = 20_000,
            squatMinPeak = 9.0f,
            squatGyroMax = 15.0f,
            squatTiltMaxDeg = 120,
            strideFactor = 0.95f,
            headingSmoothSteps = 20,
        ).clamped()

        assertEquals(500, aboveMax.stepMinIntervalMs)
        assertEquals(3000, aboveMax.stepMaxIntervalMs)
        assertEquals(8.0f, aboveMax.stepGyroMax, 0.0001f)
        assertEquals(3.0f, aboveMax.stepAccelMin, 0.0001f)
        assertEquals(160, aboveMax.spotMinCadenceSpm)
        assertEquals(20_000, aboveMax.spotWindowMs)
        assertEquals(2500, aboveMax.squatMinCycleMs)
        assertEquals(8000, aboveMax.squatMaxCycleMs)
        assertEquals(4.0f, aboveMax.squatMinPeak, 0.0001f)
        assertEquals(8.0f, aboveMax.squatGyroMax, 0.0001f)
        assertEquals(70, aboveMax.squatTiltMaxDeg)
        assertEquals(0.60f, aboveMax.strideFactor, 0.0001f)
        assertEquals(8, aboveMax.headingSmoothSteps)

        val nanFallback = DevConfig(
            stepGyroMax = Float.NaN,
            strideFactor = Float.POSITIVE_INFINITY,
        ).clamped()
        assertEquals(3.0f, nanFallback.stepGyroMax, 0.0001f)
        assertEquals(0.43f, nanFallback.strideFactor, 0.0001f)
    }

    @Test
    fun store_clampsPersistsAcrossRestartAndResetsToDefaults() = runTest {
        val tempDir = Files.createTempDirectory("riseup_dev_cfg").toFile()
        val file = File(tempDir, "dev_config.preferences_pb")
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { file },
            )
            val store1 = DevConfigStore(dataStore)
            val custom = DevConfig(
                stepMinIntervalMs = 50, // clamps to 150
                squatTiltMaxDeg = 99,   // clamps to 70
                strideFactor = 0.52f,
                headingSmoothSteps = 6,
            )
            store1.setConfig(custom)

            // Re-open via a fresh store instance backed by the same persisted DataStore.
            val store2 = DevConfigStore(dataStore)
            val restored = store2.current()
            assertEquals(150, restored.stepMinIntervalMs)
            assertEquals(70, restored.squatTiltMaxDeg)
            assertEquals(0.52f, restored.strideFactor, 0.0001f)
            assertEquals(6, restored.headingSmoothSteps)
            assertTrue(file.length() > 0L)

            store2.resetToDefaults()
            assertEquals(DevConfig(), store2.current())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
