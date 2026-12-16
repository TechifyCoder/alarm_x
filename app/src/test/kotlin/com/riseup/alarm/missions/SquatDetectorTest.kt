package com.riseup.alarm.missions

import com.riseup.alarm.sensors.SensorHub
import com.riseup.alarm.sensors.SensorGateway
import com.riseup.alarm.sensors.SensorSample
import com.riseup.alarm.sensors.SensorTypeKey
import com.riseup.alarm.sensors.uprightTiltDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SquatDetectorTest {

    @Test
    fun slowValidSquat_countsRepAndTracksThreePhases() {
        val detector = SquatDetector()
        val trace = buildSquatTrace(
            startMs = 1_000L,
            durationMs = 2_400L,
            peak1 = 2.1f,
            peak2 = 2.4f,
            peak3 = 1.9f,
        )

        var sawDown1 = false
        var sawUp2 = false
        var sawDown3 = false
        val events = mutableListOf<SquatEvent>()

        trace.forEach { sample ->
            val event = detector.consume(sample.tMs, sample.aV, sample.gyro, sample.tilt)
            when (detector.phase) {
                SquatPhase.DOWN_1 -> sawDown1 = true
                SquatPhase.UP_2 -> sawUp2 = true
                SquatPhase.DOWN_3 -> sawDown3 = true
                SquatPhase.IDLE -> Unit
            }
            if (event != null) events += event
        }

        assertTrue(sawDown1)
        assertTrue(sawUp2)
        assertTrue(sawDown3)
        assertEquals(SquatPhase.IDLE, detector.phase)
        assertEquals(1, events.size)
        val counted = events.single() as SquatEvent.RepCounted
        assertEquals(1.9f, counted.minExcursionPeak, 0.01f)
        assertEquals(2_400L, counted.durationMs)
    }

    @Test
    fun cycleBoundaryTiming_1190msTooFast_1200msAccepted_4000msAccepted_4010msTooSlow() {
        val detector = SquatDetector(minCycleMs = 1200, maxCycleMs = 4000, initialThreshold = 1.5f)

        val tooFast = feedTrace(detector, buildSquatTrace(startMs = 0L, durationMs = 1_190L))
        assertEquals(listOf(SquatEvent.RepRejected(SquatRejectReason.TOO_FAST, 1_190L)), tooFast)

        val minAccepted = feedTrace(detector, buildSquatTrace(startMs = 2_000L, durationMs = 1_200L))
        assertEquals(1, minAccepted.size)
        assertTrue(minAccepted.single() is SquatEvent.RepCounted)

        val maxAccepted = feedTrace(detector, buildSquatTrace(startMs = 5_000L, durationMs = 4_000L))
        assertEquals(1, maxAccepted.size)
        assertTrue(maxAccepted.single() is SquatEvent.RepCounted)

        val tooSlow = feedTrace(detector, buildSquatTrace(startMs = 10_000L, durationMs = 4_010L))
        assertEquals(listOf(SquatEvent.RepRejected(SquatRejectReason.TOO_SLOW, 4_010L)), tooSlow)
    }

    @Test
    fun wristShakeTrace_rejectedAsShaking() {
        val detector = SquatDetector(maxGyroMag = 2.5f)
        val trace = buildSquatTrace(
            startMs = 0L,
            durationMs = 1_000L, // Fast wrist shake with high gyro should report SHAKING, not TOO_FAST
            gyroMid = 3.2f,
        )
        val events = feedTrace(detector, trace)
        assertEquals(1, events.size)
        val rejected = events.single() as SquatEvent.RepRejected
        assertEquals(SquatRejectReason.SHAKING, rejected.reason)
        assertEquals(SquatRejectReason.SHAKING, detector.lastRejectReason)
    }

    @Test
    fun tiltedTrace_rejectedAsTilted() {
        val detector = SquatDetector(maxTiltDeg = 35)
        val trace = buildSquatTrace(
            startMs = 0L,
            durationMs = 2_000L,
            tiltStart = 42f,
        )
        val events = feedTrace(detector, trace)
        assertEquals(1, events.size)
        assertEquals(SquatRejectReason.TILTED, (events.single() as SquatEvent.RepRejected).reason)
    }

    @Test
    fun lowPeakTrace_rejectedAsWeak() {
        val detector = SquatDetector(initialThreshold = 1.5f)

        // All three excursions below T = 1.5
        val allWeak = buildSquatTrace(
            startMs = 0L,
            durationMs = 2_000L,
            peak1 = 0.9f,
            peak2 = 1.0f,
            peak3 = 0.85f,
        )
        val eventsAllWeak = feedTrace(detector, allWeak)
        assertEquals(1, eventsAllWeak.size)
        assertEquals(SquatRejectReason.WEAK, (eventsAllWeak.single() as SquatEvent.RepRejected).reason)

        // Only middle excursion below T = 1.5
        val partialWeak = buildSquatTrace(
            startMs = 3_000L,
            durationMs = 2_000L,
            peak1 = 2.0f,
            peak2 = 1.1f,
            peak3 = 2.0f,
        )
        val eventsPartial = feedTrace(detector, partialWeak)
        assertEquals(1, eventsPartial.size)
        assertEquals(SquatRejectReason.WEAK, (eventsPartial.single() as SquatEvent.RepRejected).reason)
    }

    @Test
    fun thirtyRepsInARow_counts30AndDuplicateTimestampsDoNotCrash() {
        val detector = SquatDetector()
        var counted = 0
        var t = 1_000L

        repeat(30) {
            val trace = buildSquatTrace(startMs = t, durationMs = 1_800L)
            trace.forEach { s ->
                // Emit each sample twice with duplicate timestamps on every 5th sample.
                val ev1 = detector.consume(s.tMs, s.aV, s.gyro, s.tilt)
                if (ev1 is SquatEvent.RepCounted) counted++
                val ev2 = detector.consume(s.tMs, s.aV, s.gyro, s.tilt)
                if (ev2 is SquatEvent.RepCounted) counted++
            }
            t += 2_200L
        }

        assertEquals(30, counted)
    }

    @Test
    fun calibrationAndUprightTilt_andSensorHubIntegration() {
        // Calibration formula: T = 0.6 * minPeak clamped to 0.8..3.0
        assertEquals(0.8f, calibratedSquatThreshold(1.0f), 0.001f)
        assertEquals(1.2f, calibratedSquatThreshold(2.0f), 0.001f)
        assertEquals(3.0f, calibratedSquatThreshold(6.0f), 0.001f)

        // Portrait upright (+Y) = 0 deg tilt, laid flat (+Z) = 90 deg tilt
        assertEquals(0f, uprightTiltDegrees(0f, 9.81f, 0f), 0.01f)
        assertEquals(90f, uprightTiltDegrees(0f, 0f, 9.81f), 0.01f)

        // Verify SensorHub surfaces squatPhase & lastSquatRejectReason
        val gateway = FakeLabGateway()
        val hub = SensorHub(gateway = gateway, logInfo = {}, logError = {})
        hub.start()
        gateway.emit(SensorTypeKey.GRAVITY, floatArrayOf(0f, 9.81f, 0f), 100L)
        gateway.emit(SensorTypeKey.GYROSCOPE, floatArrayOf(0f, 0f, 0f), 100L)

        // Start downward phase -> phase updates in SensorSnapshot
        gateway.emit(SensorTypeKey.LINEAR_ACCELERATION, floatArrayOf(0f, -2.0f, 0f), 200L)
        assertEquals(SquatPhase.DOWN_1, hub.state.value.squatPhase)

        // Finish too quickly -> lastSquatRejectReason updates to TOO_FAST
        gateway.emit(SensorTypeKey.LINEAR_ACCELERATION, floatArrayOf(0f, 2.0f, 0f), 500L)
        assertEquals(SquatPhase.UP_2, hub.state.value.squatPhase)
        gateway.emit(SensorTypeKey.LINEAR_ACCELERATION, floatArrayOf(0f, -2.0f, 0f), 800L)
        assertEquals(SquatPhase.DOWN_3, hub.state.value.squatPhase)
        gateway.emit(SensorTypeKey.LINEAR_ACCELERATION, floatArrayOf(0f, 0f, 0f), 1_000L)
        assertEquals(SquatPhase.IDLE, hub.state.value.squatPhase)
        assertEquals(SquatRejectReason.TOO_FAST, hub.state.value.lastSquatRejectReason)

        hub.stop()
        assertFalse(hub.state.value.isListening)
        assertNull(hub.state.value.squatRepsInLab.let { if (it == 0) null else it })
    }
}

internal data class TraceSample(
    val tMs: Long,
    val aV: Float,
    val gyro: Float,
    val tilt: Float,
)

internal fun buildSquatTrace(
    startMs: Long,
    durationMs: Long,
    peak1: Float = 2.0f,
    peak2: Float = 2.2f,
    peak3: Float = 2.0f,
    gyroStart: Float = 0.4f,
    gyroMid: Float = 0.5f,
    tiltStart: Float = 8f,
): List<TraceSample> {
    val q1 = startMs + (durationMs * 0.25).toLong()
    val mid = startMs + (durationMs * 0.45).toLong()
    val q2 = startMs + (durationMs * 0.65).toLong()
    val q3 = startMs + (durationMs * 0.85).toLong()
    val end = startMs + durationMs

    return listOf(
        TraceSample(startMs, -peak1, gyroStart, tiltStart),
        TraceSample(q1, 0f, gyroStart, tiltStart),
        TraceSample(mid, peak2, gyroMid, tiltStart),
        TraceSample(q2, 0f, gyroMid, tiltStart),
        TraceSample(q3, -peak3, gyroStart, tiltStart),
        TraceSample(end, 0f, gyroStart, tiltStart),
    )
}

private fun feedTrace(detector: SquatDetector, trace: List<TraceSample>): List<SquatEvent> =
    trace.mapNotNull { s -> detector.consume(s.tMs, s.aV, s.gyro, s.tilt) }

private class FakeLabGateway : SensorGateway {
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
