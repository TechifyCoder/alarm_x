package com.riseup.alarm.timelapse

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.text.format.DateFormat
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.riseup.alarm.AppContainer
import com.riseup.alarm.MainActivity
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.SessionState
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TIMELAPSE_TAG = "TimelapseService"
private const val HEARTBEAT_PERSIST_INTERVAL_MS = 5_000L
private const val CAPTURE_ALARM_REFRESH_INTERVAL_MS = 15_000L

class TimelapseService : LifecycleService() {

    private var cameraProvider: ProcessCameraProvider? = null
    private var analysisExecutor: ExecutorService? = null
    private var currentSessionId: String = ""
    private var sessionDir: File? = null
    private var startedAtMs: Long = 0L
    private var lastSavedAtMs: Long = 0L
    private var lastPersistedHeartbeatMs: Long = 0L
    private var lastCaptureAlarmRefreshMs: Long = 0L
    private var intervalSec: Int = 2
    private var targetLongSide: Int = 960
    private var lockedSize: Pair<Int, Int>? = null
    private var frameCount: Int = 0
    private var pauseReason: TimelapsePauseReason = TimelapsePauseReason.NONE
    private var testEndsAtMs: Long = 0L
    private var stopCleanly = false

    override fun onCreate() {
        super.onCreate()
        AppContainer.init(applicationContext)
        ensureChannel()
        analysisExecutor = Executors.newSingleThreadExecutor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val hasStartExtra = intent?.getBooleanExtra(EXTRA_START_CAPTURE, false) == true
        if (!shouldStartCameraOnServiceIntent(hasStartExtra)) {
            // Do not attempt to re-open the camera from a background restart.
            postResumeNotification()
            stopSelf()
            return START_NOT_STICKY
        }

        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID)?.takeIf { it.isNotBlank() }
            ?: "tl_${System.currentTimeMillis()}"
        val useFront = intent?.getBooleanExtra(EXTRA_USE_FRONT, true) ?: true
        val testDurationSec = intent?.getIntExtra(EXTRA_TEST_DURATION_SEC, 0) ?: 0
        stopCleanly = false

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        } else {
            0
        }
        val startedForeground = runCatching {
            ServiceCompat.startForeground(
                this,
                TIMELAPSE_NOTIFICATION_ID,
                buildStatusNotification(TimelapsePauseReason.NONE),
                fgsType,
            )
        }.onFailure { err ->
            AppLog.log("E", TIMELAPSE_TAG, "$LOG_CAMERA_UNAVAILABLE ${err.javaClass.simpleName}: ${err.message}")
        }.isSuccess

        if (!startedForeground) {
            stopSelf()
            return START_NOT_STICKY
        }

        isRunning = true
        currentSessionId = sessionId
        lastSavedAtMs = 0L
        lastPersistedHeartbeatMs = 0L
        lastCaptureAlarmRefreshMs = 0L
        pauseReason = TimelapsePauseReason.NONE
        val dir = File(filesDir, "timelapse/$sessionId").apply { mkdirs() }
        sessionDir = dir
        val existingMeta = decodeTimelapseMeta(runCatching { File(dir, "meta.json").readText() }.getOrNull())
        val diskMaxFrame = dir.listFiles()
            ?.mapNotNull { Regex("""frame_(\d+)\.jpg""").matchEntire(it.name)?.groupValues?.get(1)?.toIntOrNull() }
            ?.maxOrNull() ?: 0
        val recoveredCount = maxOf(existingMeta?.frameCount ?: 0, diskMaxFrame)
        if (recoveredCount > 0) {
            startedAtMs = existingMeta?.startedAt ?: System.currentTimeMillis()
            frameCount = recoveredCount
            lockedSize = if (existingMeta != null && existingMeta.width > 0 && existingMeta.height > 0) {
                existingMeta.width to existingMeta.height
            } else {
                null
            }
            AppLog.log("I", TIMELAPSE_TAG, LOG_TIMELAPSE_RESUMED)
        } else {
            startedAtMs = System.currentTimeMillis()
            frameCount = 0
            lockedSize = null
        }
        testEndsAtMs = if (testDurationSec > 0) System.currentTimeMillis() + testDurationSec * 1_000L else 0L
        TimelapseRuntime.updateFrameCount(frameCount)

        lifecycleScope.launch {
            val settings = runCatching { AppContainer.settingsStore.settings.first() }.getOrNull()
            intervalSec = settings?.timelapseIntervalSec ?: 2
            targetLongSide = settings?.timelapseFrameSize ?: 960
            AppContainer.monitorCoordinator.onStandCaptureStarted(
                sessionId = sessionId,
                useFront = useFront,
                nowMillis = System.currentTimeMillis(),
            )
            updateNotification(pauseReason)
            bindCameraAnalysis(useFront)
        }

        return START_STICKY
    }

    private fun bindCameraAnalysis(useFront: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            AppLog.log("E", TIMELAPSE_TAG, LOG_CAMERA_UNAVAILABLE)
            stopSelf()
            return
        }

        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener(
            {
                try {
                    val provider = providerFuture.get()
                    cameraProvider = provider
                    val preferred = if (useFront) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    val selector = when {
                        provider.hasCamera(preferred) -> preferred
                        provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                        provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> throw IllegalStateException("No camera available")
                    }

                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .build()

                    val executor = analysisExecutor ?: Executors.newSingleThreadExecutor().also {
                        analysisExecutor = it
                    }
                    analysis.setAnalyzer(executor) { imageProxy ->
                        try {
                            handleFrame(imageProxy)
                        } finally {
                            imageProxy.close()
                        }
                    }

                    provider.unbindAll()
                    provider.bindToLifecycle(this, selector, analysis)
                    AppLog.log("I", TIMELAPSE_TAG, "timelapse camera bound front=$useFront interval=${intervalSec}s size=$targetLongSide")
                } catch (err: Exception) {
                    AppLog.log("E", TIMELAPSE_TAG, "$LOG_CAMERA_UNAVAILABLE ${err.javaClass.simpleName}: ${err.message}")
                    stopSelf()
                }
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    private fun handleFrame(imageProxy: androidx.camera.core.ImageProxy) {
        if (stopCleanly) return
        val now = System.currentTimeMillis()
        val sessionNow = AppContainer.sessionRepository.session.value
        if (testEndsAtMs > 0L && now >= testEndsAtMs && sessionNow.state != SessionState.MONITORING) {
            stopCleanly = true
            flushMeta(finished = false)
            val sid = currentSessionId
            TimelapseRuntime.stopSession()
            lifecycleScope.launch(Dispatchers.Main) {
                stopSelf()
                if (sid.isNotBlank()) {
                    TimelapseEncodeService.start(applicationContext, sid)
                }
            }
            return
        }

        val freeMb = readFreeStorageMb()
        val nextPause = if (shouldStopForLowStorage(freeMb)) {
            if (pauseReason != TimelapsePauseReason.LOW_STORAGE) {
                AppLog.log("E", TIMELAPSE_TAG, LOG_STORAGE_LOW)
                flushMeta(finished = false)
            }
            TimelapsePauseReason.LOW_STORAGE
        } else {
            val (tempC, batteryPct, charging) = readBatterySnapshot()
            evaluateTimelapseGuard(
                if (pauseReason == TimelapsePauseReason.LOW_STORAGE) TimelapsePauseReason.NONE else pauseReason,
                tempC,
                batteryPct,
                charging,
            )
        }
        if (nextPause != pauseReason) {
            pauseReason = nextPause
            TimelapseRuntime.updatePauseReason(nextPause)
            updateNotification(nextPause)
            val isPaused = nextPause != TimelapsePauseReason.NONE
            lifecycleScope.launch(Dispatchers.IO) {
                AppContainer.monitorCoordinator.onStandPauseChanged(paused = isPaused, nowMillis = now)
            }
            if (!isPaused) {
                lastPersistedHeartbeatMs = now
                lastCaptureAlarmRefreshMs = now
            }
        }
        if (nextPause != TimelapsePauseReason.NONE) return
        if (!shouldAcceptFrame(lastSavedAtMs, now, intervalSec)) return

        val dir = sessionDir ?: return
        val nextNumber = frameCount + 1
        val outputFile = File(dir, formatFrameFilename(nextNumber))
        val encodedSize = runCatching {
            TimelapseFrameEncoder.encodeAndSave(
                imageProxy = imageProxy,
                outputFile = outputFile,
                targetLongSide = targetLongSide,
                lockedSize = lockedSize,
                jpegQuality = JPEG_QUALITY,
            )
        }.onFailure { err ->
            AppLog.log("E", TIMELAPSE_TAG, "E_TIMELAPSE_ENCODE ${err.javaClass.simpleName}")
        }.getOrNull() ?: return

        if (lockedSize == null) {
            lockedSize = encodedSize
        }
        frameCount = nextNumber
        lastSavedAtMs = now
        TimelapseRuntime.updateFrameCount(frameCount)
        if (shouldFlushMeta(frameCount)) {
            flushMeta(finished = false)
        }
        if (lastPersistedHeartbeatMs == 0L || (now - lastPersistedHeartbeatMs) >= HEARTBEAT_PERSIST_INTERVAL_MS) {
            lastPersistedHeartbeatMs = now
            val refreshAlarm = lastCaptureAlarmRefreshMs == 0L ||
                (now - lastCaptureAlarmRefreshMs) >= CAPTURE_ALARM_REFRESH_INTERVAL_MS
            if (refreshAlarm) {
                lastCaptureAlarmRefreshMs = now
            }
            lifecycleScope.launch(Dispatchers.IO) {
                AppContainer.monitorCoordinator.onStandFrameSaved(
                    nowMillis = now,
                    scheduleAlarm = refreshAlarm,
                )
            }
        }
    }

    private fun flushMeta(finished: Boolean) {
        val dir = sessionDir ?: return
        val size = lockedSize ?: (0 to 0)
        val meta = TimelapseMeta(
            startedAt = startedAtMs,
            intervalSec = intervalSec,
            width = size.first,
            height = size.second,
            frameCount = frameCount,
            finished = finished,
        )
        runCatching {
            File(dir, "meta.json").writeText(encodeTimelapseMeta(meta))
        }
    }

    private fun readFreeStorageMb(): Long = runCatching {
        val stat = StatFs(filesDir.absolutePath)
        stat.availableBytes / (1024L * 1024L)
    }.getOrDefault(Long.MAX_VALUE)

    private fun readBatterySnapshot(): Triple<Float, Int, Boolean> {
        val intent = runCatching {
            registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return Triple(tempTenths / 10.0f, (level * 100) / scale, charging)
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            TIMELAPSE_CHANNEL_ID,
            getString(R.string.notification_channel_timelapse),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(reason: TimelapsePauseReason) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.notify(TIMELAPSE_NOTIFICATION_ID, buildStatusNotification(reason)) }
    }

    private fun buildStatusNotification(reason: TimelapsePauseReason): Notification {
        val contentText = when (reason) {
            TimelapsePauseReason.NONE -> {
                val endsAt = if (testEndsAtMs > 0L) {
                    testEndsAtMs
                } else {
                    AppContainer.sessionRepository.session.value.monitorEndsAt
                }.let { if (it > 0L) it else System.currentTimeMillis() + 30 * 60_000L }
                val is24Hour = DateFormat.is24HourFormat(this)
                getString(
                    R.string.timelapse_notif_recording,
                    formatTimelapseEndClock(endsAt, is24Hour = is24Hour),
                )
            }
            TimelapsePauseReason.HOT -> getString(R.string.timelapse_notif_paused_hot)
            TimelapsePauseReason.LOW_BATTERY -> getString(R.string.timelapse_notif_paused_battery)
            TimelapsePauseReason.LOW_STORAGE -> getString(R.string.timelapse_notif_paused_storage)
        }
        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN_STUDY_STAND, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            TIMELAPSE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, TIMELAPSE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingOpen)
            .build()
    }

    private fun postResumeNotification() {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN_STUDY_STAND, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            TIMELAPSE_RESUME_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, TIMELAPSE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.timelapse_notif_stopped_resume))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pendingOpen)
            .build()
        runCatching {
            NotificationManagerCompat.from(this).notify(TIMELAPSE_RESUME_NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        stopCleanly = true
        runCatching { cameraProvider?.unbindAll() }
        cameraProvider = null
        analysisExecutor?.shutdown()
        analysisExecutor = null
        // Keep finished = false until TimelapseEncodeService successfully builds the MP4.
        flushMeta(finished = false)
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        isRunning = false
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        fun startCapture(
            context: Context,
            sessionId: String,
            useFrontCamera: Boolean,
            testDurationSec: Int = 0,
        ) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, TimelapseService::class.java).apply {
                putExtra(EXTRA_START_CAPTURE, true)
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_USE_FRONT, useFrontCamera)
                putExtra(EXTRA_TEST_DURATION_SEC, testDurationSec)
            }
            ContextCompat.startForegroundService(appCtx, intent)
        }

        fun stopCapture(context: Context) {
            runCatching {
                context.applicationContext.stopService(Intent(context.applicationContext, TimelapseService::class.java))
            }
        }
    }
}
