package com.riseup.alarm.missions

import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.sensors.SensorTypeKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SquatsMissionControllerTest {

    @Test
    fun calibrationThenReps_countsAfterPracticeSquatAndCompletesTarget() {
        var now = 1_000L
        var savedJson = ""
        var completedCount = 0
        val controller = SquatsMissionController(
            config = MissionConfig.Squats(reps = 5),
            startProgressJson = "",
            devConfig = DevConfig(),
            onProgress = { savedJson = it },
            onComplete = { completedCount++ },
            clockMillis = { now },
        )

        assertFalse(controller.state.value.calibrated)
        assertEquals(0, controller.state.value.completedReps)
        assertEquals(DevConfig.DEFAULT_SQUAT_MIN_PEAK, controller.state.value.activeThreshold, 0.001f)

        // Practice squat with smallest excursion peak = 2.0 -> T = 0.6 * 2.0 = 1.20
        val practice = buildSquatTrace(
            startMs = now,
            durationMs = 2_000L,
            peak1 = 2.0f,
            peak2 = 2.4f,
            peak3 = 2.2f,
        )
        practice.forEach { s ->
            now = s.tMs
            controller.onSensorSample(s.tMs, s.aV, s.gyro, s.tilt)
        }

        assertTrue(controller.state.value.calibrated)
        assertEquals(1.2f, controller.state.value.activeThreshold, 0.001f)
        assertEquals(0, controller.state.value.completedReps)
        val afterPractice = decodeSquatsProgress(savedJson)
        assertEquals(SquatsProgress(reps = 0, calibrated = true, threshold = 1.2f), afterPractice)

        // Now complete 5 reps (each allowed under calibrated T = 1.2)
        var t = 4_000L
        repeat(5) { idx ->
            val trace = buildSquatTrace(
                startMs = t,
                durationMs = 1_800L,
                peak1 = 1.35f,
                peak2 = 1.4f,
                peak3 = 1.3f,
            )
            trace.forEach { s ->
                now = s.tMs
                controller.onSensorSample(s.tMs, s.aV, s.gyro, s.tilt)
            }
            assertEquals(idx + 1, controller.state.value.completedReps)
            t += 2_200L
        }

        assertEquals(5, controller.state.value.completedReps)
        assertTrue(controller.state.value.completed)
        assertEquals(1, completedCount)
    }

    @Test
    fun killProcessMidSet_restoresCountAndThreshold() {
        var now = 1_000L
        var savedJson = ""
        val first = SquatsMissionController(
            config = MissionConfig.Squats(reps = 15),
            startProgressJson = "",
            onProgress = { savedJson = it },
            onComplete = {},
            clockMillis = { now },
        )

        // Calibrate + perform 2 reps
        listOf(1_000L, 4_000L, 7_000L).forEach { start ->
            buildSquatTrace(startMs = start, durationMs = 1_800L, peak1 = 2.5f, peak2 = 2.5f, peak3 = 2.5f)
                .forEach { s ->
                    now = s.tMs
                    first.onSensorSample(s.tMs, s.aV, s.gyro, s.tilt)
                }
        }
        assertTrue(first.state.value.calibrated)
        assertEquals(2, first.state.value.completedReps)
        val expectedThreshold = first.state.value.activeThreshold

        // Simulate process death & restore
        val restored = SquatsMissionController(
            config = MissionConfig.Squats(reps = 15),
            startProgressJson = savedJson,
            onProgress = {},
            onComplete = {},
            clockMillis = { now },
        )
        assertTrue(restored.state.value.calibrated)
        assertEquals(2, restored.state.value.completedReps)
        assertEquals(expectedThreshold, restored.state.value.activeThreshold, 0.001f)
    }

    @Test
    fun idleWatchdog_resetsAfter90SecondsWithoutCountedRepAndVibrates() {
        var now = 10_000L
        var vibrated = 0
        val controller = SquatsMissionController(
            config = MissionConfig.Squats(reps = 5),
            startProgressJson = encodeSquatsProgress(SquatsProgress(reps = 3, calibrated = true, threshold = 1.4f)),
            onProgress = {},
            onComplete = {},
            onVibrateRestart = { vibrated++ },
            clockMillis = { now },
        )
        assertEquals(3, controller.state.value.completedReps)

        // Rejected reps do NOT reset the alarm.missionTimeoutSec timer (default 40 s).
        val timeoutMs = com.riseup.alarm.data.Alarm(hour = 6, minute = 0, missionsJson = "[]", createdAt = 0L).missionTimeoutSec * 1_000L
        now += 20_000L
        buildSquatTrace(startMs = now, durationMs = 900L).forEach { s ->
            controller.onSensorSample(s.tMs, s.aV, s.gyro, s.tilt)
        }
        assertEquals(SquatsHint.TOO_FAST, controller.state.value.hint)

        now = 10_000L + timeoutMs - 1L
        assertFalse(controller.checkIdle(now))
        assertEquals(3, controller.state.value.completedReps)
        assertEquals(0, vibrated)

        now = 10_000L + timeoutMs
        assertTrue(controller.checkIdle(now))
        assertEquals(0, controller.state.value.completedReps)
        assertEquals(SquatsHint.RESTARTED, controller.state.value.hint)
        assertEquals(1, vibrated)
    }

    @Test
    fun missingSensorPath_detectsMissingGravityOrLinearAccelAndFallsBackToMathsEasy3() {
        val noGravity = SensorTypeKey.entries.associateWith { it != SensorTypeKey.GRAVITY }
        val noLinear = SensorTypeKey.entries.associateWith { it != SensorTypeKey.LINEAR_ACCELERATION }
        val bothPresent = mapOf(
            SensorTypeKey.GRAVITY to true,
            SensorTypeKey.LINEAR_ACCELERATION to true,
        )

        assertFalse(hasSquatMotionSensors(noGravity))
        assertFalse(hasSquatMotionSensors(noLinear))
        assertTrue(hasSquatMotionSensors(bothPresent))

        val errors = mutableListOf<String>()
        val fallback = resolveMissionConfigOrFallback(MissionConfig.Squats(reps = 15), errors::add)
        assertEquals(MissionConfig.Maths(MathsDifficulty.EASY, 3), fallback)
        assertEquals(listOf(ERROR_MISSION_FALLBACK), errors)
    }
}
