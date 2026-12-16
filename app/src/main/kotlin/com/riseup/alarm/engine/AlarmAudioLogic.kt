package com.riseup.alarm.engine

import com.riseup.alarm.session.SessionState
import kotlin.math.PI
import kotlin.math.sin

const val RAMP_START_VOLUME = 0.3f
const val RAMP_END_VOLUME = 1.0f
const val RAMP_DURATION_MS = 30_000L
const val RAMP_STEP_MS = 500L
const val RAMP_LOG_INTERVAL_MS = 5_000L

const val VOLUME_LOCK_INTERVAL_MS = 1_000L
const val VOLUME_LOCK_LOG_THROTTLE_MS = 10_000L
const val MISSION_START_AUDIO_PAUSE_MS = 10_000L

fun shouldPauseAudioOnTransition(
    previousState: SessionState?,
    nextState: SessionState,
): Boolean = previousState == SessionState.RINGING && nextState == SessionState.MISSION

const val BEEP_SAMPLE_RATE_HZ = 44_100
const val BEEP_FREQUENCY_HZ = 880.0
const val BEEP_ON_MS = 500
const val BEEP_OFF_MS = 500
private const val BEEP_AMPLITUDE: Short = 24_000

val ALARM_VIBRATION_PATTERN: LongArray = longArrayOf(0L, 800L, 600L)

const val ERROR_SPEAKER_PREFERRED_FAILED = "E_SPEAKER_PREFERRED_FAILED"
const val ERROR_SPEAKER_FORCE_UNAVAILABLE = "E_SPEAKER_FORCE_UNAVAILABLE"

enum class AudioSourceType(val logValue: String) {
    ALARM_URI("alarm_uri"),
    DEFAULT_ALARM("default_alarm"),
    DEFAULT_RINGTONE("default_ringtone"),
    GENERATED_BEEP("generated_beep"),
}

fun computeRampVolume(elapsedMs: Long, rampVolume: Boolean): Float {
    if (!rampVolume) return RAMP_END_VOLUME
    if (elapsedMs <= 0L) return RAMP_START_VOLUME
    if (elapsedMs >= RAMP_DURATION_MS) return RAMP_END_VOLUME
    val fraction = elapsedMs.toFloat() / RAMP_DURATION_MS.toFloat()
    return RAMP_START_VOLUME + (RAMP_END_VOLUME - RAMP_START_VOLUME) * fraction
}

fun <T> selectFirstPlayableSource(
    candidates: List<Pair<AudioSourceType, () -> T?>>,
    logInfo: (String) -> Unit,
    logWarn: (String) -> Unit,
): Pair<AudioSourceType, T>? {
    for ((sourceType, factory) in candidates) {
        val created = try {
            factory()
        } catch (error: Throwable) {
            logWarn("audio source_failed=${sourceType.logValue} error=${error.javaClass.simpleName}")
            null
        }
        if (created != null) {
            logInfo("audio source=${sourceType.logValue}")
            return sourceType to created
        }
    }
    return null
}

fun generateSquareWaveBeepPcm(
    sampleRateHz: Int = BEEP_SAMPLE_RATE_HZ,
    frequencyHz: Double = BEEP_FREQUENCY_HZ,
    onMs: Int = BEEP_ON_MS,
    offMs: Int = BEEP_OFF_MS,
): ShortArray {
    val onSamples = (sampleRateHz.toLong() * onMs / 1000L).toInt()
    val offSamples = (sampleRateHz.toLong() * offMs / 1000L).toInt()
    val pcm = ShortArray(onSamples + offSamples)
    val twoPiF = 2.0 * PI * frequencyHz
    for (i in 0 until onSamples) {
        val sample = sin(twoPiF * i / sampleRateHz)
        pcm[i] = if (sample >= 0.0) BEEP_AMPLITUDE else (-BEEP_AMPLITUDE).toShort()
    }
    return pcm
}

class VolumeLogThrottle(
    private val minIntervalMs: Long = VOLUME_LOCK_LOG_THROTTLE_MS,
) {
    private var lastLoggedAtMs: Long = Long.MIN_VALUE

    fun shouldLog(nowMs: Long): Boolean {
        if (lastLoggedAtMs == Long.MIN_VALUE || (nowMs - lastLoggedAtMs) >= minIntervalMs) {
            lastLoggedAtMs = nowMs
            return true
        }
        return false
    }
}
