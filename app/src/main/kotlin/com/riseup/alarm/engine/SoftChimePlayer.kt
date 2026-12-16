package com.riseup.alarm.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.PowerManager
import com.riseup.alarm.diag.AppLog
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

const val SOFT_CHIME_SAMPLE_RATE_HZ = 44_100
const val SOFT_CHIME_FREQ_HZ = 660.0
const val SOFT_CHIME_TONE_MS = 600
const val SOFT_CHIME_GAP_MS = 200
const val SOFT_CHIME_REPEAT_COUNT = 2
const val SOFT_CHIME_VOLUME_FRACTION = 0.6f
const val PREP_WAKE_SCREEN_MS = 10_000L
private const val PREP_WAKE_LOCK_TAG = "riseup:prep_end"
private const val CHIME_TAG = "SoftChime"

/**
 * Generates mono 16-bit PCM for a soft 660 Hz chime of 600 ms played twice with a short gap.
 */
fun generateSoftChimePcm(
    sampleRateHz: Int = SOFT_CHIME_SAMPLE_RATE_HZ,
    freqHz: Double = SOFT_CHIME_FREQ_HZ,
    toneDurationMs: Int = SOFT_CHIME_TONE_MS,
    gapMs: Int = SOFT_CHIME_GAP_MS,
    repeatCount: Int = SOFT_CHIME_REPEAT_COUNT,
): ShortArray {
    val toneSamples = ((sampleRateHz * toneDurationMs) / 1000).coerceAtLeast(1)
    val gapSamples = ((sampleRateHz * gapMs) / 1000).coerceAtLeast(0)
    val totalSamples = repeatCount * toneSamples + ((repeatCount - 1).coerceAtLeast(0) * gapSamples)
    val out = ShortArray(totalSamples)
    val fadeSamples = (sampleRateHz * 12) / 1000 // 12 ms smooth taper prevents click
    val amplitude = Short.MAX_VALUE * 0.55

    var cursor = 0
    for (pulse in 0 until repeatCount) {
        for (i in 0 until toneSamples) {
            val env = when {
                fadeSamples > 0 && i < fadeSamples -> i.toDouble() / fadeSamples
                fadeSamples > 0 && (toneSamples - 1 - i) < fadeSamples ->
                    (toneSamples - 1 - i).toDouble() / fadeSamples
                else -> 1.0
            }
            val angle = 2.0 * PI * freqHz * i.toDouble() / sampleRateHz.toDouble()
            out[cursor + i] = (sin(angle) * amplitude * env).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        cursor += toneSamples
        if (pulse < repeatCount - 1) {
            cursor += gapSamples
        }
    }
    return out
}

object SoftChimePlayer {
    private val isPlaying = AtomicBoolean(false)

    fun playOnce(context: Context) {
        if (!isPlaying.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        thread(start = true, isDaemon = true, name = "riseup-soft-chime") {
            var track: AudioTrack? = null
            try {
                val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                var trackVolume = 1.0f
                if (audioManager != null) {
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                    val targetStreamVol = (maxVol * SOFT_CHIME_VOLUME_FRACTION).roundToInt().coerceAtLeast(1)
                    val setOk = runCatching {
                        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetStreamVol, 0)
                        audioManager.getStreamVolume(AudioManager.STREAM_ALARM) == targetStreamVol
                    }.getOrDefault(false)
                    if (!setOk) {
                        trackVolume = SOFT_CHIME_VOLUME_FRACTION
                    }
                } else {
                    trackVolume = SOFT_CHIME_VOLUME_FRACTION
                }

                val pcm = generateSoftChimePcm()
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SOFT_CHIME_SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.setVolume(trackVolume)
                track.play()
                val playMs = ((pcm.size.toLong() * 1000L) / SOFT_CHIME_SAMPLE_RATE_HZ) + 120L
                Thread.sleep(playMs)
                AppLog.log("I", CHIME_TAG, "soft chime played")
            } catch (err: Throwable) {
                AppLog.log("W", CHIME_TAG, "soft chime error=${err.javaClass.simpleName}")
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
                isPlaying.set(false)
            }
        }
    }

    fun wakeScreenBriefly(context: Context, durationMs: Long = PREP_WAKE_SCREEN_MS) {
        val powerManager = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return
        runCatching {
            @Suppress("DEPRECATION")
            val flags = PowerManager.FULL_WAKE_LOCK or
                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE
            val lock = powerManager.newWakeLock(flags, PREP_WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
            }
            lock.acquire(durationMs)
        }.onFailure {
            runCatching {
                val partial = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, PREP_WAKE_LOCK_TAG).apply {
                    setReferenceCounted(false)
                }
                partial.acquire(durationMs)
            }
        }
    }
}
