package com.riseup.alarm.missions

import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.engine.DEFAULT_MISSION_TIMEOUT_SEC
import com.riseup.alarm.engine.MissionActivityClock
import com.riseup.alarm.sensors.AccelStepFallbackDetector
import com.riseup.alarm.sensors.CadenceWindow
import com.riseup.alarm.sensors.HeadingProvider
import com.riseup.alarm.sensors.SensorAccuracyLabel
import com.riseup.alarm.sensors.StepFilter
import com.riseup.alarm.sensors.gyroMagnitude
import com.riseup.alarm.sensors.verticalLinearAcceleration
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val STRAIGHT_IDLE_TIMEOUT_MS = DEFAULT_MISSION_TIMEOUT_SEC * 1_000L
const val STRAIGHT_IDLE_VIBRATE_MS = 400L
const val STRAIGHT_PROGRESS_SAVE_INTERVAL = 5

@Serializable
data class StraightRunningProgress(
    val x: Float = 0f,
    val y: Float = 0f,
    val steps: Int = 0,
)

private val straightProgressJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeStraightProgress(progress: StraightRunningProgress): String =
    straightProgressJson.encodeToString(progress)

fun decodeStraightProgress(json: String): StraightRunningProgress? {
    if (json.isBlank()) return null
    return runCatching {
        straightProgressJson.decodeFromString<StraightRunningProgress>(json)
    }.getOrNull()
}

data class StraightRunningUiState(
    val netDisplacementMeters: Float = 0f,
    val targetMeters: Int,
    val pathLengthMeters: Float = 0f,
    val acceptedSteps: Int = 0,
    val rejectedSteps: Int = 0,
    val cadenceSpm: Int = 0,
    val headingDegrees: Float = 0f,
    val compassAccuracy: SensorAccuracyLabel = SensorAccuracyLabel.UNRELIABLE,
    val showCompassCalibrationHint: Boolean = true,
    val circlingWarning: Boolean = false,
    val lowerAccuracyMode: Boolean = false,
    val noMotionSensor: Boolean = false,
    val restarted: Boolean = false,
    val completed: Boolean = false,
)

class StraightRunningController(
    config: MissionConfig.Running,
    startProgressJson: String,
    devConfig: DevConfig = DevConfig(),
    heightCm: Int = SettingsStore.DEFAULT_HEIGHT_CM,
    private val stepSource: SpotStepSource = SpotStepSource.STEP_DETECTOR,
    private val hasRotationSensor: Boolean = true,
    private val onProgress: (String) -> Unit,
    private val onComplete: () -> Unit,
    private val onVibrateRestart: () -> Unit = {},
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val enableLocalIdleReset: Boolean = true,
) {
    private val safeTargetMeters = config.targetMeters.coerceAtLeast(1)
    private val safeDevConfig = devConfig.clamped()

    private val stepFilter = StepFilter(
        stepMinIntervalMs = safeDevConfig.stepMinIntervalMs,
        stepGyroMax = safeDevConfig.stepGyroMax,
        stepAccelMin = safeDevConfig.stepAccelMin,
    )
    private val cadenceWindow = CadenceWindow()
    private val headingProvider = HeadingProvider()
    private val accelFallback = AccelStepFallbackDetector(
        thresholdMps2 = AccelStepFallbackDetector.DEFAULT_PEAK_THRESHOLD_MPS2,
        minPeakIntervalMs = safeDevConfig.stepMinIntervalMs.toLong(),
    )
    private val pdrTracker: PdrTracker

    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 0f
    private var hasGravityEstimate = false
    private var lastAcceptedClockMs: Long = clockMillis()

    private val _state: MutableStateFlow<StraightRunningUiState>
    val state: StateFlow<StraightRunningUiState>

    init {
        val stride = computeStrideMeters(heightCm, safeDevConfig.strideFactor)
        val restored = decodeStraightProgress(startProgressJson)
        val initialSteps = restored?.steps?.coerceAtLeast(0) ?: 0
        val initialX = restored?.x?.takeIf { !it.isNaN() && !it.isInfinite() } ?: 0f
        val initialY = restored?.y?.takeIf { !it.isNaN() && !it.isInfinite() } ?: 0f

        pdrTracker = PdrTracker(
            strideMeters = stride,
            initialX = initialX,
            initialY = initialY,
            initialAcceptedSteps = initialSteps,
        )

        _state = MutableStateFlow(
            StraightRunningUiState(
                netDisplacementMeters = pdrTracker.netDisplacement,
                targetMeters = safeTargetMeters,
                pathLengthMeters = pdrTracker.pathLength,
                acceptedSteps = pdrTracker.acceptedSteps,
                circlingWarning = pdrTracker.isCircling,
                lowerAccuracyMode = stepSource == SpotStepSource.ACCEL_FALLBACK,
                noMotionSensor = stepSource == SpotStepSource.NONE,
                showCompassCalibrationHint = hasRotationSensor,
            ),
        )
        state = _state.asStateFlow()
    }

    fun onGravitySample(gx: Float, gy: Float, gz: Float) {
        gravityX = gx
        gravityY = gy
        gravityZ = gz
        hasGravityEstimate = true
        headingProvider.onGravityZ(gz)
    }

    fun onRotationSample(
        flatAzimuthDeg: Float,
        uprightAzimuthDeg: Float,
        accuracy: Int,
    ) {
        if (_state.value.completed) return
        val heading = headingProvider.onRotationAzimuths(flatAzimuthDeg, uprightAzimuthDeg, accuracy)
        val acc = headingProvider.accuracy
        _state.value = _state.value.copy(
            headingDegrees = heading,
            compassAccuracy = acc,
            showCompassCalibrationHint = shouldShowCalibrationHint(acc),
        )
    }

    fun onRotationAccuracyChanged(accuracy: Int) {
        if (_state.value.completed) return
        headingProvider.onAccuracyChanged(accuracy)
        val acc = headingProvider.accuracy
        _state.value = _state.value.copy(
            compassAccuracy = acc,
            showCompassCalibrationHint = shouldShowCalibrationHint(acc),
        )
    }

    fun onGyroSample(tMs: Long, gx: Float, gy: Float, gz: Float) {
        if (_state.value.completed) return
        stepFilter.onGyroSample(tMs, gyroMagnitude(gx, gy, gz))
        flushPendingSteps(tMs)
    }

    fun onLinearAccelSample(tMs: Long, ax: Float, ay: Float, az: Float) {
        if (_state.value.completed) return
        val vertical = verticalLinearAcceleration(ax, ay, az, gravityX, gravityY, gravityZ)
        stepFilter.onVerticalAccelSample(tMs, vertical)
        flushPendingSteps(tMs)
    }

    fun onRawAccelSample(
        tMs: Long,
        ax: Float,
        ay: Float,
        az: Float,
        hasGravitySensor: Boolean,
        hasLinearAccelSensor: Boolean,
    ) {
        if (_state.value.completed) return
        if (!hasGravitySensor) {
            if (!hasGravityEstimate) {
                gravityX = ax
                gravityY = ay
                gravityZ = az
                hasGravityEstimate = true
            } else {
                val alpha = ACCEL_GRAVITY_ALPHA
                gravityX = alpha * gravityX + (1f - alpha) * ax
                gravityY = alpha * gravityY + (1f - alpha) * ay
                gravityZ = alpha * gravityZ + (1f - alpha) * az
            }
            headingProvider.onGravityZ(gravityZ)
        }
        if (!hasLinearAccelSensor && hasGravityEstimate) {
            val vertical = verticalLinearAcceleration(
                ax = ax - gravityX,
                ay = ay - gravityY,
                az = az - gravityZ,
                gx = gravityX,
                gy = gravityY,
                gz = gravityZ,
            )
            stepFilter.onVerticalAccelSample(tMs, vertical)
        }
        if (stepSource == SpotStepSource.ACCEL_FALLBACK) {
            val peakTs = accelFallback.consumeAccel(tMs, ax, ay, az)
            if (peakTs != null) {
                stepFilter.submitStep(peakTs)
            }
        }
        flushPendingSteps(tMs)
    }

    fun onStepDetectorEvent(tMs: Long) {
        if (_state.value.completed || stepSource != SpotStepSource.STEP_DETECTOR) return
        stepFilter.submitStep(tMs)
        flushPendingSteps(tMs)
    }

    fun tick(nowMs: Long = clockMillis()): Boolean {
        val current = _state.value
        if (current.completed) return false

        flushPendingSteps(nowMs)
        val afterFlush = _state.value
        if (afterFlush.completed) return false

        if (enableLocalIdleReset && (nowMs - lastAcceptedClockMs) >= STRAIGHT_IDLE_TIMEOUT_MS) {
            lastAcceptedClockMs = nowMs
            stepFilter.reset()
            cadenceWindow.reset()
            accelFallback.reset()
            pdrTracker.reset()
            _state.value = afterFlush.copy(
                netDisplacementMeters = 0f,
                pathLengthMeters = 0f,
                acceptedSteps = 0,
                rejectedSteps = 0,
                cadenceSpm = 0,
                circlingWarning = false,
                restarted = true,
            )
            onProgress(encodeStraightProgress(StraightRunningProgress()))
            onVibrateRestart()
            return true
        }

        val spm = cadenceWindow.cadenceSpm(nowMs).roundToInt()
        if (afterFlush.cadenceSpm != spm) {
            _state.value = afterFlush.copy(cadenceSpm = spm)
        }
        return false
    }

    private fun flushPendingSteps(nowMs: Long) {
        val accepted = stepFilter.flushReady(nowMs)
        var current = _state.value
        if (current.completed) return

        for (stepTs in accepted) {
            val touchNow = clockMillis()
            lastAcceptedClockMs = touchNow
            MissionActivityClock.touch(touchNow)
            cadenceWindow.recordStep(stepTs)
            val smoothedHeading = headingProvider.sampleAtAcceptedStep(safeDevConfig.headingSmoothSteps)
            pdrTracker.recordStep(smoothedHeading)

            val net = pdrTracker.netDisplacement
            val completedNow = net >= safeTargetMeters.toFloat()

            if (completedNow) {
                _state.value = current.copy(
                    netDisplacementMeters = net,
                    pathLengthMeters = pdrTracker.pathLength,
                    acceptedSteps = pdrTracker.acceptedSteps,
                    rejectedSteps = stepFilter.rejectedCount,
                    cadenceSpm = cadenceWindow.cadenceSpm(stepTs).roundToInt(),
                    circlingWarning = pdrTracker.isCircling,
                    restarted = false,
                    completed = true,
                )
                onProgress(
                    encodeStraightProgress(
                        StraightRunningProgress(
                            x = pdrTracker.x,
                            y = pdrTracker.y,
                            steps = pdrTracker.acceptedSteps,
                        ),
                    ),
                )
                onComplete()
                return
            }

            if (pdrTracker.acceptedSteps % STRAIGHT_PROGRESS_SAVE_INTERVAL == 0) {
                onProgress(
                    encodeStraightProgress(
                        StraightRunningProgress(
                            x = pdrTracker.x,
                            y = pdrTracker.y,
                            steps = pdrTracker.acceptedSteps,
                        ),
                    ),
                )
            }

            current = current.copy(
                netDisplacementMeters = net,
                pathLengthMeters = pdrTracker.pathLength,
                acceptedSteps = pdrTracker.acceptedSteps,
                rejectedSteps = stepFilter.rejectedCount,
                cadenceSpm = cadenceWindow.cadenceSpm(stepTs).roundToInt(),
                circlingWarning = pdrTracker.isCircling,
                restarted = false,
            )
        }

        val nextCadence = cadenceWindow.cadenceSpm(nowMs).roundToInt()
        if (accepted.isNotEmpty() ||
            current.rejectedSteps != stepFilter.rejectedCount ||
            current.cadenceSpm != nextCadence
        ) {
            _state.value = current.copy(
                rejectedSteps = stepFilter.rejectedCount,
                cadenceSpm = nextCadence,
            )
        }
    }

    private fun shouldShowCalibrationHint(accuracy: SensorAccuracyLabel): Boolean =
        hasRotationSensor &&
            (accuracy == SensorAccuracyLabel.LOW || accuracy == SensorAccuracyLabel.UNRELIABLE)

    companion object {
        private const val ACCEL_GRAVITY_ALPHA = 0.8f
    }
}
