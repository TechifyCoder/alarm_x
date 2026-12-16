package com.riseup.alarm.sensors

import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.ui.settings.ActivityPermissionResultAction
import com.riseup.alarm.ui.settings.ActivityPermissionStartAction
import com.riseup.alarm.ui.settings.decideActivityPermissionResult
import com.riseup.alarm.ui.settings.decideActivityPermissionStartAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorHubLogicTest {

    @Test
    fun idleAndOnStop_noWorkBeforeStartAndUnregistersAllOnLeave() {
        val gateway = FakeSensorGateway(
            SensorTypeKey.entries.associateWith { true },
        )
        var now = 1_000L
        val infoLogs = mutableListOf<String>()
        val hub = SensorHub(
            gateway = gateway,
            clockMillis = { now },
            logInfo = infoLogs::add,
            logError = {},
        )

        // Idle when screen not started: zero listeners registered.
        assertEquals(0, gateway.registeredTypes.size)
        assertFalse(hub.state.value.isListening)
        hub.tickCadence()
        assertEquals(0, gateway.unregisterAllCalls)

        hub.start()
        assertTrue(hub.state.value.isListening)
        assertEquals(6, gateway.registeredTypes.size)

        // Leave screen (onStop).
        hub.onStop()
        assertFalse(hub.state.value.isListening)
        assertEquals(0, gateway.registeredTypes.size)
        assertEquals(1, gateway.unregisterAllCalls)
        assertTrue(infoLogs.contains(SensorHub.LOG_UNREGISTERED))

        // Second stop / dispose is idempotent and does not duplicate log.
        hub.onStop()
        assertEquals(1, infoLogs.count { it == SensorHub.LOG_UNREGISTERED })
    }

    @Test
    fun missingSensor_showsMissingAndNoCrash() {
        val availability = SensorTypeKey.entries.associateWith { key ->
            key != SensorTypeKey.GYROSCOPE && key != SensorTypeKey.LINEAR_ACCELERATION
        }
        val gateway = FakeSensorGateway(availability)
        val hub = SensorHub(
            gateway = gateway,
            logInfo = {},
            logError = {},
        )

        hub.start()
        assertFalse(hub.state.value.availability.getValue(SensorTypeKey.GYROSCOPE))
        assertFalse(hub.state.value.availability.getValue(SensorTypeKey.LINEAR_ACCELERATION))
        assertFalse(hub.state.value.hasStepFallbackWarning)
        assertEquals(4, gateway.registeredTypes.size)

        gateway.emit(SensorTypeKey.STEP_DETECTOR, floatArrayOf(1f), 1_000L, 3)
        assertEquals(1, hub.state.value.stepsTotal)
        hub.stop()
    }

    @Test
    fun missingStepDetectorAndAccelerometer_setsWarningAndLogsError() {
        val availability = mapOf(
            SensorTypeKey.STEP_DETECTOR to false,
            SensorTypeKey.ACCELEROMETER to false,
            SensorTypeKey.GRAVITY to true,
            SensorTypeKey.LINEAR_ACCELERATION to false,
            SensorTypeKey.GYROSCOPE to true,
            SensorTypeKey.ROTATION_VECTOR to true,
        )
        val gateway = FakeSensorGateway(availability)
        val errors = mutableListOf<String>()
        val hub = SensorHub(
            gateway = gateway,
            logInfo = {},
            logError = errors::add,
        )

        assertTrue(hub.state.value.hasStepFallbackWarning)
        hub.start()
        assertTrue(errors.contains(SensorHub.ERROR_NO_STEP_OR_ACCEL))
    }

    @Test
    fun permissionDecisionHelpers_coverGrantedDeniedAndPermanentDenial() {
        assertEquals(
            ActivityPermissionStartAction.START_SENSORS,
            decideActivityPermissionStartAction(sdkInt = 28, hasPermission = false),
        )
        assertEquals(
            ActivityPermissionStartAction.SHOW_RATIONALE,
            decideActivityPermissionStartAction(sdkInt = 29, hasPermission = false),
        )
        assertEquals(
            ActivityPermissionStartAction.START_SENSORS,
            decideActivityPermissionStartAction(sdkInt = 35, hasPermission = true),
        )

        assertEquals(
            ActivityPermissionResultAction.START_SENSORS,
            decideActivityPermissionResult(granted = true, shouldShowRationale = false),
        )
        assertEquals(
            ActivityPermissionResultAction.SHOW_DENIED_MESSAGE,
            decideActivityPermissionResult(granted = false, shouldShowRationale = true),
        )
        assertEquals(
            ActivityPermissionResultAction.SHOW_PERMANENT_DENIAL_DIALOG,
            decideActivityPermissionResult(granted = false, shouldShowRationale = false),
        )
    }

    @Test
    fun cadenceAndSensorMath_computeExpectedValues() {
        val window = CadenceWindow(windowMillis = 10_000L)
        for (i in 0 until 10) {
            window.recordStep(1_000L + i * 500L)
        }
        assertEquals(60f, window.cadenceSpm(9_500L), 0.01f)
        // After 10 s window elapses without new steps, cadence drops to 0.
        assertEquals(0f, window.cadenceSpm(25_000L), 0.01f)

        assertEquals(5f, gyroMagnitude(3f, 4f, 0f), 0.001f)
        assertEquals(0f, phoneTiltDegrees(0f, 0f, 9.81f), 0.01f)
        assertEquals(90f, phoneTiltDegrees(0f, 9.81f, 0f), 0.01f)
        assertEquals(2.5f, verticalLinearAcceleration(0f, 0f, 2.5f, 0f, 0f, 9.81f), 0.001f)
        // Zero gravity falls back safely to az.
        assertEquals(1.75f, verticalLinearAcceleration(0.4f, 0.2f, 1.75f, 0f, 0f, 0f), 0.001f)

        val smoother = CircularHeadingSmoother()
        smoother.add(358f, maxSteps = 2)
        val wrapped = smoother.add(2f, maxSteps = 2)
        assertTrue(wrapped < 0.1f || wrapped > 359.9f)

        assertEquals(SensorAccuracyLabel.HIGH, accuracyFromAndroidValue(3))
        assertEquals(SensorAccuracyLabel.MEDIUM, accuracyFromAndroidValue(2))
        assertEquals(SensorAccuracyLabel.LOW, accuracyFromAndroidValue(1))
        assertEquals(SensorAccuracyLabel.UNRELIABLE, accuracyFromAndroidValue(0))
        assertEquals(SensorAccuracyLabel.UNRELIABLE, accuracyFromAndroidValue(-1))
    }

    @Test
    fun formatSensorDebugLog_includesDeviceSensorsConfigAndLast30Lines() {
        val fakeLines = (1..50).map { idx -> "2026-12-16T15:00:00.000+05:30 I/Test line_$idx" }
        val availability = mapOf(
            SensorTypeKey.STEP_DETECTOR to true,
            SensorTypeKey.GRAVITY to true,
            SensorTypeKey.LINEAR_ACCELERATION to false,
            SensorTypeKey.GYROSCOPE to true,
            SensorTypeKey.ROTATION_VECTOR to true,
            SensorTypeKey.ACCELEROMETER to true,
        )
        val text = formatSensorDebugLog(
            deviceModel = "Google Pixel 8",
            androidVersion = "15 (SDK 35)",
            availability = availability,
            devConfig = DevConfig(),
            lastLogLines = fakeLines,
        )

        assertTrue(text.contains("Device: Google Pixel 8"))
        assertTrue(text.contains("Android: 15 (SDK 35)"))
        assertTrue(text.contains("STEP_DETECTOR=Available"))
        assertTrue(text.contains("LINEAR_ACCELERATION=Missing"))
        assertTrue(text.contains("STEP_MIN_INTERVAL_MS=280"))
        assertTrue(text.contains("STRIDE_FACTOR=0.43"))
        assertTrue(text.contains("AppLog (last 30):"))
        assertTrue(text.contains("line_21"))
        assertTrue(text.contains("line_50"))
        assertFalse(text.contains("line_20\n"))
    }

    @Test
    fun hubProcessesAllSensorTypes_andIgnoresEventsAfterStop() {
        val gateway = FakeSensorGateway(SensorTypeKey.entries.associateWith { true })
        val hub = SensorHub(
            gateway = gateway,
            clockMillis = { 5_000L },
            logInfo = {},
            logError = {},
        )
        hub.updateHeadingSmoothSteps(1)
        hub.start()

        gateway.emit(SensorTypeKey.GRAVITY, floatArrayOf(0f, 0f, 9.81f), 5_000L, 3)
        gateway.emit(SensorTypeKey.LINEAR_ACCELERATION, floatArrayOf(0f, 0f, 1.8f), 5_000L, 3)
        gateway.emit(SensorTypeKey.GYROSCOPE, floatArrayOf(3f, 4f, 0f), 5_000L, 3)
        gateway.emit(SensorTypeKey.ROTATION_VECTOR, floatArrayOf(90f), 5_000L, 2)
        gateway.emit(SensorTypeKey.STEP_DETECTOR, floatArrayOf(2f), 5_000L, 3)

        val active = hub.state.value
        assertEquals(0f, active.phoneTiltDegrees, 0.01f)
        assertEquals(1.8f, active.verticalLinearAccel, 0.01f)
        assertEquals(5f, active.gyroMagnitude, 0.01f)
        assertEquals(90f, active.headingDegrees ?: -1f, 0.01f)
        assertEquals(SensorAccuracyLabel.MEDIUM, active.headingAccuracy)
        assertEquals(2, active.stepsTotal)

        hub.onStop()
        gateway.emit(SensorTypeKey.STEP_DETECTOR, floatArrayOf(1f), 6_000L, 3)
        assertEquals(2, hub.state.value.stepsTotal)
    }
}

private class FakeSensorGateway(
    private val availability: Map<SensorTypeKey, Boolean>,
) : SensorGateway {
    val registeredTypes = mutableSetOf<SensorTypeKey>()
    var unregisterAllCalls = 0
    private val sampleHandlers = mutableMapOf<SensorTypeKey, (SensorSample) -> Unit>()
    private val accuracyHandlers = mutableMapOf<SensorTypeKey, (Int) -> Unit>()

    override fun availableSensors(): Map<SensorTypeKey, Boolean> = availability

    override fun register(
        type: SensorTypeKey,
        onSample: (SensorSample) -> Unit,
        onAccuracy: (Int) -> Unit,
    ): Boolean {
        if (availability[type] != true) return false
        registeredTypes += type
        sampleHandlers[type] = onSample
        accuracyHandlers[type] = onAccuracy
        return true
    }

    override fun unregisterAll() {
        unregisterAllCalls += 1
        registeredTypes.clear()
        sampleHandlers.clear()
        accuracyHandlers.clear()
    }

    fun emit(type: SensorTypeKey, values: FloatArray, timestampMillis: Long, accuracy: Int) {
        sampleHandlers[type]?.invoke(SensorSample(type, values, timestampMillis, accuracy))
    }
}
