package com.riseup.alarm.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.missions.PdrTracker
import com.riseup.alarm.missions.SquatDetector
import com.riseup.alarm.missions.SquatEvent
import com.riseup.alarm.missions.computeStrideMeters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class SensorSample(
    val type: SensorTypeKey,
    val values: FloatArray,
    val timestampMillis: Long,
    val accuracy: Int,
)

interface SensorGateway {
    fun availableSensors(): Map<SensorTypeKey, Boolean>

    fun register(
        type: SensorTypeKey,
        onSample: (SensorSample) -> Unit,
        onAccuracy: (Int) -> Unit,
    ): Boolean

    fun unregisterAll()
}

class AndroidSensorGateway(
    context: Context,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) : SensorGateway {
    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val activeListeners = mutableListOf<SensorEventListener>()

    override fun availableSensors(): Map<SensorTypeKey, Boolean> {
        val manager = sensorManager
            ?: return SensorTypeKey.entries.associateWith { false }
        return SensorTypeKey.entries.associateWith { key ->
            manager.getDefaultSensor(key.toAndroidType()) != null
        }
    }

    override fun register(
        type: SensorTypeKey,
        onSample: (SensorSample) -> Unit,
        onAccuracy: (Int) -> Unit,
    ): Boolean {
        val manager = sensorManager ?: return false
        val sensor = manager.getDefaultSensor(type.toAndroidType()) ?: return false

        val rotationMatrix = if (type == SensorTypeKey.ROTATION_VECTOR) FloatArray(9) else null
        val remappedMatrix = if (type == SensorTypeKey.ROTATION_VECTOR) FloatArray(9) else null
        val orientationAngles = if (type == SensorTypeKey.ROTATION_VECTOR) FloatArray(3) else null

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val values = if (type == SensorTypeKey.ROTATION_VECTOR &&
                    rotationMatrix != null &&
                    remappedMatrix != null &&
                    orientationAngles != null &&
                    event.values.size >= 3
                ) {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    SensorManager.getOrientation(rotationMatrix, orientationAngles)
                    val flatDeg = normalizeDegrees(
                        Math.toDegrees(orientationAngles[0].toDouble()).toFloat(),
                    )
                    SensorManager.remapCoordinateSystem(
                        rotationMatrix,
                        SensorManager.AXIS_X,
                        SensorManager.AXIS_Z,
                        remappedMatrix,
                    )
                    SensorManager.getOrientation(remappedMatrix, orientationAngles)
                    val uprightDeg = normalizeDegrees(
                        Math.toDegrees(orientationAngles[0].toDouble()).toFloat(),
                    )
                    floatArrayOf(flatDeg, uprightDeg)
                } else {
                    event.values.copyOf()
                }
                onSample(
                    SensorSample(
                        type = type,
                        values = values,
                        timestampMillis = clockMillis(),
                        accuracy = event.accuracy,
                    ),
                )
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
                onAccuracy(accuracy)
            }
        }

        val registered = manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        if (registered) {
            activeListeners += listener
        }
        return registered
    }

    override fun unregisterAll() {
        val manager = sensorManager
        if (manager != null) {
            activeListeners.forEach { listener ->
                runCatching { manager.unregisterListener(listener) }
            }
        }
        activeListeners.clear()
    }

    private fun SensorTypeKey.toAndroidType(): Int = when (this) {
        SensorTypeKey.STEP_DETECTOR -> Sensor.TYPE_STEP_DETECTOR
        SensorTypeKey.GRAVITY -> Sensor.TYPE_GRAVITY
        SensorTypeKey.LINEAR_ACCELERATION -> Sensor.TYPE_LINEAR_ACCELERATION
        SensorTypeKey.GYROSCOPE -> Sensor.TYPE_GYROSCOPE
        SensorTypeKey.ROTATION_VECTOR -> Sensor.TYPE_ROTATION_VECTOR
        SensorTypeKey.ACCELEROMETER -> Sensor.TYPE_ACCELEROMETER
    }
}

/**
 * Lifecycle-safe coordinator for Sensor Lab telemetry. Registers listeners only after [start]
 * while the screen is active and unregisters all listeners on [onStop] / [stop].
 */
class SensorHub(
    private val gateway: SensorGateway,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", TAG, msg) },
    private val logError: (String) -> Unit = { msg -> AppLog.log("E", TAG, msg) },
) {
    private val lock = Any()
    private val cadenceWindow = CadenceWindow()
    private val headingSmoother = CircularHeadingSmoother()

    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 0f
    private var hasGravityEstimate = false
    private var latestGyroMag = 0f
    private var latestUprightTiltDeg = 0f
    private var headingSmoothSteps = DevConfig.DEFAULT_HEADING_SMOOTH_STEPS
    private var heightCm = SettingsStore.DEFAULT_HEIGHT_CM
    private var strideFactor = DevConfig.DEFAULT_STRIDE_FACTOR
    private val headingProvider = HeadingProvider()
    private val squatDetector = SquatDetector()
    private val stepFilter = StepFilter()
    private val accelStepFallback = AccelStepFallbackDetector()
    private val pdrTracker = PdrTracker(
        strideMeters = computeStrideMeters(heightCm, strideFactor),
    )
    private var isListeningInternal = false

    private val _state = MutableStateFlow(
        SensorSnapshot(availability = gateway.availableSensors()),
    )
    val state: StateFlow<SensorSnapshot> = _state.asStateFlow()

    fun refreshAvailability(): Map<SensorTypeKey, Boolean> {
        val availability = gateway.availableSensors()
        _state.update { it.copy(availability = availability) }
        return availability
    }

    fun updateHeadingSmoothSteps(steps: Int) {
        synchronized(lock) {
            headingSmoothSteps = steps.coerceIn(
                DevConfig.HEADING_SMOOTH_STEPS_MIN,
                DevConfig.HEADING_SMOOTH_STEPS_MAX,
            )
        }
    }

    fun updateHeightCm(heightCm: Int) {
        synchronized(lock) {
            this.heightCm = heightCm.coerceIn(
                SettingsStore.MIN_HEIGHT_CM,
                SettingsStore.MAX_HEIGHT_CM,
            )
            pdrTracker.updateStrideMeters(computeStrideMeters(this.heightCm, strideFactor))
        }
    }

    fun updateDevConfig(config: DevConfig) {
        val safe = config.clamped()
        synchronized(lock) {
            headingSmoothSteps = safe.headingSmoothSteps
            strideFactor = safe.strideFactor
            pdrTracker.updateStrideMeters(computeStrideMeters(heightCm, strideFactor))
            squatDetector.updateConfig(
                minCycleMs = safe.squatMinCycleMs,
                maxCycleMs = safe.squatMaxCycleMs,
                maxGyroMag = safe.squatGyroMax,
                maxTiltDeg = safe.squatTiltMaxDeg,
                threshold = safe.squatMinPeak,
            )
            stepFilter.updateConfig(
                stepMinIntervalMs = safe.stepMinIntervalMs,
                stepGyroMax = safe.stepGyroMax,
                stepAccelMin = safe.stepAccelMin,
            )
        }
    }

    fun start() {
        synchronized(lock) {
            if (isListeningInternal) return
            val availability = gateway.availableSensors()
            cadenceWindow.reset()
            headingSmoother.reset()
            headingProvider.reset()
            squatDetector.reset()
            stepFilter.reset()
            accelStepFallback.reset()
            pdrTracker.reset()
            gravityX = 0f
            gravityY = 0f
            gravityZ = 0f
            hasGravityEstimate = false
            latestGyroMag = 0f
            latestUprightTiltDeg = 0f

            if (availability[SensorTypeKey.STEP_DETECTOR] != true &&
                availability[SensorTypeKey.ACCELEROMETER] != true
            ) {
                logError(ERROR_NO_STEP_OR_ACCEL)
            }

            var registeredCount = 0
            SensorTypeKey.entries.forEach { key ->
                if (availability[key] == true) {
                    val ok = gateway.register(
                        type = key,
                        onSample = ::handleSample,
                        onAccuracy = { accuracy -> handleAccuracy(key, accuracy) },
                    )
                    if (ok) {
                        registeredCount += 1
                    }
                }
            }

            isListeningInternal = true
            _state.value = SensorSnapshot(
                isListening = true,
                availability = availability,
            )
            logInfo("$LOG_REGISTERED count=$registeredCount")
        }
    }

    fun onStop() {
        stop()
    }

    fun stop() {
        synchronized(lock) {
            val wasListening = isListeningInternal
            gateway.unregisterAll()
            isListeningInternal = false
            squatDetector.reset()
            stepFilter.reset()
            accelStepFallback.reset()
            headingProvider.reset()
            _state.update {
                it.copy(
                    isListening = false,
                    squatPhase = squatDetector.phase,
                )
            }
            if (wasListening) {
                logInfo(LOG_UNREGISTERED)
            }
        }
    }

    fun tickCadence() {
        synchronized(lock) {
            if (!isListeningInternal) return
            val nowMs = clockMillis()
            flushStepsLocked(nowMs)
            val spm = cadenceWindow.cadenceSpm(nowMs)
            _state.update {
                it.copy(
                    cadenceSpm = spm,
                    acceptedSteps = stepFilter.acceptedCount,
                    rejectedSteps = stepFilter.rejectedCount,
                    pathPoints = pdrTracker.pathPoints,
                    netDisplacementMeters = pdrTracker.netDisplacement,
                    pathLengthMeters = pdrTracker.pathLength,
                )
            }
        }
    }

    private fun flushStepsLocked(nowMs: Long) {
        val accepted = stepFilter.flushReady(nowMs)
        for (@Suppress("UNUSED_VARIABLE") stepMs in accepted) {
            val heading = headingProvider.sampleAtAcceptedStep(headingSmoothSteps)
            pdrTracker.recordStep(heading)
        }
    }

    private fun handleSample(sample: SensorSample) {
        synchronized(lock) {
            if (!isListeningInternal) return
            when (sample.type) {
                SensorTypeKey.STEP_DETECTOR -> {
                    val stepDelta = if (sample.values.isNotEmpty() && sample.values[0] >= 1f) {
                        sample.values[0].toInt().coerceAtLeast(1)
                    } else {
                        1
                    }
                    repeat(stepDelta) {
                        cadenceWindow.recordStep(sample.timestampMillis)
                        stepFilter.submitStep(sample.timestampMillis)
                    }
                    val spm = cadenceWindow.cadenceSpm(sample.timestampMillis)
                    _state.update { current ->
                        current.copy(
                            stepsTotal = current.stepsTotal + stepDelta,
                            cadenceSpm = spm,
                        )
                    }
                }

                SensorTypeKey.GRAVITY -> {
                    if (sample.values.size >= 3) {
                        gravityX = sample.values[0]
                        gravityY = sample.values[1]
                        gravityZ = sample.values[2]
                        hasGravityEstimate = true
                        headingProvider.onGravityZ(gravityZ)
                        val tilt = phoneTiltDegrees(gravityX, gravityY, gravityZ)
                        latestUprightTiltDeg = uprightTiltDegrees(gravityX, gravityY, gravityZ)
                        _state.update { it.copy(phoneTiltDegrees = tilt) }
                    }
                }

                SensorTypeKey.ACCELEROMETER -> {
                    val availability = _state.value.availability
                    if (availability[SensorTypeKey.GRAVITY] != true && sample.values.size >= 3) {
                        if (!hasGravityEstimate) {
                            gravityX = sample.values[0]
                            gravityY = sample.values[1]
                            gravityZ = sample.values[2]
                            hasGravityEstimate = true
                        } else {
                            val alpha = ACCEL_GRAVITY_ALPHA
                            gravityX = alpha * gravityX + (1f - alpha) * sample.values[0]
                            gravityY = alpha * gravityY + (1f - alpha) * sample.values[1]
                            gravityZ = alpha * gravityZ + (1f - alpha) * sample.values[2]
                        }
                        headingProvider.onGravityZ(gravityZ)
                        val tilt = phoneTiltDegrees(gravityX, gravityY, gravityZ)
                        latestUprightTiltDeg = uprightTiltDegrees(gravityX, gravityY, gravityZ)
                        _state.update { it.copy(phoneTiltDegrees = tilt) }
                    }
                    if (availability[SensorTypeKey.STEP_DETECTOR] != true && sample.values.size >= 3) {
                        val peakTs = accelStepFallback.consumeAccel(
                            sample.timestampMillis,
                            sample.values[0],
                            sample.values[1],
                            sample.values[2],
                        )
                        if (peakTs != null) {
                            cadenceWindow.recordStep(peakTs)
                            stepFilter.submitStep(peakTs)
                            _state.update { current ->
                                current.copy(
                                    stepsTotal = current.stepsTotal + 1,
                                    cadenceSpm = cadenceWindow.cadenceSpm(sample.timestampMillis),
                                )
                            }
                        }
                    }
                }

                SensorTypeKey.LINEAR_ACCELERATION -> {
                    if (sample.values.size >= 3) {
                        val vertical = verticalLinearAcceleration(
                            ax = sample.values[0],
                            ay = sample.values[1],
                            az = sample.values[2],
                            gx = gravityX,
                            gy = gravityY,
                            gz = gravityZ,
                        )
                        stepFilter.onVerticalAccelSample(sample.timestampMillis, vertical)
                        flushStepsLocked(sample.timestampMillis)
                        val event = if (hasGravityEstimate) {
                            squatDetector.consume(
                                tMs = sample.timestampMillis,
                                aVertical = vertical,
                                gyroMag = latestGyroMag,
                                tiltDeg = latestUprightTiltDeg,
                            )
                        } else {
                            null
                        }
                        _state.update { current ->
                            val nextReps = if (event is SquatEvent.RepCounted) {
                                current.squatRepsInLab + 1
                            } else {
                                current.squatRepsInLab
                            }
                            val nextReject = if (event is SquatEvent.RepRejected) {
                                event.reason
                            } else {
                                current.lastSquatRejectReason
                            }
                            current.copy(
                                verticalLinearAccel = vertical,
                                squatPhase = squatDetector.phase,
                                squatRepsInLab = nextReps,
                                lastSquatRejectReason = nextReject,
                                acceptedSteps = stepFilter.acceptedCount,
                                rejectedSteps = stepFilter.rejectedCount,
                                pathPoints = pdrTracker.pathPoints,
                                netDisplacementMeters = pdrTracker.netDisplacement,
                                pathLengthMeters = pdrTracker.pathLength,
                            )
                        }
                    }
                }

                SensorTypeKey.GYROSCOPE -> {
                    if (sample.values.size >= 3) {
                        val mag = gyroMagnitude(sample.values[0], sample.values[1], sample.values[2])
                        latestGyroMag = mag
                        stepFilter.onGyroSample(sample.timestampMillis, mag)
                        flushStepsLocked(sample.timestampMillis)
                        _state.update {
                            it.copy(
                                gyroMagnitude = mag,
                                acceptedSteps = stepFilter.acceptedCount,
                                rejectedSteps = stepFilter.rejectedCount,
                                pathPoints = pdrTracker.pathPoints,
                                netDisplacementMeters = pdrTracker.netDisplacement,
                                pathLengthMeters = pdrTracker.pathLength,
                            )
                        }
                    }
                }

                SensorTypeKey.ROTATION_VECTOR -> {
                    if (sample.values.isNotEmpty()) {
                        val flat = sample.values[0]
                        val upright = if (sample.values.size >= 2) sample.values[1] else flat
                        val selected = headingProvider.onRotationAzimuths(flat, upright, sample.accuracy)
                        val smoothed = headingSmoother.add(selected, headingSmoothSteps)
                        _state.update {
                            it.copy(
                                headingDegrees = smoothed,
                                headingAccuracy = headingProvider.accuracy,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun handleAccuracy(type: SensorTypeKey, accuracy: Int) {
        synchronized(lock) {
            if (!isListeningInternal) return
            if (type == SensorTypeKey.ROTATION_VECTOR) {
                _state.update { it.copy(headingAccuracy = accuracyFromAndroidValue(accuracy)) }
            }
        }
    }

    companion object {
        private const val TAG = "SensorHub"
        private const val ACCEL_GRAVITY_ALPHA = 0.8f
        const val LOG_REGISTERED = "sensors registered"
        const val LOG_UNREGISTERED = "sensors unregistered"
        const val ERROR_NO_STEP_OR_ACCEL = "E_NO_STEP_OR_ACCEL"
    }
}
