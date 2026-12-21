package com.riseup.alarm.missions

import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.engine.DEFAULT_MISSION_TIMEOUT_SEC
import com.riseup.alarm.engine.MissionActivityClock
import com.riseup.alarm.sensors.AccelStepFallbackDetector
import com.riseup.alarm.sensors.CadenceTracker
import com.riseup.alarm.sensors.SensorTypeKey
import com.riseup.alarm.sensors.StepFilter
import com.riseup.alarm.sensors.gyroMagnitude
import com.riseup.alarm.sensors.verticalLinearAcceleration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val SPOT_IDLE_TIMEOUT_MS = DEFAULT_MISSION_TIMEOUT_SEC * 1_000L
const val SPOT_IDLE_VIBRATE_MS = 400L
const val SPOT_PROGRESS_SAVE_INTERVAL = 5
const val ERROR_NO_STEP_SENSOR = "E_NO_STEP_SENSOR"

@Serializable
data class SpotRunningProgress(
    val countedSteps: Int = 0,
    val acceptedTotal: Int = 0,
)

private val spotProgressJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeSpotProgress(progress: SpotRunningProgress): String =
    spotProgressJson.encodeToString(progress)

fun decodeSpotProgress(json: String): SpotRunningProgress? {
    if (json.isBlank()) return null
    return runCatching {
        spotProgressJson.decodeFromString<SpotRunningProgress>(json)
    }.getOrNull()
}

enum class SpotStepSource {
    STEP_DETECTOR,
    ACCEL_FALLBACK,
    NONE,
}

fun resolveSpotStepSource(availability: Map<SensorTypeKey, Boolean>): SpotStepSource = when {
    availability[SensorTypeKey.STEP_DETECTOR] == true -> SpotStepSource.STEP_DETECTOR
    availability[SensorTypeKey.ACCELEROMETER] == true -> SpotStepSource.ACCEL_FALLBACK
    else -> SpotStepSource.NONE
}

enum class SpotRunningHint {
    RUN_ON_SPOT,
    KEEP_RUNNING,
    RESTARTED,
}

data class SpotRunningUiState(
    val countedSteps: Int = 0,
    val targetSteps: Int,
    val acceptedSteps: Int = 0,
    val rejectedSteps: Int = 0,
    val cadenceSpm: Int = 0,
    val minCadenceSpm: Int = DevConfig.DEFAULT_SPOT_MIN_CADENCE_SPM,
    val lowerAccuracyMode: Boolean = false,
    val noMotionSensor: Boolean = false,
    val hint: SpotRunningHint = SpotRunningHint.RUN_ON_SPOT,
    val completed: Boolean = false,
)

class SpotRunningController(
    config: MissionConfig.Running,
    startProgressJson: String,
    devConfig: DevConfig = DevConfig(),
    private val stepSource: SpotStepSource = SpotStepSource.STEP_DETECTOR,
    private val onProgress: (String) -> Unit,
    private val onComplete: () -> Unit,
    private val onVibrateRestart: () -> Unit = {},
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val enableLocalIdleReset: Boolean = true,
) {
    private val safeTargetSteps = config.targetSteps.coerceAtLeast(1)
    private val safeDevConfig = devConfig.clamped()

    private val stepFilter = StepFilter(
        stepMinIntervalMs = safeDevConfig.stepMinIntervalMs,
        stepGyroMax = safeDevConfig.stepGyroMax,
        stepAccelMin = safeDevConfig.stepAccelMin,
    )
    private val cadenceTracker = CadenceTracker(
        spotWindowMs = safeDevConfig.spotWindowMs,
        spotMinCadenceSpm = safeDevConfig.spotMinCadenceSpm,
    )
    private val accelFallback = AccelStepFallbackDetector(
        thresholdMps2 = AccelStepFallbackDetector.DEFAULT_PEAK_THRESHOLD_MPS2,
        minPeakIntervalMs = safeDevConfig.stepMinIntervalMs.toLong(),
    )

    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 0f
    private var hasGravityEstimate = false
    private var lastAcceptedClockMs: Long = clockMillis()

    private val _state: MutableStateFlow<SpotRunningUiState>
    val state: StateFlow<SpotRunningUiState>

    init {
        val restored = decodeSpotProgress(startProgressJson)
        val initialCounted = restored?.countedSteps?.coerceIn(0, safeTargetSteps - 1) ?: 0
        val initialAccepted = restored?.acceptedTotal?.coerceAtLeast(initialCounted) ?: 0

        _state = MutableStateFlow(
            SpotRunningUiState(
                countedSteps = initialCounted,
                targetSteps = safeTargetSteps,
                acceptedSteps = initialAccepted,
                minCadenceSpm = safeDevConfig.spotMinCadenceSpm,
                lowerAccuracyMode = stepSource == SpotStepSource.ACCEL_FALLBACK,
                noMotionSensor = stepSource == SpotStepSource.NONE,
            ),
        )
        state = _state.asStateFlow()
    }

    fun onGravitySample(gx: Float, gy: Float, gz: Float) {
        gravityX = gx
        gravityY = gy
        gravityZ = gz
        hasGravityEstimate = true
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

    /**
     * Evaluates queued steps with closed `+-300 ms` windows, updates cadence, and checks the
     * 90 s idle watchdog. Returns `true` if the watchdog reset the mission.
     */
    fun tick(nowMs: Long = clockMillis()): Boolean {
        val current = _state.value
        if (current.completed) return false

        flushPendingSteps(nowMs)
        val afterFlush = _state.value
        if (afterFlush.completed) return false

        if (enableLocalIdleReset && (nowMs - lastAcceptedClockMs) >= SPOT_IDLE_TIMEOUT_MS) {
            lastAcceptedClockMs = nowMs
            stepFilter.reset()
            cadenceTracker.reset()
            accelFallback.reset()
            _state.value = afterFlush.copy(
                countedSteps = 0,
                acceptedSteps = 0,
                rejectedSteps = 0,
                cadenceSpm = 0,
                hint = SpotRunningHint.RESTARTED,
            )
            onProgress(encodeSpotProgress(SpotRunningProgress(countedSteps = 0, acceptedTotal = 0)))
            onVibrateRestart()
            return true
        }

        val cadenceState = cadenceTracker.evaluate(nowMs)
        val nextHint = when {
            cadenceState.showKeepRunningHint -> SpotRunningHint.KEEP_RUNNING
            afterFlush.hint == SpotRunningHint.RESTARTED -> SpotRunningHint.RESTARTED
            else -> SpotRunningHint.RUN_ON_SPOT
        }
        if (afterFlush.cadenceSpm != cadenceState.cadenceRoundedSpm || afterFlush.hint != nextHint) {
            _state.value = afterFlush.copy(
                cadenceSpm = cadenceState.cadenceRoundedSpm,
                hint = nextHint,
            )
        }
        return false
    }

    private fun flushPendingSteps(nowMs: Long) {
        val acceptedTimestamps = stepFilter.flushReady(nowMs)
        var current = _state.value
        if (current.completed) return

        var sessionCounted = current.countedSteps
        var sessionAccepted = current.acceptedSteps
        var savedMilestone = false

        for (stepTs in acceptedTimestamps) {
            val touchNow = clockMillis()
            lastAcceptedClockMs = touchNow
            MissionActivityClock.touch(touchNow)
            sessionAccepted += 1
            val (counted, cadenceState) = cadenceTracker.recordAcceptedStep(stepTs)
            if (counted) {
                sessionCounted += 1
            }
            val hitMilestone = sessionAccepted % SPOT_PROGRESS_SAVE_INTERVAL == 0
            val completedNow = sessionCounted >= safeTargetSteps

            if (completedNow) {
                _state.value = current.copy(
                    countedSteps = sessionCounted,
                    acceptedSteps = sessionAccepted,
                    rejectedSteps = stepFilter.rejectedCount,
                    cadenceSpm = cadenceState.cadenceRoundedSpm,
                    hint = SpotRunningHint.RUN_ON_SPOT,
                    completed = true,
                )
                onProgress(
                    encodeSpotProgress(
                        SpotRunningProgress(
                            countedSteps = sessionCounted,
                            acceptedTotal = sessionAccepted,
                        ),
                    ),
                )
                onComplete()
                return
            }

            if (hitMilestone) {
                onProgress(
                    encodeSpotProgress(
                        SpotRunningProgress(
                            countedSteps = sessionCounted,
                            acceptedTotal = sessionAccepted,
                        ),
                    ),
                )
                savedMilestone = true
            }
            current = current.copy(
                countedSteps = sessionCounted,
                acceptedSteps = sessionAccepted,
                rejectedSteps = stepFilter.rejectedCount,
                cadenceSpm = cadenceState.cadenceRoundedSpm,
                hint = if (cadenceState.showKeepRunningHint) {
                    SpotRunningHint.KEEP_RUNNING
                } else {
                    SpotRunningHint.RUN_ON_SPOT
                },
            )
        }

        val cadenceState = cadenceTracker.evaluate(nowMs)
        val nextHint = when {
            cadenceState.showKeepRunningHint -> SpotRunningHint.KEEP_RUNNING
            acceptedTimestamps.isEmpty() && current.hint == SpotRunningHint.RESTARTED -> SpotRunningHint.RESTARTED
            else -> SpotRunningHint.RUN_ON_SPOT
        }
        if (acceptedTimestamps.isNotEmpty() ||
            savedMilestone ||
            current.rejectedSteps != stepFilter.rejectedCount ||
            current.cadenceSpm != cadenceState.cadenceRoundedSpm ||
            current.hint != nextHint
        ) {
            _state.value = current.copy(
                rejectedSteps = stepFilter.rejectedCount,
                cadenceSpm = cadenceState.cadenceRoundedSpm,
                hint = nextHint,
            )
        }
    }

    companion object {
        private const val ACCEL_GRAVITY_ALPHA = 0.8f
    }
}
