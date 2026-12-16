package com.riseup.alarm.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StepFilterAndCadenceTest {

    @Test
    fun intervalBoundary_280msAccepted_279msRejected() {
        val filter = StepFilter(
            stepMinIntervalMs = 280,
            stepGyroMax = 3.0f,
            stepAccelMin = 1.0f,
        )
        listOf(1_000L, 1_279L, 1_280L).forEach { ts ->
            filter.onGyroSample(ts, 0.5f)
            filter.onVerticalAccelSample(ts, 1.5f)
        }

        assertTrue(filter.recordStepNow(1_000L))
        assertFalse(filter.recordStepNow(1_279L))
        assertTrue(filter.recordStepNow(1_280L))
        assertEquals(2, filter.acceptedCount)
        assertEquals(1, filter.rejectedCount)
    }

    @Test
    fun gyroAndVerticalAccelWindows_rejectShakingAndLowBounce() {
        val filter = StepFilter(
            stepMinIntervalMs = 280,
            stepGyroMax = 3.0f,
            stepAccelMin = 1.0f,
        )

        // Step 1 at 1_000: gyro mean within +-300 ms is > 3.0 -> rejected
        filter.onGyroSample(700L, 4.0f)
        filter.onGyroSample(1_250L, 4.2f)
        filter.onVerticalAccelSample(1_000L, 2.0f)
        assertFalse(filter.recordStepNow(1_000L))

        // Step 2 at 2_000: good gyro, but vertical accel peak within +-250 ms < 1.0 -> rejected
        filter.onGyroSample(2_000L, 0.8f)
        filter.onVerticalAccelSample(1_750L, 0.9f)
        filter.onVerticalAccelSample(2_250L, -0.8f)
        assertFalse(filter.recordStepNow(2_000L))

        // Step 3 at 3_000: vertical peak >= 1.0 inside +-250 ms and gyro outside +-300 ms ignored -> accepted
        filter.onGyroSample(2_650L, 9.0f) // outside +-300 ms
        filter.onGyroSample(3_000L, 1.2f)
        filter.onVerticalAccelSample(3_250L, -1.3f) // inside +-250 ms
        assertTrue(filter.recordStepNow(3_000L))
        assertEquals(1, filter.acceptedCount)
        assertEquals(2, filter.rejectedCount)
    }

    @Test
    fun cadence110Accepted_109NotCounted_andWindowPrunesAfter10Seconds() {
        // Use a 60 s window to verify exact integer cadence 110 vs 109 boundaries cleanly.
        val exactBoundaryTracker = CadenceTracker(spotWindowMs = 60_000, spotMinCadenceSpm = 110)
        for (i in 0 until 109) {
            val t = i * 500L
            exactBoundaryTracker.recordAcceptedStep(t)
        }
        // Step at t = 60_000 fills window; 109 total -> 109 spm -> NOT counted.
        val r109 = exactBoundaryTracker.evaluate(60_000L)
        assertTrue(r109.firstWindowFilled)
        assertEquals(109, r109.cadenceRoundedSpm)
        assertFalse(r109.shouldCountSteps)

        // Add 1 more step at 60_000 -> 110 steps in window -> 110 spm -> COUNTED.
        val (counted110, state110) = exactBoundaryTracker.recordAcceptedStep(60_000L)
        assertTrue(counted110)
        assertEquals(110, state110.cadenceRoundedSpm)

        // Rolling 10 s window boundary: steps older than 10 s leave the window.
        val tracker10s = CadenceTracker(spotWindowMs = 10_000, spotMinCadenceSpm = 110)
        tracker10s.recordAcceptedStep(1_000L)
        assertEquals(1, tracker10s.stepsInWindow(11_000L)) // 10_000 ms old -> still inside
        assertEquals(0, tracker10s.stepsInWindow(11_001L)) // 10_001 ms old -> evicted
    }

    @Test
    fun accelFallbackDetector_peaksAbove11_5With280msSpacing() {
        val detector = AccelStepFallbackDetector(thresholdMps2 = 11.5f, minPeakIntervalMs = 280L)
        // Resting at 9.8 -> no step
        assertNull(detector.consumeAccel(0L, 0f, 9.81f, 0f))

        // Peak at t = 100 ms (mag = 12.5 > 11.5)
        assertNull(detector.consumeAccel(80L, 0f, 11.8f, 0f))
        assertNull(detector.consumeAccel(100L, 0f, 12.5f, 0f))
        assertEquals(100L, detector.consumeAccel(120L, 0f, 10.2f, 0f))

        // Second peak only 250 ms later (t = 350) -> ignored (< 280 ms)
        assertNull(detector.consumeAccel(350L, 0f, 13.0f, 0f))
        assertNull(detector.consumeAccel(370L, 0f, 10.0f, 0f))

        // Third peak 300 ms after first (t = 400) -> emitted
        assertNull(detector.consumeAccel(400L, 0f, 12.2f, 0f))
        assertEquals(400L, detector.consumeAccel(420L, 0f, 9.9f, 0f))
    }

    @Test
    fun sensorHub_tracksAcceptedAndRejectedStepsViaSharedFilter() {
        val availability = SensorTypeKey.entries.associateWith { true }
        val gateway = FakeStepLabGateway(availability)
        var now = 1_000L
        val hub = SensorHub(
            gateway = gateway,
            clockMillis = { now },
            logInfo = {},
            logError = {},
        )
        hub.start()
        gateway.emit(SensorTypeKey.GRAVITY, floatArrayOf(0f, 9.81f, 0f), 1_000L)

        // Valid step at 1_000 with low gyro and sufficient vertical accel, then flushed at 1_400
        gateway.emit(SensorTypeKey.GYROSCOPE, floatArrayOf(0f, 0.5f, 0f), 1_000L)
        gateway.emit(SensorTypeKey.LINEAR_ACCELERATION, floatArrayOf(0f, 1.5f, 0f), 1_000L)
        gateway.emit(SensorTypeKey.STEP_DETECTOR, floatArrayOf(1f), 1_000L)

        // High gyro step at 1_500 -> rejected when flushed at 2_000
        gateway.emit(SensorTypeKey.GYROSCOPE, floatArrayOf(0f, 5.0f, 0f), 1_500L)
        gateway.emit(SensorTypeKey.LINEAR_ACCELERATION, floatArrayOf(0f, 1.5f, 0f), 1_500L)
        gateway.emit(SensorTypeKey.STEP_DETECTOR, floatArrayOf(1f), 1_500L)

        now = 2_000L
        hub.tickCadence()

        assertEquals(2, hub.state.value.stepsTotal)
        assertEquals(1, hub.state.value.acceptedSteps)
        assertEquals(1, hub.state.value.rejectedSteps)
    }
}

private class FakeStepLabGateway(
    private val availability: Map<SensorTypeKey, Boolean>,
) : SensorGateway {
    private val handlers = mutableMapOf<SensorTypeKey, (SensorSample) -> Unit>()
    override fun availableSensors(): Map<SensorTypeKey, Boolean> = availability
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
