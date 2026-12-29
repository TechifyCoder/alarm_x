package com.riseup.alarm.missions

import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.engine.MissionActivityClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val PHOTO_LOG_TAG = "PhotoMission"

val PHOTO_FALLBACK_MATHS_CONFIG: MissionConfig.Maths = MissionConfig.Maths(
    difficulty = MathsDifficulty.MEDIUM,
    count = 3,
)

@Serializable
data class PhotoProgress(
    val attempts: Int = 0,
    val fallbackActive: Boolean = false,
    val fallbackMathsJson: String = "",
)

private val photoProgressJsonCodec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodePhotoProgress(progress: PhotoProgress): String =
    photoProgressJsonCodec.encodeToString(progress)

fun decodePhotoProgress(json: String): PhotoProgress? {
    if (json.isBlank()) return null
    return runCatching {
        photoProgressJsonCodec.decodeFromString<PhotoProgress>(json)
    }.getOrNull()
}

data class PhotoMissionUiState(
    val label: String,
    val attempts: Int = 0,
    val isEvaluating: Boolean = false,
    val lastMatchPercent: Int? = null,
    val lastHamming: Int? = null,
    val lastCorrelation: Float? = null,
    val requiredPercent: Int = computeRequiredPercent(DevConfig.DEFAULT_PHOTO_CORR_MIN),
    val rejectedDarkOrBlank: Boolean = false,
    val failedMatch: Boolean = false,
    val fallbackActive: Boolean = false,
    val fallbackMathsJson: String = "",
    val completed: Boolean = false,
)

class PhotoMissionController(
    private val config: MissionConfig.Photo,
    startProgressJson: String,
    initialCorrMin: Float = DevConfig.DEFAULT_PHOTO_CORR_MIN,
    private val onProgress: (String) -> Unit,
    private val onComplete: () -> Unit,
    private val touchClock: (Long) -> Unit = { MissionActivityClock.touch(it) },
    private val onFailFeedback: () -> Unit = {},
    private val onSuccessFeedback: () -> Unit = {},
    private val onFallbackLog: (String) -> Unit = { code -> AppLog.log("E", PHOTO_LOG_TAG, code) },
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val restored = decodePhotoProgress(startProgressJson)

    private val _state = MutableStateFlow(
        PhotoMissionUiState(
            label = config.label,
            attempts = restored?.attempts ?: 0,
            requiredPercent = computeRequiredPercent(initialCorrMin),
            fallbackActive = restored?.fallbackActive ?: false,
            fallbackMathsJson = restored?.fallbackMathsJson ?: "",
        ),
    )
    val state: StateFlow<PhotoMissionUiState> = _state.asStateFlow()

    fun updateThreshold(corrMin: Float) {
        _state.value = _state.value.copy(requiredPercent = computeRequiredPercent(corrMin))
    }

    fun onTakePhotoPressed() {
        val current = _state.value
        if (current.completed || current.fallbackActive || current.isEvaluating) return
        val now = clockMillis()
        touchClock(now)
        _state.value = current.copy(isEvaluating = true)
        onProgress(
            encodePhotoProgress(
                PhotoProgress(
                    attempts = current.attempts,
                    fallbackActive = false,
                    fallbackMathsJson = current.fallbackMathsJson,
                ),
            ),
        )
    }

    fun onCaptureFailed() {
        val current = _state.value
        if (current.isEvaluating) {
            _state.value = current.copy(isEvaluating = false)
        }
    }

    fun onMatchEvaluated(result: PhotoMatchResult): Boolean {
        val current = _state.value
        if (current.completed || current.fallbackActive) return false

        val nextAttempts = current.attempts + 1
        return if (result.rejectedDarkOrBlank) {
            _state.value = current.copy(
                attempts = nextAttempts,
                isEvaluating = false,
                rejectedDarkOrBlank = true,
                failedMatch = false,
                lastMatchPercent = null,
                lastHamming = null,
                lastCorrelation = null,
            )
            onProgress(
                encodePhotoProgress(
                    PhotoProgress(
                        attempts = nextAttempts,
                        fallbackActive = false,
                        fallbackMathsJson = current.fallbackMathsJson,
                    ),
                ),
            )
            onFailFeedback()
            false
        } else if (result.passed) {
            _state.value = current.copy(
                attempts = nextAttempts,
                isEvaluating = false,
                rejectedDarkOrBlank = false,
                failedMatch = false,
                lastMatchPercent = result.matchPercent,
                lastHamming = result.hammingDistance,
                lastCorrelation = result.correlation,
                completed = true,
            )
            onProgress(
                encodePhotoProgress(
                    PhotoProgress(
                        attempts = nextAttempts,
                        fallbackActive = false,
                        fallbackMathsJson = current.fallbackMathsJson,
                    ),
                ),
            )
            onSuccessFeedback()
            onComplete()
            true
        } else {
            _state.value = current.copy(
                attempts = nextAttempts,
                isEvaluating = false,
                rejectedDarkOrBlank = false,
                failedMatch = true,
                lastMatchPercent = result.matchPercent,
                lastHamming = result.hammingDistance,
                lastCorrelation = result.correlation,
            )
            onProgress(
                encodePhotoProgress(
                    PhotoProgress(
                        attempts = nextAttempts,
                        fallbackActive = false,
                        fallbackMathsJson = current.fallbackMathsJson,
                    ),
                ),
            )
            onFailFeedback()
            false
        }
    }

    fun onCameraOpenFailedAfterRetries() {
        activateFallback()
    }

    fun onReferencesMissing() {
        activateFallback()
    }

    private fun activateFallback() {
        val current = _state.value
        if (current.completed || current.fallbackActive) return
        onFallbackLog(ERROR_MISSION_FALLBACK)
        _state.value = current.copy(
            isEvaluating = false,
            fallbackActive = true,
            rejectedDarkOrBlank = false,
            failedMatch = false,
        )
        onProgress(
            encodePhotoProgress(
                PhotoProgress(
                    attempts = current.attempts,
                    fallbackActive = true,
                    fallbackMathsJson = current.fallbackMathsJson,
                ),
            ),
        )
    }

    fun onFallbackMathsProgress(mathsJson: String) {
        val current = _state.value
        if (current.completed) return
        _state.value = current.copy(
            fallbackActive = true,
            fallbackMathsJson = mathsJson,
        )
        onProgress(
            encodePhotoProgress(
                PhotoProgress(
                    attempts = current.attempts,
                    fallbackActive = true,
                    fallbackMathsJson = mathsJson,
                ),
            ),
        )
    }
}
