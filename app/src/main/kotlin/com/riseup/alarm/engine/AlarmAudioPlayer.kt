package com.riseup.alarm.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.diag.AppLog
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val AUDIO_TAG = "AlarmAudio"

class AlarmAudioPlayer(
    context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val alarmAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val lock = Any()
    private var isStarted = false
    private var isPaused = false
    private var lastVolumeLevel = RAMP_START_VOLUME
    private var mediaPlayer: MediaPlayer? = null
    private var audioTrack: AudioTrack? = null
    private var focusRequest: AudioFocusRequest? = null
    private var rampJob: Job? = null
    private var vibrator: Vibrator? = null

    fun start(alarm: Alarm) {
        synchronized(lock) {
            if (isStarted) return
            isStarted = true
            isPaused = false
        }

        requestAlarmAudioFocus()
        ensureStreamAlarmAtMax()

        val initialVolume = computeRampVolume(elapsedMs = 0L, rampVolume = alarm.rampVolume)
        val candidates = buildSourceCandidates(alarm.ringtoneUri, initialVolume)
        val selected = selectFirstPlayableSource(
            candidates = candidates,
            logInfo = { msg -> AppLog.log("I", AUDIO_TAG, msg) },
            logWarn = { msg -> AppLog.log("W", AUDIO_TAG, msg) },
        )

        when (val output = selected?.second) {
            is MediaPlayer -> {
                synchronized(lock) { mediaPlayer = output }
                runCatching { output.start() }
                    .onFailure { error ->
                        AppLog.log("E", AUDIO_TAG, "E_AUDIO_START ${error.javaClass.simpleName}")
                    }
            }
            is AudioTrack -> {
                synchronized(lock) { audioTrack = output }
                runCatching { output.play() }
                    .onFailure { error ->
                        AppLog.log("E", AUDIO_TAG, "E_BEEP_START ${error.javaClass.simpleName}")
                    }
            }
            null -> AppLog.log("E", AUDIO_TAG, "E_AUDIO_NO_SOURCE")
        }

        startVolumeRamp(alarm.rampVolume)

        if (alarm.vibrate) {
            startVibration()
        }
    }

    fun pause() {
        val player: MediaPlayer?
        val track: AudioTrack?
        val vib: Vibrator?
        synchronized(lock) {
            if (!isStarted || isPaused) return
            isPaused = true
            player = mediaPlayer
            track = audioTrack
            vib = vibrator
            vibrator = null
        }
        runCatching {
            if (player != null && player.isPlaying) {
                player.pause()
            }
        }
        runCatching { track?.pause() }
        runCatching { vib?.cancel() }
        AppLog.log("I", AUDIO_TAG, "audio paused for mission start")
    }

    fun resume(alarm: Alarm) {
        val player: MediaPlayer?
        val track: AudioTrack?
        val vol: Float
        synchronized(lock) {
            if (!isStarted || !isPaused) return
            isPaused = false
            player = mediaPlayer
            track = audioTrack
            vol = lastVolumeLevel
        }
        ensureStreamAlarmAtMax()
        var resumed = false
        if (player != null) {
            resumed = runCatching {
                player.setVolume(vol, vol)
                player.start()
                true
            }.getOrDefault(false)
        } else if (track != null) {
            resumed = runCatching {
                track.setVolume(vol)
                track.play()
                true
            }.getOrDefault(false)
        }
        if (resumed) {
            if (alarm.vibrate) {
                startVibration()
            }
            AppLog.log("I", AUDIO_TAG, "audio resumed after mission pause")
        } else {
            AppLog.log("W", AUDIO_TAG, "audio resume fallback restarting")
            stop()
            start(alarm)
        }
    }

    fun stop() {
        val playerToRelease: MediaPlayer?
        val trackToRelease: AudioTrack?
        val focusToAbandon: AudioFocusRequest?
        val jobToCancel: Job?
        val vibratorToCancel: Vibrator?

        synchronized(lock) {
            if (!isStarted && mediaPlayer == null && audioTrack == null && vibrator == null) {
                return
            }
            isStarted = false
            isPaused = false
            jobToCancel = rampJob
            rampJob = null
            playerToRelease = mediaPlayer
            mediaPlayer = null
            trackToRelease = audioTrack
            audioTrack = null
            focusToAbandon = focusRequest
            focusRequest = null
            vibratorToCancel = vibrator
            vibrator = null
        }

        jobToCancel?.cancel()

        if (playerToRelease != null) {
            runCatching {
                if (playerToRelease.isPlaying) {
                    playerToRelease.stop()
                }
            }
            runCatching { playerToRelease.release() }
        }

        if (trackToRelease != null) {
            runCatching { trackToRelease.pause() }
            runCatching { trackToRelease.flush() }
            runCatching { trackToRelease.stop() }
            runCatching { trackToRelease.release() }
        }

        if (vibratorToCancel != null) {
            runCatching { vibratorToCancel.cancel() }
        }

        if (focusToAbandon != null) {
            runCatching { audioManager.abandonAudioFocusRequest(focusToAbandon) }
        }

        AppLog.log("I", AUDIO_TAG, "audio stopped")
    }

    fun enforceMaxAlarmVolume(throttle: VolumeLogThrottle) {
        synchronized(lock) {
            if (isPaused) return
        }
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        if (currentVol < maxVol) {
            runCatching {
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
            }
            if (throttle.shouldLog(clockMillis())) {
                AppLog.log("W", AUDIO_TAG, "volume restored $currentVol -> $maxVol")
            }
        }
    }

    private fun ensureStreamAlarmAtMax() {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
        }
    }

    private fun requestAlarmAudioFocus() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(alarmAudioAttributes)
            .setOnAudioFocusChangeListener { change ->
                // Never stop the alarm on audio focus loss.
                AppLog.log("I", AUDIO_TAG, "audio focus change=$change")
            }
            .build()
        synchronized(lock) { focusRequest = request }
        runCatching { audioManager.requestAudioFocus(request) }
    }

    private fun buildSourceCandidates(
        ringtoneUri: String?,
        initialVolume: Float,
    ): List<Pair<AudioSourceType, () -> Any?>> = listOf(
        AudioSourceType.ALARM_URI to {
            if (ringtoneUri.isNullOrBlank()) null
            else createMediaPlayer(Uri.parse(ringtoneUri), initialVolume)
        },
        AudioSourceType.DEFAULT_ALARM to {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: return@to null
            createMediaPlayer(uri, initialVolume)
        },
        AudioSourceType.DEFAULT_RINGTONE to {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) ?: return@to null
            createMediaPlayer(uri, initialVolume)
        },
        AudioSourceType.GENERATED_BEEP to {
            createBeepAudioTrack(initialVolume)
        },
    )

    private fun createMediaPlayer(uri: Uri, initialVolume: Float): MediaPlayer {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(alarmAudioAttributes)
            player.setDataSource(appContext, uri)
            player.isLooping = true
            player.prepare()
            player.setVolume(initialVolume, initialVolume)
            applyPreferredSpeaker(player)
            return player
        } catch (error: Throwable) {
            runCatching { player.release() }
            throw error
        }
    }

    private fun createBeepAudioTrack(initialVolume: Float): AudioTrack {
        val pcm = generateSquareWaveBeepPcm()
        val byteCount = pcm.size * 2
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(BEEP_SAMPLE_RATE_HZ)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = AudioTrack.Builder()
            .setAudioAttributes(alarmAudioAttributes)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(byteCount)
            .build()

        try {
            track.write(pcm, 0, pcm.size)
            track.setLoopPoints(0, pcm.size, -1)
            track.setVolume(initialVolume)
            applyPreferredSpeaker(track)
            return track
        } catch (error: Throwable) {
            runCatching { track.release() }
            throw error
        }
    }

    private fun applyPreferredSpeaker(target: Any) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            AppLog.log("E", AUDIO_TAG, ERROR_SPEAKER_FORCE_UNAVAILABLE)
            return
        }
        val speaker = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        if (speaker == null) {
            AppLog.log("E", AUDIO_TAG, ERROR_SPEAKER_PREFERRED_FAILED)
            return
        }
        val success = try {
            when (target) {
                is MediaPlayer -> target.setPreferredDevice(speaker)
                is AudioTrack -> target.setPreferredDevice(speaker)
                else -> false
            }
        } catch (error: Throwable) {
            AppLog.log(
                "E",
                AUDIO_TAG,
                "$ERROR_SPEAKER_PREFERRED_FAILED ${error.javaClass.simpleName}: ${error.message}",
            )
            false
        }
        if (!success) {
            AppLog.log("E", AUDIO_TAG, ERROR_SPEAKER_PREFERRED_FAILED)
        }
    }

    private fun startVolumeRamp(rampVolume: Boolean) {
        if (!rampVolume) {
            applyCurrentVolume(RAMP_END_VOLUME)
            AppLog.log("I", AUDIO_TAG, formatRampLog(RAMP_END_VOLUME, 0L))
            return
        }
        val startMs = clockMillis()
        applyCurrentVolume(RAMP_START_VOLUME)
        AppLog.log("I", AUDIO_TAG, formatRampLog(RAMP_START_VOLUME, 0L))

        var lastLoggedElapsed = 0L
        val job = scope.launch {
            while (isActive) {
                delay(RAMP_STEP_MS)
                val elapsed = (clockMillis() - startMs).coerceAtLeast(0L)
                val level = computeRampVolume(elapsed, rampVolume = true)
                applyCurrentVolume(level)
                if (elapsed >= RAMP_DURATION_MS) {
                    AppLog.log("I", AUDIO_TAG, formatRampLog(RAMP_END_VOLUME, elapsed))
                    break
                } else if (elapsed - lastLoggedElapsed >= RAMP_LOG_INTERVAL_MS) {
                    lastLoggedElapsed = elapsed
                    AppLog.log("I", AUDIO_TAG, formatRampLog(level, elapsed))
                }
            }
        }
        synchronized(lock) { rampJob = job }
    }

    private fun applyCurrentVolume(level: Float) {
        val player: MediaPlayer?
        val track: AudioTrack?
        val paused: Boolean
        synchronized(lock) {
            lastVolumeLevel = level
            paused = isPaused
            player = mediaPlayer
            track = audioTrack
        }
        if (paused) return
        if (player != null) {
            runCatching { player.setVolume(level, level) }
        }
        if (track != null) {
            runCatching { track.setVolume(level) }
        }
    }

    private fun startVibration() {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        if (!vib.hasVibrator()) return
        synchronized(lock) { vibrator = vib }

        val effect = VibrationEffect.createWaveform(ALARM_VIBRATION_PATTERN, 1)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(effect, alarmAudioAttributes)
            }
        }
    }

    private fun formatRampLog(level: Float, elapsedMs: Long): String =
        String.format(Locale.US, "audio ramp volume=%.2f elapsedMs=%d", level, elapsedMs)
}
