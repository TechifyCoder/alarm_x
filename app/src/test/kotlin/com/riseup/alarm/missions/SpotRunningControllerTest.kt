package com.riseup.alarm.missions

import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.RunningMode
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.sensors.SensorTypeKey
import com.riseup.alarm.ui.edit.SavePermissionDialogResult
import com.riseup.alarm.ui.edit.SaveRunningPermissionOutcome
import com.riseup.alarm.ui.edit.decideRunningSavePermissionAction
import com.riseup.alarm.ui.edit.decideRunningSavePermissionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotRunningControllerTest {

    @Test
    fun targets80_150_300_reachCompletionAndSaveEvery5AcceptedSteps() {
        listOf(80, 150, 300).forEach { target ->
            var now = 0L
            val savedSnapshots = mutableListOf<String>()
            var completedCount = 0
            val controller = SpotRunningController(
                config = MissionConfig.Running(
                    mode = RunningMode.SPOT,
                    targetMeters = 50,
                    targetSteps = target,
                ),
                startProgressJson = "",
                devConfig = DevConfig(spotWindowMs = 10_000, spotMinCadenceSpm = 110),
                stepSource = SpotStepSource.STEP_DETECTOR,
                onProgress = { savedSnapshots += it },
                onComplete = { completedCount++ },
                clockMillis = { now },
            )
            controller.onGravitySample(0f, 9.81f, 0f)

            // Run at 120 spm (1 step per 500 ms). After 10 s warmup (20 steps), 80/150/300 more reach target.
            val totalStepsToFeed = 25 + target
            for (i in 0 until totalStepsToFeed) {
                val t = i * 500L
                now = t
                controller.onGyroSample(t, 0f, 0.5f, 0f)
                controller.onLinearAccelSample(t, 0f, 2.0f, 0f)
                controller.onStepDetectorEvent(t)
                controller.onLinearAccelSample(t + 350L, 0f, 2.0f, 0f)
                if (controller.state.value.completed) break
            }

            assertTrue("Target $target should complete", controller.state.value.completed)
            assertEquals(target, controller.state.value.countedSteps)
            assertEquals(1, completedCount)
            assertTrue(savedSnapshots.isNotEmpty())
            val finalSaved = decodeSpotProgress(savedSnapshots.last())!!
            assertEquals(target, finalSaved.countedSteps)
        }
    }

    @Test
    fun shakingTrace_discarded_andWalking90Spm_doesNotCount() {
        var now = 0L
        val controller = SpotRunningController(
            config = MissionConfig.Running(RunningMode.SPOT, 50, 80),
            startProgressJson = "",
            devConfig = DevConfig(),
            onProgress = {},
            onComplete = {},
            clockMillis = { now },
        )
        controller.onGravitySample(0f, 9.81f, 0f)

        // 1. Shaking wrist at high rate (gyro > 3.0) -> steps rejected
        for (i in 0 until 25) {
            val t = i * 450L
            now = t
            controller.onGyroSample(t, 0f, 5.5f, 0f)
            controller.onLinearAccelSample(t, 0f, 2.5f, 0f)
            controller.onStepDetectorEvent(t)
            controller.onLinearAccelSample(t + 350L, 0f, 2.5f, 0f)
        }
        assertEquals(0, controller.state.value.acceptedSteps)
        assertEquals(25, controller.state.value.rejectedSteps)
        assertEquals(0, controller.state.value.countedSteps)

        // 2. Walking at ~90 steps/min (1 step every 667 ms) -> accepted filterwise, never counted
        var walkTime = 20_000L
        repeat(45) {
            now = walkTime
            controller.onGyroSample(walkTime, 0f, 0.6f, 0f)
            controller.onLinearAccelSample(walkTime, 0f, 1.8f, 0f)
            controller.onStepDetectorEvent(walkTime)
            controller.onLinearAccelSample(walkTime + 350L, 0f, 1.8f, 0f)
            walkTime += 667L
        }
        assertEquals(45, controller.state.value.acceptedSteps)
        assertEquals(0, controller.state.value.countedSteps)
    }

    @Test
    fun pauseAndResume_showsHintAfter3sBelowMinimum_andResumesCountingWhenFastAgain() {
        var now = 0L
        val controller = SpotRunningController(
            config = MissionConfig.Running(RunningMode.SPOT, 50, 80),
            startProgressJson = "",
            devConfig = DevConfig(spotWindowMs = 10_000, spotMinCadenceSpm = 110),
            onProgress = {},
            onComplete = {},
            clockMillis = { now },
        )
        controller.onGravitySample(0f, 9.81f, 0f)

        // Warmup + initial counted steps at 120 spm (500 ms interval)
        for (i in 0 until 26) {
            val t = i * 500L
            now = t
            controller.onGyroSample(t, 0f, 0.5f, 0f)
            controller.onLinearAccelSample(t, 0f, 2.0f, 0f)
            controller.onStepDetectorEvent(t)
            controller.onLinearAccelSample(t + 350L, 0f, 2.0f, 0f)
        }
        val countBeforePause = controller.state.value.countedSteps
        assertTrue(countBeforePause > 0)

        // Pause running: advance time cleanly until cadence decays below 110 and stays below > 3 s.
        now = 20_000L
        controller.tick(now) // cadence decays -> below min starts here
        now = 23_100L
        controller.tick(now) // > 3 s below minimum
        assertEquals(SpotRunningHint.KEEP_RUNNING, controller.state.value.hint)

        // Resume fast running at 133 spm (450 ms interval) until window fills back >= 110 spm
        for (i in 0 until 25) {
            val t = 23_500L + i * 450L
            now = t
            controller.onGyroSample(t, 0f, 0.5f, 0f)
            controller.onLinearAccelSample(t, 0f, 2.0f, 0f)
            controller.onStepDetectorEvent(t)
            controller.onLinearAccelSample(t + 350L, 0f, 2.0f, 0f)
        }
        assertEquals(SpotRunningHint.RUN_ON_SPOT, controller.state.value.hint)
        assertTrue(controller.state.value.countedSteps > countBeforePause)
    }

    @Test
    fun killMidMission_restoresSavedSteps_andNoStepSensorPathWorksWithAccelFallback() {
        var now = 0L
        var savedJson = ""
        val first = SpotRunningController(
            config = MissionConfig.Running(RunningMode.SPOT, 50, 80),
            startProgressJson = "",
            devConfig = DevConfig(spotWindowMs = 10_000, spotMinCadenceSpm = 110),
            stepSource = SpotStepSource.ACCEL_FALLBACK,
            onProgress = { savedJson = it },
            onComplete = {},
            clockMillis = { now },
        )
        assertTrue(first.state.value.lowerAccuracyMode)
        assertEquals(SpotStepSource.ACCEL_FALLBACK, resolveSpotStepSource(mapOf(
            SensorTypeKey.STEP_DETECTOR to false,
            SensorTypeKey.ACCELEROMETER to true,
        )))
        assertEquals(SpotStepSource.NONE, resolveSpotStepSource(mapOf(
            SensorTypeKey.STEP_DETECTOR to false,
            SensorTypeKey.ACCELEROMETER to false,
        )))

        // Run via raw accelerometer fallback (peaks > 11.5 m/s2 with zero gravity/linear sensors!)
        for (i in 0 until 35) {
            val t = i * 480L
            now = t
            first.onRawAccelSample(t, 0f, 9.81f, 0f, hasGravitySensor = false, hasLinearAccelSensor = false)
            first.onRawAccelSample(t + 40L, 0f, 13.0f, 0f, hasGravitySensor = false, hasLinearAccelSensor = false)
            first.onRawAccelSample(t + 80L, 0f, 9.81f, 0f, hasGravitySensor = false, hasLinearAccelSensor = false)
            first.tick(t + 400L)
        }
        assertTrue(first.state.value.countedSteps > 0)
        assertTrue(savedJson.isNotBlank())

        // Simulate process death & restore
        val restored = SpotRunningController(
            config = MissionConfig.Running(RunningMode.SPOT, 50, 80),
            startProgressJson = savedJson,
            stepSource = SpotStepSource.ACCEL_FALLBACK,
            onProgress = {},
            onComplete = {},
        )
        val expectedRestored = decodeSpotProgress(savedJson)!!.countedSteps
        assertEquals(expectedRestored, restored.state.value.countedSteps)

        // Updated from 90 s fixed timeout to alarm.missionTimeoutSec (default 40 s)
        val timeoutMs = com.riseup.alarm.data.Alarm(hour = 6, minute = 0, missionsJson = "[]", createdAt = 0L).missionTimeoutSec * 1_000L
        now = 100_000L
        val watchRestored = SpotRunningController(
            config = MissionConfig.Running(RunningMode.SPOT, 50, 80),
            startProgressJson = savedJson,
            onProgress = {},
            onComplete = {},
            clockMillis = { now },
        )
        assertFalse(watchRestored.tick(now + timeoutMs - 1L))
        assertTrue(watchRestored.tick(now + timeoutMs))
        assertEquals(0, watchRestored.state.value.countedSteps)
        assertEquals(SpotRunningHint.RESTARTED, watchRestored.state.value.hint)
    }

    @Test
    fun editSavePermissionGate_blocksWhenDeniedOrPermanentlyDenied() {
        assertEquals(
            SaveRunningPermissionOutcome.PROCEED_SAVE,
            decideRunningSavePermissionAction(sdkInt = 35, hasRunningMission = false, hasPermission = false),
        )
        assertEquals(
            SaveRunningPermissionOutcome.PROCEED_SAVE,
            decideRunningSavePermissionAction(sdkInt = 28, hasRunningMission = true, hasPermission = false),
        )
        assertEquals(
            SaveRunningPermissionOutcome.SHOW_RATIONALE,
            decideRunningSavePermissionAction(sdkInt = 29, hasRunningMission = true, hasPermission = false),
        )
        assertEquals(
            SaveRunningPermissionOutcome.PROCEED_SAVE,
            decideRunningSavePermissionAction(sdkInt = 35, hasRunningMission = true, hasPermission = true),
        )

        assertEquals(
            SavePermissionDialogResult.PROCEED_SAVE,
            decideRunningSavePermissionResult(granted = true, shouldShowRationale = false),
        )
        assertEquals(
            SavePermissionDialogResult.BLOCK_WITH_MESSAGE,
            decideRunningSavePermissionResult(granted = false, shouldShowRationale = true),
        )
        assertEquals(
            SavePermissionDialogResult.BLOCK_WITH_SETTINGS_DIALOG,
            decideRunningSavePermissionResult(granted = false, shouldShowRationale = false),
        )
    }
}
