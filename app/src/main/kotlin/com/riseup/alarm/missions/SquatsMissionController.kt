package com.riseup.alarm.missions

import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.engine.DEFAULT_MISSION_TIMEOUT_SEC
import com.riseup.alarm.engine.MissionActivityClock
import com.riseup.alarm.sensors.SensorTypeKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val SQUATS_IDLE_TIMEOUT_MS = DEFAULT_MISSION_TIMEOUT_SEC * 1_000L
const val SQUATS_IDLE_VIBRATE_MS = 400L

@Serializable
data class SquatsProgress(
    val reps: Int = 0,
    val calibrated: Boolean = false,
    val threshold: Float? = null,
)

private val squatsProgressJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeSquatsProgress(progress: SquatsProgress): String =
    squatsProgressJson.encodeToString(progress)

fun decodeSquatsProgress(json: String): SquatsProgress? {
    if (json.isBlank()) return null
    return runCatching {
        squatsProgressJson.decodeFromString<SquatsProgress>(json)
    }.getOrNull()
}

fun hasSquatMotionSensors(availability: Map<SensorTypeKey, Boolean>): Boolean =
    availability[SensorTypeKey.GRAVITY] == true &&
        availability[SensorTypeKey.LINEAR_ACCELERATION] == true

enum class SquatsHint {
    TOO_FAST,
    TOO_SLOW,
    SHAKING,
    TILTED,
    WEAK,
    RESTARTED,
}

data class SquatsUiState(
    val completedReps: Int = 0,
    val targetReps: Int,
    val calibrated: Boolean = false,
    val activeThreshold: Float = DevConfig.DEFAULT_SQUAT_MIN_PEAK,
    val currentVerticalAccel: Float = 0f,
    val squatPhase: SquatPhase = SquatPhase.IDLE,
    val hint: SquatsHint? = null,
    val completed: Boolean = false,
)

class SquatsMissionController(
    config: MissionConfig.Squats,
    startProgressJson: String,
    devConfig: DevConfig = DevConfig(),
    private val onProgress: (String) -> Unit,
    private val onComplete: () -> Unit,
    private val onVibrateRestart: () -> Unit = {},
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val safeTargetReps = config.reps.coerceAtLeast(1)
    private val safeDevConfig = devConfig.clamped()

    private val detector: SquatDetector
    private var lastCountedRepMs: Long = clockMillis()

    private val _state: MutableStateFlow<SquatsUiState>
    val state: StateFlow<SquatsUiState>

    init {
        val restored = decodeSquatsProgress(startProgressJson)
        val restoredThreshold = restored?.threshold
        val restoredCalibrated = restored?.calibrated == true && restoredThreshold != null
        val initialThreshold = if (restoredCalibrated) {
            restoredThreshold.coerceIn(
                SquatDetector.CALIBRATED_MIN_THRESHOLD,
                SquatDetector.CALIBRATED_MAX_THRESHOLD,
            )
        } else {
            safeDevConfig.squatMinPeak
        }
        val initialReps = if (restoredCalibrated) {
            restored.reps.coerceIn(0, safeTargetReps - 1)
        } else {
            0
        }

        detector = SquatDetector(
            minCycleMs = safeDevConfig.squatMinCycleMs,
            maxCycleMs = safeDevConfig.squatMaxCycleMs,
            maxGyroMag = safeDevConfig.squatGyroMax,
            maxTiltDeg = safeDevConfig.squatTiltMaxDeg,
            initialThreshold = initialThreshold,
        )

        _state = MutableStateFlow(
            SquatsUiState(
                completedReps = initialReps,
                targetReps = safeTargetReps,
                calibrated = restoredCalibrated,
                activeThreshold = initialThreshold,
            ),
        )
        state = _state.asStateFlow()

        if (restored == null) {
            onProgress(
                encodeSquatsProgress(
                    SquatsProgress(
                        reps = initialReps,
                        calibrated = false,
                        threshold = null,
                    ),
                ),
            )
        }
    }

    fun onSensorSample(
        tMs: Long,
        aVertical: Float,
        gyroMag: Float,
        tiltDeg: Float,
    ): SquatEvent? {
        val current = _state.value
        if (current.completed) return null

        val event = detector.consume(
            tMs = tMs,
            aVertical = aVertical,
            gyroMag = gyroMag,
            tiltDeg = tiltDeg,
        )

        when (event) {
            is SquatEvent.RepCounted -> {
                val now = clockMillis()
                lastCountedRepMs = now
                MissionActivityClock.touch(now)
                if (!current.calibrated) {
                    val calibratedThreshold = calibratedSquatThreshold(event.minExcursionPeak)
                    detector.setThreshold(calibratedThreshold)
                    _state.value = current.copy(
                        calibrated = true,
                        activeThreshold = calibratedThreshold,
                        currentVerticalAccel = aVertical,
                        squatPhase = detector.phase,
                        hint = null,
                    )
                    onProgress(
                        encodeSquatsProgress(
                            SquatsProgress(
                                reps = current.completedReps,
                                calibrated = true,
                                threshold = calibratedThreshold,
                            ),
                        ),
                    )
                } else {
                    val nextReps = current.completedReps + 1
                    val isDone = nextReps >= safeTargetReps
                    _state.value = current.copy(
                        completedReps = nextReps,
                        currentVerticalAccel = aVertical,
                        squatPhase = detector.phase,
                        hint = null,
                        completed = isDone,
                    )
                    onProgress(
                        encodeSquatsProgress(
                            SquatsProgress(
                                reps = nextReps,
                                calibrated = true,
                                threshold = current.activeThreshold,
                            ),
                        ),
                    )
                    if (isDone) {
                        onComplete()
                    }
                }
            }

            is SquatEvent.RepRejected -> {
                _state.value = current.copy(
                    currentVerticalAccel = aVertical,
                    squatPhase = detector.phase,
                    hint = event.reason.toSquatsHint(),
                )
            }

            null -> {
                _state.value = current.copy(
                    currentVerticalAccel = aVertical,
                    squatPhase = detector.phase,
                )
            }
        }
        return event
    }

    fun checkIdle(nowMs: Long = clockMillis()): Boolean {
        val current = _state.value
        if (current.completed) return false
        if ((nowMs - lastCountedRepMs) < SQUATS_IDLE_TIMEOUT_MS) return false

        lastCountedRepMs = nowMs
        detector.reset()
        _state.value = current.copy(
            completedReps = 0,
            squatPhase = detector.phase,
            hint = SquatsHint.RESTARTED,
        )
        onProgress(
            encodeSquatsProgress(
                SquatsProgress(
                    reps = 0,
                    calibrated = current.calibrated,
                    threshold = if (current.calibrated) current.activeThreshold else null,
                ),
            ),
        )
        onVibrateRestart()
        return true
    }

    private fun SquatRejectReason.toSquatsHint(): SquatsHint = when (this) {
        SquatRejectReason.TOO_FAST -> SquatsHint.TOO_FAST
        SquatRejectReason.TOO_SLOW -> SquatsHint.TOO_SLOW
        SquatRejectReason.SHAKING -> SquatsHint.SHAKING
        SquatRejectReason.TILTED -> SquatsHint.TILTED
        SquatRejectReason.WEAK -> SquatsHint.WEAK
    }
}
