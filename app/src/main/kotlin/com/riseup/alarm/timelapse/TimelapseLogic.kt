package com.riseup.alarm.timelapse

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val JPEG_QUALITY = 70
const val MIN_FREE_MB_TO_START = 300L
const val MIN_FREE_MB_TO_CAPTURE = 100L
const val TIMELAPSE_TEMP_PAUSE_C = 42.0f
const val TIMELAPSE_TEMP_RESUME_C = 40.0f
const val TIMELAPSE_BATTERY_PAUSE_PCT = 15
const val TIMELAPSE_META_FLUSH_EVERY = 20
const val TIMELAPSE_TEST_DURATION_SEC = 60

const val TIMELAPSE_CHANNEL_ID = "timelapse"
const val TIMELAPSE_NOTIFICATION_ID = 1007
const val TIMELAPSE_RESUME_NOTIFICATION_ID = 1008

const val LOG_STORAGE_LOW = "E_STORAGE_LOW"
const val LOG_CAMERA_UNAVAILABLE = "E_CAMERA_UNAVAILABLE"
const val LOG_TIMELAPSE_RESUMED = "TIMELAPSE_RESUMED"

const val EXTRA_OPEN_STUDY_STAND = "open_study_stand"
const val EXTRA_START_CAPTURE = "timelapse_start_capture"
const val EXTRA_SESSION_ID = "timelapse_session_id"
const val EXTRA_USE_FRONT = "timelapse_use_front"
const val EXTRA_TEST_DURATION_SEC = "timelapse_test_duration_sec"

enum class TimelapsePauseReason {
    NONE,
    HOT,
    LOW_BATTERY,
    LOW_STORAGE,
}

enum class TimelapseCameraLens {
    FRONT,
    BACK,
}

@Serializable
data class TimelapseMeta(
    val startedAt: Long,
    val intervalSec: Int,
    val width: Int,
    val height: Int,
    val frameCount: Int,
    val finished: Boolean = false,
)

private val metaJsonCodec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeTimelapseMeta(meta: TimelapseMeta): String =
    metaJsonCodec.encodeToString(meta)

fun decodeTimelapseMeta(raw: String?): TimelapseMeta? {
    if (raw.isNullOrBlank()) return null
    return runCatching { metaJsonCodec.decodeFromString<TimelapseMeta>(raw) }.getOrNull()
}

fun formatFrameFilename(frameNumber: Int): String =
    String.format(Locale.US, "frame_%06d.jpg", frameNumber.coerceAtLeast(1))

fun roundDownEven(value: Int): Int {
    val safe = value.coerceAtLeast(2)
    return if (safe % 2 == 0) safe else (safe - 1).coerceAtLeast(2)
}

/**
 * Scales `(srcWidth, srcHeight)` so the longer side fits within [targetLongSide],
 * preserving aspect ratio and rounding both dimensions down to even numbers.
 */
fun computeEvenScaledSize(
    srcWidth: Int,
    srcHeight: Int,
    targetLongSide: Int,
): Pair<Int, Int> {
    val safeW = srcWidth.coerceAtLeast(2)
    val safeH = srcHeight.coerceAtLeast(2)
    val safeTarget = targetLongSide.coerceAtLeast(2)
    val longSide = max(safeW, safeH)
    if (longSide <= safeTarget) {
        return roundDownEven(safeW) to roundDownEven(safeH)
    }
    val scale = safeTarget.toFloat() / longSide.toFloat()
    val scaledW = roundDownEven((safeW * scale).roundToInt())
    val scaledH = roundDownEven((safeH * scale).roundToInt())
    return scaledW to scaledH
}

fun shouldAllowTimelapseStart(freeMb: Long): Boolean = freeMb >= MIN_FREE_MB_TO_START

fun shouldStopForLowStorage(freeMb: Long): Boolean = freeMb < MIN_FREE_MB_TO_CAPTURE

fun evaluateTimelapseGuard(
    currentPause: TimelapsePauseReason,
    tempC: Float,
    batteryPct: Int,
    isCharging: Boolean,
): TimelapsePauseReason = when {
    tempC >= TIMELAPSE_TEMP_PAUSE_C -> TimelapsePauseReason.HOT
    currentPause == TimelapsePauseReason.HOT && tempC > TIMELAPSE_TEMP_RESUME_C -> TimelapsePauseReason.HOT
    batteryPct < TIMELAPSE_BATTERY_PAUSE_PCT && !isCharging -> TimelapsePauseReason.LOW_BATTERY
    else -> TimelapsePauseReason.NONE
}

fun shouldAcceptFrame(
    lastSavedAtMs: Long,
    nowMs: Long,
    intervalSec: Int,
): Boolean {
    if (lastSavedAtMs <= 0L) return true
    val safeIntervalMs = intervalSec.coerceIn(2, 5).toLong() * 1_000L
    return (nowMs - lastSavedAtMs) >= safeIntervalMs
}

fun shouldFlushMeta(frameCount: Int): Boolean =
    frameCount == 1 || (frameCount > 0 && frameCount % TIMELAPSE_META_FLUSH_EVERY == 0)

fun shouldStartCameraOnServiceIntent(hasStartCaptureExtra: Boolean): Boolean =
    hasStartCaptureExtra

private val TL_CLOCK_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val TL_CLOCK_12H: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm", Locale.US)

fun formatTimelapseEndClock(
    untilMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
    is24Hour: Boolean = false,
): String {
    val formatter = if (is24Hour) TL_CLOCK_24H else TL_CLOCK_12H
    return Instant.ofEpochMilli(untilMillis).atZone(zoneId).format(formatter)
}

fun formatFreeStorageGb(freeBytes: Long): String {
    val gb = freeBytes.coerceAtLeast(0L).toDouble() / (1024.0 * 1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f", gb)
}

fun computeExpectedFramesInWindow(
    durationSec: Int,
    intervalSec: Int,
): Int {
    val safeInterval = intervalSec.coerceIn(2, 5)
    val safeDuration = durationSec.coerceAtLeast(0)
    return if (safeDuration == 0) 0 else safeDuration / safeInterval
}

data class TimelapseUiSnapshot(
    val setupPending: Boolean = false,
    val isRecording: Boolean = false,
    val isTestMode: Boolean = false,
    val sessionId: String = "",
    val useFrontCamera: Boolean = true,
    val frameCount: Int = 0,
    val pauseReason: TimelapsePauseReason = TimelapsePauseReason.NONE,
    val stoppedLowStorage: Boolean = false,
    val testEndsAtMs: Long = 0L,
    val cameraFallbackMessageVisible: Boolean = false,
    val cameraFallbackIsError: Boolean = false,
    val openStudyStandRequested: Boolean = false,
)

object TimelapseRuntime {
    private val _snapshot = MutableStateFlow(TimelapseUiSnapshot())
    val snapshot: StateFlow<TimelapseUiSnapshot> = _snapshot.asStateFlow()

    fun beginAlarmStandSetup(sessionId: String) {
        _snapshot.value = TimelapseUiSnapshot(
            setupPending = true,
            isRecording = false,
            isTestMode = false,
            sessionId = sessionId,
            useFrontCamera = true,
        )
    }

    fun beginOneMinuteTest(sessionId: String) {
        _snapshot.value = TimelapseUiSnapshot(
            setupPending = true,
            isRecording = false,
            isTestMode = true,
            sessionId = sessionId,
            useFrontCamera = true,
        )
    }

    fun startRecording(useFrontCamera: Boolean, testDurationSec: Int, nowMillis: Long) {
        val current = _snapshot.value
        val sessionId = current.sessionId.ifBlank { "tl_$nowMillis" }
        _snapshot.value = current.copy(
            setupPending = false,
            isRecording = true,
            sessionId = sessionId,
            useFrontCamera = useFrontCamera,
            pauseReason = TimelapsePauseReason.NONE,
            stoppedLowStorage = false,
            openStudyStandRequested = false,
            testEndsAtMs = if (testDurationSec > 0) nowMillis + testDurationSec * 1_000L else 0L,
        )
    }

    fun updateFrameCount(frameCount: Int) {
        _snapshot.value = _snapshot.value.copy(frameCount = frameCount)
    }

    fun updatePauseReason(reason: TimelapsePauseReason) {
        _snapshot.value = _snapshot.value.copy(pauseReason = reason)
    }

    fun markLowStorageStopped() {
        _snapshot.value = _snapshot.value.copy(
            isRecording = false,
            stoppedLowStorage = true,
        )
    }

    fun markCameraFallbackVisible(visible: Boolean, isError: Boolean = false) {
        _snapshot.value = _snapshot.value.copy(
            setupPending = false,
            isRecording = false,
            isTestMode = false,
            cameraFallbackMessageVisible = visible,
            cameraFallbackIsError = visible && isError,
        )
    }

    fun stopSession() {
        _snapshot.value = TimelapseUiSnapshot(
            cameraFallbackMessageVisible = _snapshot.value.cameraFallbackMessageVisible,
            cameraFallbackIsError = _snapshot.value.cameraFallbackIsError,
        )
    }

    fun requestOpenStudyStand(sessionId: String? = null, useFrontCamera: Boolean? = null) {
        val current = _snapshot.value
        _snapshot.value = current.copy(
            openStudyStandRequested = true,
            sessionId = sessionId?.takeIf { it.isNotBlank() } ?: current.sessionId,
            useFrontCamera = useFrontCamera ?: current.useFrontCamera,
        )
    }

    fun clearOpenStudyStandRequest() {
        _snapshot.value = _snapshot.value.copy(openStudyStandRequested = false)
    }

    fun cancelSetup() {
        _snapshot.value = TimelapseUiSnapshot()
    }
}
