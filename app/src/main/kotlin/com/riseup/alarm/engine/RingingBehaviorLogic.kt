package com.riseup.alarm.engine

import com.riseup.alarm.data.AUTO_DISMISS_MIN_RANGE
import com.riseup.alarm.data.EXTRA_LOUD_AFTER_SEC_RANGE
import com.riseup.alarm.data.RAMP_SECONDS_RANGE
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionState
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.sin

enum class AudioMode {
    NORMAL,
    EXTRA_LOUD,
}

const val SIREN_MIN_FREQ_HZ = 700.0
const val SIREN_MAX_FREQ_HZ = 1100.0
const val SIREN_SWEEP_MS = 1_000
private const val SIREN_AMPLITUDE: Short = 30_000

val EXTRA_LOUD_VIBRATION_PATTERN: LongArray = longArrayOf(0L, 1000L, 300L)

const val LABEL_VOICE_INTERVAL_MS = 60_000L
const val DUCK_VOLUME_FACTOR = 0.4f

const val ERROR_TTS_INIT = "E_TTS_INIT"
const val ERROR_AUTO_DISMISS = "E_AUTO_DISMISS"
const val EXTRA_AUTO_DISMISS_RING_AT = "auto_dismiss_ring_at"
const val AUTO_DISMISS_REQUEST_CODE = 2002

/**
 * In-memory debug-only override for Developer menu "Set extra loud to 10 s for next alarm".
 */
object RingingDebugOverrides {
    private val nextExtraLoudSec = AtomicReference<Int?>(null)

    fun setNextExtraLoudSeconds(seconds: Int?) {
        nextExtraLoudSec.set(seconds)
    }

    fun consumeNextExtraLoudSeconds(): Int? = nextExtraLoudSec.getAndSet(null)
}

fun resolveRingStartMillis(session: AlarmSession): Long =
    if (session.ringStartedAt > 0L) session.ringStartedAt else session.firedAt

/**
 * Normal alarm and relapse rings start in [AudioMode.NORMAL].
 * Future non-alarm reasons (such as WAKE_CHECK) start in [AudioMode.EXTRA_LOUD].
 */
fun initialAudioModeForReason(ringReason: RingReason): AudioMode = when (ringReason) {
    RingReason.ALARM,
    RingReason.RELAPSE,
    RingReason.START_MISSED,
    -> AudioMode.NORMAL
    RingReason.WAKE_CHECK -> AudioMode.EXTRA_LOUD
}

fun extraLoudDeadlineMs(
    ringStartedAtMs: Long,
    extraLoudAfterSec: Int,
    debugOverrideSec: Int? = null,
): Long {
    val delaySec = debugOverrideSec ?: extraLoudAfterSec.coerceIn(EXTRA_LOUD_AFTER_SEC_RANGE)
    return ringStartedAtMs + delaySec.toLong() * 1_000L
}

fun shouldSwitchToExtraLoud(
    state: SessionState,
    extraLoudEnabled: Boolean,
    ringStartedAtMs: Long,
    extraLoudAfterSec: Int,
    nowMs: Long,
    debugOverrideSec: Int? = null,
): Boolean {
    if (state != SessionState.RINGING || !extraLoudEnabled || ringStartedAtMs <= 0L) {
        return false
    }
    return nowMs >= extraLoudDeadlineMs(ringStartedAtMs, extraLoudAfterSec, debugOverrideSec)
}

fun computeConfigurableRampVolume(
    elapsedMs: Long,
    rampVolume: Boolean,
    rampSeconds: Int,
): Float {
    if (!rampVolume) return RAMP_END_VOLUME
    val durationMs = rampSeconds.coerceIn(RAMP_SECONDS_RANGE).toLong() * 1_000L
    if (elapsedMs <= 0L) return RAMP_START_VOLUME
    if (elapsedMs >= durationMs) return RAMP_END_VOLUME
    val fraction = elapsedMs.toFloat() / durationMs.toFloat()
    return RAMP_START_VOLUME + (RAMP_END_VOLUME - RAMP_START_VOLUME) * fraction
}

fun shouldSpeakLabel(
    labelVoiceEnabled: Boolean,
    label: String,
    state: SessionState,
): Boolean = labelVoiceEnabled &&
    label.isNotBlank() &&
    (state == SessionState.RINGING || state == SessionState.MISSION)

fun nextLabelSpeechTimeMs(
    ringStartedAtMs: Long,
    nowMs: Long,
    intervalMs: Long = LABEL_VOICE_INTERVAL_MS,
): Long {
    if (ringStartedAtMs <= 0L || intervalMs <= 0L) return nowMs + intervalMs.coerceAtLeast(1_000L)
    val firstAt = ringStartedAtMs + intervalMs
    if (nowMs < firstAt) return firstAt
    val elapsed = nowMs - ringStartedAtMs
    val nextTickIndex = (elapsed / intervalMs) + 1L
    return ringStartedAtMs + nextTickIndex * intervalMs
}

fun computeAutoDismissTriggerMs(
    ringStartedAtMs: Long,
    autoDismissMin: Int,
): Long? {
    if (autoDismissMin <= 0 || ringStartedAtMs <= 0L) return null
    val clampedMin = autoDismissMin.coerceIn(AUTO_DISMISS_MIN_RANGE.first + 1, AUTO_DISMISS_MIN_RANGE.last)
    return ringStartedAtMs + clampedMin.toLong() * 60_000L
}

fun shouldHandleAutoDismissFire(state: SessionState): Boolean =
    state == SessionState.RINGING

fun generateSirenSweepPcm(
    sampleRateHz: Int = BEEP_SAMPLE_RATE_HZ,
    minFreqHz: Double = SIREN_MIN_FREQ_HZ,
    maxFreqHz: Double = SIREN_MAX_FREQ_HZ,
    durationMs: Int = SIREN_SWEEP_MS,
): ShortArray {
    val sampleCount = (sampleRateHz.toLong() * durationMs / 1_000L).toInt().coerceAtLeast(1)
    val pcm = ShortArray(sampleCount)
    var phase = 0.0
    val denom = (sampleCount - 1).coerceAtLeast(1).toDouble()
    for (i in 0 until sampleCount) {
        val t = i / denom
        // Smooth linear sweep 700 -> 1100 Hz over 1 s
        val freq = minFreqHz + (maxFreqHz - minFreqHz) * t
        phase += (2.0 * PI * freq) / sampleRateHz.toDouble()
        pcm[i] = (sin(phase) * SIREN_AMPLITUDE).toInt().toShort()
    }
    return pcm
}
