package com.riseup.alarm.missions

import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.RunningMode
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.sensors.HeadingOrientationMode
import com.riseup.alarm.sensors.HeadingProvider
import com.riseup.alarm.sensors.SensorAccuracyLabel
import com.riseup.alarm.sensors.SensorGateway
import com.riseup.alarm.sensors.SensorHub
import com.riseup.alarm.sensors.SensorSample
import com.riseup.alarm.sensors.SensorTypeKey
import com.riseup.alarm.sensors.selectHeadingOrientationMode
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StraightRunningControllerTest {

    @Test
    fun pdr72StepsAtHeading0WithStride070_reaches50_4mAndCompletes50mMission() {
        val pdr = PdrTracker(strideMeters = 0.70f)
        repeat(72) {
            pdr.recordStep(0f)
        }
        assertEquals(50.4f, pdr.netDisplacement, 0.05f)
        assertEquals(50.4f, pdr.pathLength, 0.05f)
        assertFalse(pdr.isCircling)

        // End-to-end through StraightRunningController completing a 50 m mission (height 163 cm * 0.43 ≈ 0.7009 m)
        var now = 0L
        var completed = 0
        val saved = mutableListOf<String>()
        val controller = StraightRunningController(
            config = MissionConfig.Running(RunningMode.STRAIGHT, targetMeters = 50, targetSteps = 80),
            startProgressJson = "",
            devConfig = DevConfig(strideFactor = 0.43f, headingSmoothSteps = 1),
            heightCm = 163, // 0.43 * 1.63 = 0.7009 m
            onProgress = { saved += it },
            onComplete = { completed++ },
            clockMillis = { now },
        )
        controller.onGravitySample(0f, 9.81f, 0f)
        controller.onRotationSample(90f, 0f, 3)

        for (i in 0 until 72) {
            val t = i * 500L
            now = t
            controller.onGyroSample(t, 0f, 0.3f, 0f)
            controller.onLinearAccelSample(t, 0f, 1.8f, 0f)
            controller.onStepDetectorEvent(t)
            controller.onLinearAccelSample(t + 350L, 0f, 1.8f, 0f)
        }
        assertTrue(controller.state.value.completed)
        assertTrue(controller.state.value.netDisplacementMeters >= 50.0f)
        assertEquals(1, completed)
        assertTrue(saved.isNotEmpty())
    }

    @Test
    fun outAndBack_squareLoop_andCircle_keepLowNetDisplacementAndFlagCircling() {
        // Out and back: 40 steps at 0 deg then 40 steps at 180 deg -> net < 2 m
        val outAndBack = PdrTracker(strideMeters = 0.70f)
        repeat(40) { outAndBack.recordStep(0f) }
        repeat(40) { outAndBack.recordStep(180f) }
        assertTrue("Expected < 2 m, was ${outAndBack.netDisplacement}", outAndBack.netDisplacement < 2f)
        assertTrue(outAndBack.isCircling)

        // Square loop: 4 x 10 steps -> net < 3 m
        val square = PdrTracker(strideMeters = 0.70f)
        listOf(0f, 90f, 180f, 270f).forEach { heading ->
            repeat(10) { square.recordStep(heading) }
        }
        assertTrue("Expected < 3 m, was ${square.netDisplacement}", square.netDisplacement < 3f)
        assertTrue(square.isCircling)

        // Circle of 60 steps -> net < 12 m
        val circle = PdrTracker(strideMeters = 0.70f)
        for (i in 0 until 60) {
            circle.recordStep(i * 6f)
        }
        assertTrue("Expected < 12 m, was ${circle.netDisplacement}", circle.netDisplacement < 12f)
        assertTrue(circle.isCircling)
    }

    @Test
    fun headingNoisePlusMinus15Degrees_on72StraightSteps_reachesAtLeast45m() {
        val pdr = PdrTracker(strideMeters = 0.70f)
        for (i in 0 until 72) {
            val noisyHeading = if (i % 2 == 0) 15f else 345f // +-15 deg around North
            pdr.recordStep(noisyHeading)
        }
        assertTrue("Expected >= 45 m, was ${pdr.netDisplacement}", pdr.netDisplacement >= 45f)
    }

    @Test
    fun circularMeanAcross359And1_givesZero_andStrideClamps050And100() {
        val provider = HeadingProvider()
        provider.onGravityZ(0f) // upright
        provider.onRotationAzimuths(flatAzimuthDegrees = 180f, uprightAzimuthDegrees = 359f, accuracyValue = 3)
        provider.sampleAtAcceptedStep(smoothSteps = 2)
        provider.onRotationAzimuths(flatAzimuthDegrees = 180f, uprightAzimuthDegrees = 1f, accuracyValue = 3)
        val mean = provider.sampleAtAcceptedStep(smoothSteps = 2)
        assertTrue("Expected ~0 deg across 359 and 1, got $mean", mean < 0.01f || abs(mean - 360f) < 0.01f)

        // Stride clamps at 0.50 and 1.00 m
        assertEquals(0.50f, computeStrideMeters(heightCm = 120, strideFactor = 0.35f), 0.0001f)
        assertEquals(1.00f, computeStrideMeters(heightCm = 220, strideFactor = 0.60f), 0.0001f)
        assertEquals(0.731f, computeStrideMeters(heightCm = 170, strideFactor = 0.43f), 0.001f)
    }

    @Test
    fun flatVsUprightBranch_andCompassHint_andKillRestoreAndTargetsAndRegistry() {
        assertEquals(HeadingOrientationMode.FLAT, selectHeadingOrientationMode(6.5f))
        assertEquals(HeadingOrientationMode.FLAT, selectHeadingOrientationMode(-9.81f))
        assertEquals(HeadingOrientationMode.UPRIGHT, selectHeadingOrientationMode(6.49f))

        val provider = HeadingProvider()
        provider.onGravityZ(8.0f) // flat
        assertEquals(120f, provider.onRotationAzimuths(flatAzimuthDegrees = 120f, uprightAzimuthDegrees = 45f, accuracyValue = 3), 0.01f)
        provider.onGravityZ(1.0f) // upright
        assertEquals(45f, provider.onRotationAzimuths(flatAzimuthDegrees = 120f, uprightAzimuthDegrees = 45f, accuracyValue = 1), 0.01f)
        assertEquals(SensorAccuracyLabel.LOW, provider.accuracy)

        // Test targets 25, 50, 100, 200 m save progress every 5 steps and restore position on kill.
        var now = 0L
        var savedJson = ""
        val first = StraightRunningController(
            config = MissionConfig.Running(RunningMode.STRAIGHT, targetMeters = 25, targetSteps = 80),
            startProgressJson = "",
            devConfig = DevConfig(strideFactor = 0.43f, headingSmoothSteps = 1),
            heightCm = 170, // stride = 0.731 m
            onProgress = { savedJson = it },
            onComplete = {},
            clockMillis = { now },
        )
        first.onGravitySample(0f, 9.81f, 0f)
        // Low accuracy shows figure-8 hint while counting STILL continues!
        first.onRotationSample(0f, 0f, accuracy = 1)
        assertTrue(first.state.value.showCompassCalibrationHint)

        for (i in 0 until 10) {
            val t = i * 500L
            now = t
            first.onGyroSample(t, 0f, 0.3f, 0f)
            first.onLinearAccelSample(t, 0f, 2.0f, 0f)
            first.onStepDetectorEvent(t)
            first.onLinearAccelSample(t + 350L, 0f, 2.0f, 0f)
        }
        assertEquals(10, first.state.value.acceptedSteps)
        val expectedNet = first.state.value.netDisplacementMeters
        assertTrue(expectedNet > 7.0f)
        assertTrue(savedJson.isNotBlank())

        // High compass accuracy clears figure-8 hint
        first.onRotationAccuracyChanged(3)
        assertFalse(first.state.value.showCompassCalibrationHint)

        // Restore after kill
        val restored = StraightRunningController(
            config = MissionConfig.Running(RunningMode.STRAIGHT, targetMeters = 25, targetSteps = 80),
            startProgressJson = savedJson,
            devConfig = DevConfig(strideFactor = 0.43f),
            heightCm = 170,
            onProgress = {},
            onComplete = {},
            clockMillis = { now },
        )
        assertEquals(10, restored.state.value.acceptedSteps)
        assertEquals(expectedNet, restored.state.value.netDisplacementMeters, 0.01f)

        // Updated from 90 s fixed timeout to alarm.missionTimeoutSec (default 40 s)
        val timeoutMs = com.riseup.alarm.data.Alarm(hour = 6, minute = 0, missionsJson = "[]", createdAt = 0L).missionTimeoutSec * 1_000L
        now = 200_000L
        val watchdog = StraightRunningController(
            config = MissionConfig.Running(RunningMode.STRAIGHT, targetMeters = 25, targetSteps = 80),
            startProgressJson = savedJson,
            onProgress = {},
            onComplete = {},
            clockMillis = { now },
        )
        assertTrue(watchdog.tick(now + timeoutMs))
        assertEquals(0, watchdog.state.value.acceptedSteps)
        assertEquals(0f, watchdog.state.value.netDisplacementMeters, 0.001f)
        assertTrue(watchdog.state.value.restarted)

        // Verify MissionRegistry removes Maths fallback for Running modes
        val mathsRunner = MissionRegistry.runnerFor(MissionConfig.Maths(MathsDifficulty.EASY, 3))
        val spotRunner = MissionRegistry.runnerFor(MissionConfig.Running(RunningMode.SPOT, 50, 80))
        val straightRunner = MissionRegistry.runnerFor(MissionConfig.Running(RunningMode.STRAIGHT, 25, 80))
        assertNotSame(mathsRunner, spotRunner)
        assertNotSame(mathsRunner, straightRunner)
        assertNotSame(spotRunner, straightRunner)

        // Targets 25, 50, 100, 200 m complete cleanly
        listOf(25, 50, 100, 200).forEach { targetM ->
            var tNow = 0L
            var done = 0
            val c = StraightRunningController(
                config = MissionConfig.Running(RunningMode.STRAIGHT, targetMeters = targetM, targetSteps = 80),
                startProgressJson = "",
                devConfig = DevConfig(strideFactor = 0.50f, headingSmoothSteps = 1),
                heightCm = 200, // stride = 1.00 m
                onProgress = {},
                onComplete = { done++ },
                clockMillis = { tNow },
            )
            c.onGravitySample(0f, 9.81f, 0f)
            c.onRotationSample(90f, 0f, 3)
            for (s in 0 until targetM + 2) {
                val ts = s * 500L
                tNow = ts
                c.onGyroSample(ts, 0f, 0.2f, 0f)
                c.onLinearAccelSample(ts, 0f, 1.8f, 0f)
                c.onStepDetectorEvent(ts)
                c.onLinearAccelSample(ts + 350L, 0f, 1.8f, 0f)
                if (c.state.value.completed) break
            }
            assertTrue("Target $targetM m should complete", c.state.value.completed)
            assertEquals(1, done)
        }

        // Verify SensorHub updates PDR pathPoints & netDisplacementMeters
        val labGateway = FakePdrLabGateway()
        var labNow = 1_000L
        val hub = SensorHub(labGateway, clockMillis = { labNow }, logInfo = {}, logError = {})
        hub.updateHeightCm(170)
        hub.start()
        labGateway.emit(SensorTypeKey.GRAVITY, floatArrayOf(0f, 9.81f, 0f), 1_000L)
        labGateway.emit(SensorTypeKey.ROTATION_VECTOR, floatArrayOf(180f, 0f), 1_000L)
        labGateway.emit(SensorTypeKey.GYROSCOPE, floatArrayOf(0f, 0.2f, 0f), 1_000L)
        labGateway.emit(SensorTypeKey.LINEAR_ACCELERATION, floatArrayOf(0f, 2.0f, 0f), 1_000L)
        labGateway.emit(SensorTypeKey.STEP_DETECTOR, floatArrayOf(1f), 1_000L)
        labNow = 1_400L
        hub.tickCadence()
        assertEquals(1, hub.state.value.acceptedSteps)
        assertEquals(2, hub.state.value.pathPoints.size)
        assertTrue(hub.state.value.netDisplacementMeters > 0.5f)
        assertTrue(hub.state.value.pathLengthMeters > 0.5f)
    }
}

private class FakePdrLabGateway : SensorGateway {
    private val handlers = mutableMapOf<SensorTypeKey, (SensorSample) -> Unit>()
    override fun availableSensors(): Map<SensorTypeKey, Boolean> =
        SensorTypeKey.entries.associateWith { true }

    override fun register(
        type: SensorTypeKey,
        onSample: (SensorSample) -> Unit,
        onAccuracy: (Int) -> Unit,
    ): Boolean {
        handlers[type] = onSample
        return true
    }

    override fun unregisterAll() {
        handlers.clear()
    }

    fun emit(type: SensorTypeKey, values: FloatArray, ts: Long) {
        handlers[type]?.invoke(SensorSample(type, values, ts, 3))
    }
}
