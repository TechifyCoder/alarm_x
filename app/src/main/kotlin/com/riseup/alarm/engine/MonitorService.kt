package com.riseup.alarm.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.riseup.alarm.AppContainer
import com.riseup.alarm.MainActivity
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.MonitorMode
import com.riseup.alarm.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val MONITOR_SERVICE_TAG = "MonitorService"
private const val NOTIFICATION_UPDATE_MS = 60_000L
private const val STAND_CAPTURE_POLL_MS = 5_000L

class MonitorService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var tickerJob: Job? = null
    private var screenReceiverRegistered = false
    private var stopRequested = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action ?: return
            serviceScope.launch(Dispatchers.IO) {
                when (action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        AppContainer.wakeupCheckCoordinator.onScreenOffDuringMonitor()
                        AppContainer.monitorCoordinator.onScreenOff()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        AppContainer.monitorCoordinator.onScreenOn()
                        AppContainer.wakeupCheckCoordinator.onServiceRestartEvaluate()
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppContainer.init(applicationContext)
        ensureMonitorChannel()
        registerScreenReceiver()
        AppLog.log("I", MONITOR_SERVICE_TAG, "monitor service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopRequested = false
        val sessionNow = AppContainer.sessionRepository.session.value
        val minsLeft = formatMonitorMinutesLeft(sessionNow.monitorEndsAt - System.currentTimeMillis())
        val notification = buildMonitorNotification(minsLeft)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

        val startedOk = runCatching {
            ServiceCompat.startForeground(this, MONITOR_NOTIFICATION_ID, notification, fgsType)
        }.onFailure { err ->
            AppLog.log("E", MONITOR_SERVICE_TAG, "E_MONITOR_FGS ${err.javaClass.simpleName}")
        }.isSuccess

        if (!startedOk) {
            stopSafely()
            return START_NOT_STICKY
        }

        isRunning = true
        registerScreenReceiver()

        serviceScope.launch(Dispatchers.IO) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            val interactive = pm?.isInteractive ?: true
            val shouldContinue = AppContainer.monitorCoordinator.onServiceStartEvaluate(interactive)
            if (!shouldContinue) {
                serviceScope.launch { stopSafely() }
                return@launch
            }
            AppContainer.wakeupCheckCoordinator.onServiceRestartEvaluate()
            val refreshed = AppContainer.sessionRepository.session.value
            updateNotification(formatMonitorMinutesLeft(refreshed.monitorEndsAt - System.currentTimeMillis()))
        }

        if (observerJob == null) {
            observerJob = serviceScope.launch {
                AppContainer.sessionRepository.session.collect { session ->
                    if (session.state != SessionState.MONITORING) {
                        stopSafely()
                    }
                }
            }
        }

        if (tickerJob == null) {
            tickerJob = serviceScope.launch {
                var lastNotifiedAtMs = System.currentTimeMillis()
                while (isActive && !stopRequested) {
                    val current = AppContainer.sessionRepository.session.value
                    val tickDelayMs = if (current.monitorMode == MonitorMode.STAND) {
                        STAND_CAPTURE_POLL_MS
                    } else {
                        NOTIFICATION_UPDATE_MS
                    }
                    delay(tickDelayMs)
                    val s = AppContainer.sessionRepository.session.value
                    if (s.state != SessionState.MONITORING) {
                        stopSafely()
                        break
                    }
                    val now = System.currentTimeMillis()
                    if (shouldAutoEndAt(s.monitorEndsAt, now)) {
                        AppContainer.monitorCoordinator.onMonitorEndFired(s.monitorEndsAt)
                        break
                    }
                    if (s.monitorMode == MonitorMode.STAND) {
                        val relapsed = AppContainer.monitorCoordinator.evaluateCaptureLost(now)
                        if (relapsed) break
                    }
                    if (now - lastNotifiedAtMs >= NOTIFICATION_UPDATE_MS) {
                        lastNotifiedAtMs = now
                        updateNotification(formatMonitorMinutesLeft(s.monitorEndsAt - now))
                    }
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        unregisterScreenReceiver()
        tickerJob?.cancel()
        tickerJob = null
        observerJob?.cancel()
        observerJob = null
        serviceScope.cancel()
        isRunning = false
        AppLog.log("I", MONITOR_SERVICE_TAG, "monitor service destroyed")
        super.onDestroy()
    }

    private fun stopSafely() {
        if (stopRequested) return
        stopRequested = true
        unregisterScreenReceiver()
        tickerJob?.cancel()
        tickerJob = null
        observerJob?.cancel()
        observerJob = null
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isRunning = false
        stopSelf()
        AppLog.log("I", MONITOR_SERVICE_TAG, "monitor service stopped")
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenReceiverRegistered = true
        }.onFailure { err ->
            AppLog.log("W", MONITOR_SERVICE_TAG, "screen receiver failed ${err.javaClass.simpleName}")
        }
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { unregisterReceiver(screenReceiver) }
        screenReceiverRegistered = false
    }

    private fun ensureMonitorChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            MONITOR_CHANNEL_ID,
            getString(R.string.notification_channel_monitor),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(minutesLeft: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(MONITOR_NOTIFICATION_ID, buildMonitorNotification(minutesLeft))
        }
    }

    private fun buildMonitorNotification(minutesLeft: Int): Notification {
        val contentIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingContent = PendingIntent.getActivity(
            this,
            MONITOR_NOTIFICATION_ID,
            contentIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, MONITOR_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.monitor_status_title))
            .setContentText(getString(R.string.notification_monitor_text, minutesLeft.coerceAtLeast(0)))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingContent)
            .build()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, MonitorService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }.onFailure { err ->
                AppLog.log("E", MONITOR_SERVICE_TAG, "E_MONITOR_START ${err.javaClass.simpleName}")
            }
        }
    }
}
