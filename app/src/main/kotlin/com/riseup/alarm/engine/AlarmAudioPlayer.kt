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
    private var isMuted = false
    private var duckFactor = 1.0f
    private var currentMode = AudioMode.NORMAL
    private var currentAlarm: Alarm? = null
    private var lastVolumeLevel = RAMP_START_VOLUME
    private var mediaPlayer: MediaPlayer? = null
    private var audioTrack: AudioTrack? = null
    private var focusRequest: AudioFocusRequest? = null
    private var rampJob: Job? = null
    private var vibrator: Vibrator? = null

    fun start(
        alarm: Alarm,
        initialMode: AudioMode = AudioMode.NORMAL,
        initialMuted: Boolean = false,
    ) {
        synchronized(lock) {
            if (isStarted) return
            isStarted = true
            isPaused = false
            isMuted = initialMuted
            duckFactor = 1.0f
            currentMode = initialMode
            currentAlarm = alarm
        }

        requestAlarmAudioFocus()
        ensureStreamAlarmAtMax()

        if (initialMode == AudioMode.EXTRA_LOUD) {
            startSirenOutput(alarm)
            AppLog.log("I", AUDIO_TAG, "audio mode=EXTRA_LOUD")
            return
        }

        val initialVolume = computeConfigurableRampVolume(
            elapsedMs = 0L,
            rampVolume = alarm.rampVolume,
            rampSeconds = alarm.rampSeconds,
        )
        synchronized(lock) { lastVolumeLevel = initialVolume }
        val startOutputVolume = if (initialMuted) 0f else initialVolume
        val candidates = buildSourceCandidates(alarm.ringtoneUri, startOutputVolume)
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

        startVolumeRamp(alarm.rampVolume, alarm.rampSeconds)

        if (alarm.vibrate && !initialMuted) {
            startVibration(ALARM_VIBRATION_PATTERN)
        }
    }

    fun setMode(mode: AudioMode) {
        val alarm: Alarm?
        synchronized(lock) {
            if (!isStarted || currentMode == mode) return
            currentMode = mode
            alarm = currentAlarm
        }
        if (mode == AudioMode.EXTRA_LOUD && alarm != null) {
            switchToExtraLoud(alarm)
        }
    }

    fun setMuted(muted: Boolean) {
        val targetLevel: Float
        val vibToCancel: Vibrator?
        val alarm: Alarm?
        val mode: AudioMode
        val shouldVibrate: Boolean
        synchronized(lock) {
            if (isMuted == muted) return
            isMuted = muted
            targetLevel = lastVolumeLevel
            alarm = currentAlarm
            mode = currentMode
            if (muted) {
                vibToCancel = vibrator
                vibrator = null
                shouldVibrate = false
            } else {
                vibToCancel = null
                shouldVibrate = isStarted && !isPaused && alarm?.vibrate == true
            }
        }
        runCatching { vibToCancel?.cancel() }
        applyEffectiveVolume(targetLevel)
        if (shouldVibrate) {
            val pattern = if (mode == AudioMode.EXTRA_LOUD) {
                EXTRA_LOUD_VIBRATION_PATTERN
            } else {
                ALARM_VIBRATION_PATTERN
            }
            startVibration(pattern)
        }
    }

    fun setDucking(ducked: Boolean) {
        val nextFactor = if (ducked) DUCK_VOLUME_FACTOR else 1.0f
        val targetLevel: Float
        synchronized(lock) {
            if (duckFactor == nextFactor) return
            duckFactor = nextFactor
            targetLevel = lastVolumeLevel
        }
        applyEffectiveVolume(targetLevel)
    }

    private fun switchToExtraLoud(alarm: Alarm) {
        val playerToRelease: MediaPlayer?
        val trackToRelease: AudioTrack?
        val jobToCancel: Job?
        val vibToCancel: Vibrator?
        synchronized(lock) {
            jobToCancel = rampJob
            rampJob = null
            playerToRelease = mediaPlayer
            mediaPlayer = null
            trackToRelease = audioTrack
            audioTrack = null
            vibToCancel = vibrator
            vibrator = null
            lastVolumeLevel = RAMP_END_VOLUME
        }
        jobToCancel?.cancel()
        if (playerToRelease != null) {
            runCatching { if (playerToRelease.isPlaying) playerToRelease.stop() }
            runCatching { playerToRelease.release() }
        }
        if (trackToRelease != null) {
            runCatching { trackToRelease.pause() }
            runCatching { trackToRelease.flush() }
            runCatching { trackToRelease.stop() }
            runCatching { trackToRelease.release() }
        }
        runCatching { vibToCancel?.cancel() }

        ensureStreamAlarmAtMax()
        startSirenOutput(alarm)
        AppLog.log("I", AUDIO_TAG, "audio mode=EXTRA_LOUD")
    }

    private fun startSirenOutput(alarm: Alarm) {
        val effectiveVol = synchronized(lock) {
            lastVolumeLevel = RAMP_END_VOLUME
            if (isMuted) 0f else RAMP_END_VOLUME * duckFactor
        }
        val (paused, muted) = synchronized(lock) { isPaused to isMuted }
        val sirenTrack = runCatching { createSirenAudioTrack(effectiveVol) }
            .onFailure { error -> AppLog.log("E", AUDIO_TAG, "E_SIREN_CREATE ${error.javaClass.simpleName}") }
            .getOrNull()
        if (sirenTrack != null) {
            synchronized(lock) { audioTrack = sirenTrack }
            if (!paused) {
                runCatching { sirenTrack.play() }
                    .onFailure { error -> AppLog.log("E", AUDIO_TAG, "E_SIREN_START ${error.javaClass.simpleName}") }
            }
        }
        if (alarm.vibrate && !paused && !muted) {
            startVibration(EXTRA_LOUD_VIBRATION_PATTERN)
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
        val mode: AudioMode
        synchronized(lock) {
            if (!isStarted || !isPaused) return
            isPaused = false
            player = mediaPlayer
            track = audioTrack
            vol = if (isMuted) 0f else lastVolumeLevel * duckFactor
            mode = currentMode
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
                val pattern = if (mode == AudioMode.EXTRA_LOUD) {
                    EXTRA_LOUD_VIBRATION_PATTERN
                } else {
                    ALARM_VIBRATION_PATTERN
                }
                startVibration(pattern)
            }
            AppLog.log("I", AUDIO_TAG, "audio resumed after mission pause")
        } else {
            AppLog.log("W", AUDIO_TAG, "audio resume fallback restarting")
            stop()
            start(alarm, initialMode = mode)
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
            isMuted = false
            duckFactor = 1.0f
            currentMode = AudioMode.NORMAL
            currentAlarm = null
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

    private fun createBeepAudioTrack(initialVolume: Float): AudioTrack =
        createLoopingPcmAudioTrack(generateSquareWaveBeepPcm(), initialVolume)

    private fun createSirenAudioTrack(initialVolume: Float): AudioTrack =
        createLoopingPcmAudioTrack(generateSirenSweepPcm(), initialVolume)

    private fun createLoopingPcmAudioTrack(pcm: ShortArray, initialVolume: Float): AudioTrack {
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

    private fun startVolumeRamp(rampVolume: Boolean, rampSeconds: Int) {
        if (!rampVolume) {
            applyCurrentVolume(RAMP_END_VOLUME)
            AppLog.log("I", AUDIO_TAG, formatRampLog(RAMP_END_VOLUME, 0L))
            return
        }
        val durationMs = rampSeconds.coerceIn(15, 600).toLong() * 1_000L
        val startMs = clockMillis()
        applyCurrentVolume(RAMP_START_VOLUME)
        AppLog.log("I", AUDIO_TAG, formatRampLog(RAMP_START_VOLUME, 0L))

        var lastLoggedElapsed = 0L
        val job = scope.launch {
            while (isActive) {
                delay(RAMP_STEP_MS)
                val elapsed = (clockMillis() - startMs).coerceAtLeast(0L)
                val level = computeConfigurableRampVolume(
                    elapsedMs = elapsed,
                    rampVolume = true,
                    rampSeconds = rampSeconds,
                )
                applyCurrentVolume(level)
                if (elapsed >= durationMs) {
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
        synchronized(lock) {
            lastVolumeLevel = level
        }
        applyEffectiveVolume(level)
    }

    private fun applyEffectiveVolume(baseLevel: Float) {
        val player: MediaPlayer?
        val track: AudioTrack?
        val paused: Boolean
        val effective: Float
        synchronized(lock) {
            paused = isPaused
            effective = if (isMuted) 0f else baseLevel * duckFactor
            player = mediaPlayer
            track = audioTrack
        }
        if (paused) return
        if (player != null) {
            runCatching { player.setVolume(effective, effective) }
        }
        if (track != null) {
            runCatching { track.setVolume(effective) }
        }
    }

    private fun startVibration(pattern: LongArray = ALARM_VIBRATION_PATTERN) {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        if (!vib.hasVibrator()) return
        synchronized(lock) { vibrator = vib }

        val effect = VibrationEffect.createWaveform(pattern, 1)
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
