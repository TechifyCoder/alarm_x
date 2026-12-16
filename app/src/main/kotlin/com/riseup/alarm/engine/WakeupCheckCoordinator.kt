package com.riseup.alarm.engine

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.riseup.alarm.MainActivity
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ActiveWakeupCheck(
    val startedAtMillis: Long,
    val challenge: WakeupCheckChallenge,
    val screenWidthDp: Float,
    val screenHeightDp: Float,
)

interface InactivityAlarmPort {
    fun scheduleInactivityCheck(triggerAtMillis: Long, alarmId: Long)
    fun cancelInactivityCheck()
    fun scheduleCheckTimeout(timeoutAtMillis: Long, alarmId: Long)
    fun cancelCheckTimeout()
}

class AndroidInactivityAlarmPort(
    context: Context,
) : InactivityAlarmPort {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun scheduleInactivityCheck(triggerAtMillis: Long, alarmId: Long) {
        cancelInactivityCheck()
        val pi = buildIntent(
            receiverClass = InactivityCheckReceiver::class.java,
            requestCode = INACTIVITY_CHECK_REQUEST_CODE,
            alarmId = alarmId,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ) ?: return
        scheduleExactOrFallback(triggerAtMillis, pi, "inactivity check")
    }

    override fun cancelInactivityCheck() {
        val pi = buildIntent(
            receiverClass = InactivityCheckReceiver::class.java,
            requestCode = INACTIVITY_CHECK_REQUEST_CODE,
            alarmId = 0L,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    override fun scheduleCheckTimeout(timeoutAtMillis: Long, alarmId: Long) {
        cancelCheckTimeout()
        val pi = buildIntent(
            receiverClass = WakeupCheckTimeoutReceiver::class.java,
            requestCode = WAKEUP_TIMEOUT_REQUEST_CODE,
            alarmId = alarmId,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ) ?: return
        scheduleExactOrFallback(timeoutAtMillis, pi, "wakeup check timeout")
    }

    override fun cancelCheckTimeout() {
        val pi = buildIntent(
            receiverClass = WakeupCheckTimeoutReceiver::class.java,
            requestCode = WAKEUP_TIMEOUT_REQUEST_CODE,
            alarmId = 0L,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    private fun scheduleExactOrFallback(triggerAt: Long, pi: PendingIntent, label: String) {
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
        try {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                AppLog.log("E", "WakeupCheck", ERROR_EXACT_ALARM_DENIED)
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
            AppLog.log("I", "WakeupCheck", "$label scheduled at=$triggerAt")
        } catch (_: SecurityException) {
            AppLog.log("E", "WakeupCheck", ERROR_EXACT_ALARM_DENIED)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
    }

    private fun buildIntent(
        receiverClass: Class<*>,
        requestCode: Int,
        alarmId: Long,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(appContext, receiverClass).apply {
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(appContext, requestCode, intent, flags)
    }
}

object WakeupCheckNotificationHelper {
    fun showFallbackNotification(context: Context) {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            WAKEUP_CHECK_CHANNEL_ID,
            appContext.getString(R.string.wakeup_check_notification_channel),
            NotificationManager.IMPORTANCE_HIGH,
        )
        manager.createNotificationChannel(channel)

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN_WAKEUP_CHECK, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            appContext,
            WAKEUP_CHECK_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(appContext, WAKEUP_CHECK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm_notification)
            .setContentTitle(appContext.getString(R.string.app_name))
            .setContentText(appContext.getString(R.string.wakeup_check_notification_title))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pi)
            .build()
        runCatching {
            NotificationManagerCompat.from(appContext).notify(WAKEUP_CHECK_NOTIFICATION_ID, notification)
        }
    }

    fun cancelFallbackNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).cancel(WAKEUP_CHECK_NOTIFICATION_ID)
        }
    }
}

class WakeupCheckCoordinator(
    private val sessionRepository: SessionRepository,
    private val monitorStateStore: MonitorStateStore,
    private val alarmPort: InactivityAlarmPort,
    private val isAccessibilityShieldEnabled: () -> Boolean,
    private val otherAccessibilityServicesProvider: () -> List<String>,
    private val isScreenInteractive: () -> Boolean,
    private val isCallActive: () -> Boolean,
    private val getLastInteractionAt: () -> Long,
    private val setLastInteractionAt: (Long) -> Unit,
    private val onTriggerRelapse: suspend () -> Boolean,
    private val onShowOverlay: (ActiveWakeupCheck, (Int) -> Unit) -> Boolean = { _, _ -> false },
    private val onDismissOverlay: () -> Unit = {},
    private val onPostFallbackNotification: () -> Unit = {},
    private val onCancelFallbackNotification: () -> Unit = {},
    private val screenSizeDpProvider: () -> Pair<Float, Float> = { 360f to 720f },
    private val challengeGenerator: (Float, Float) -> WakeupCheckChallenge = { w, h ->
        generateWakeupCheckChallenge(screenWidthDp = w, screenHeightDp = h)
    },
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", WAKEUP_TAG, msg) },
) {
    private val mutex = Mutex()

    private val _activeCheck = MutableStateFlow<ActiveWakeupCheck?>(null)
    val activeCheck: StateFlow<ActiveWakeupCheck?> = _activeCheck.asStateFlow()

    suspend fun onMonitorStarted(nowMillis: Long = clockMillis(), alarmId: Long) = mutex.withLock {
        setLastInteractionAt(nowMillis)
        val prefs = monitorStateStore.current()
        val limitMin = effectiveInactivityLimitMin(prefs.inactivityLimitMin, otherAccessibilityServicesProvider())
        val triggerAt = nowMillis + limitMin * 60_000L
        monitorStateStore.clearPendingCheck()
        monitorStateStore.setLastInactivityScheduleAtMillis(nowMillis)
        alarmPort.cancelCheckTimeout()
        alarmPort.scheduleInactivityCheck(triggerAt, alarmId)
    }

    suspend fun onServiceRestartEvaluate(nowMillis: Long = clockMillis()): Boolean {
        var shouldTriggerRelapse = false
        val result = mutex.withLock {
            val session = sessionRepository.refresh()
            if (session.state != SessionState.MONITORING) {
                dismissInternal()
                alarmPort.cancelInactivityCheck()
                return@withLock false
            }
            val prefs = monitorStateStore.current()
            if (prefs.pendingCheckStartedAtMillis > 0L) {
                if (isPendingCheckTimedOut(prefs.pendingCheckStartedAtMillis, nowMillis)) {
                    dismissInternal()
                    logInfo(LOG_CHECK_TIMEOUT)
                    shouldTriggerRelapse = true
                    return@withLock false
                }
                if (isScreenInteractive()) {
                    val (w, h) = screenSizeDpProvider()
                    val challenge = challengeGenerator(w, h)
                    val active = ActiveWakeupCheck(prefs.pendingCheckStartedAtMillis, challenge, w, h)
                    _activeCheck.value = active
                    alarmPort.scheduleCheckTimeout(
                        prefs.pendingCheckStartedAtMillis + WAKEUP_CHECK_TIMEOUT_MS,
                        session.alarmId,
                    )
                    presentActiveCheck(active)
                    return@withLock true
                }
            }
            if (isScreenInteractive()) {
                val last = getLastInteractionAt().takeIf { it > 0L } ?: nowMillis
                val limitMin = effectiveInactivityLimitMin(prefs.inactivityLimitMin, otherAccessibilityServicesProvider())
                val desired = maxOf(nowMillis + 1_000L, last + limitMin * 60_000L)
                val triggerAt = computeCoalescedInactivityTrigger(desired, nowMillis, prefs.lastInactivityScheduleAtMillis)
                monitorStateStore.setLastInactivityScheduleAtMillis(nowMillis)
                alarmPort.scheduleInactivityCheck(triggerAt, session.alarmId)
            }
            true
        }
        if (shouldTriggerRelapse) {
            onTriggerRelapse()
        }
        return result
    }

    suspend fun onInactivityTimerFired(nowMillis: Long = clockMillis()): Boolean {
        var shouldTriggerRelapse = false
        val shown = mutex.withLock {
            val session = sessionRepository.refresh()
            if (session.state != SessionState.MONITORING) {
                dismissInternal()
                alarmPort.cancelInactivityCheck()
                return@withLock false
            }
            if (!isScreenInteractive()) {
                return@withLock false
            }
            val prefs = monitorStateStore.current()
            if (prefs.pendingCheckStartedAtMillis > 0L) {
                if (isPendingCheckTimedOut(prefs.pendingCheckStartedAtMillis, nowMillis)) {
                    dismissInternal()
                    logInfo(LOG_CHECK_TIMEOUT)
                    shouldTriggerRelapse = true
                }
                return@withLock false
            }
            if (isCallActive()) {
                val postponed = nowMillis + WAKEUP_CHECK_CALL_POSTPONE_MS
                monitorStateStore.setLastInactivityScheduleAtMillis(nowMillis)
                alarmPort.scheduleInactivityCheck(postponed, session.alarmId)
                logInfo(LOG_CHECK_POSTPONED_CALL)
                return@withLock false
            }

            val shieldOn = isAccessibilityShieldEnabled()
            if (shieldOn) {
                val last = getLastInteractionAt()
                val limitMin = effectiveInactivityLimitMin(prefs.inactivityLimitMin, otherAccessibilityServicesProvider())
                val limitMs = limitMin * 60_000L
                if (last > 0L && (nowMillis - last) < limitMs) {
                    val desired = last + limitMs
                    val nextTrigger = computeCoalescedInactivityTrigger(
                        desiredTriggerMillis = desired,
                        nowMillis = nowMillis,
                        lastScheduledAtMillis = prefs.lastInactivityScheduleAtMillis,
                    )
                    monitorStateStore.setLastInactivityScheduleAtMillis(nowMillis)
                    alarmPort.scheduleInactivityCheck(nextTrigger, session.alarmId)
                    return@withLock false
                }
            }

            val (w, h) = screenSizeDpProvider()
            val challenge = challengeGenerator(w, h)
            val active = ActiveWakeupCheck(
                startedAtMillis = nowMillis,
                challenge = challenge,
                screenWidthDp = w,
                screenHeightDp = h,
            )
            monitorStateStore.setPendingCheck(nowMillis, challenge.targetNumber)
            _activeCheck.value = active
            alarmPort.scheduleCheckTimeout(nowMillis + WAKEUP_CHECK_TIMEOUT_MS, session.alarmId)
            presentActiveCheck(active)
            true
        }
        if (shouldTriggerRelapse) {
            onTriggerRelapse()
        }
        return shown
    }

    suspend fun onAnswerTapped(
        tappedNumber: Int,
        nowMillis: Long = clockMillis(),
    ): Boolean = mutex.withLock {
        val current = _activeCheck.value ?: return@withLock false
        val session = sessionRepository.refresh()
        if (session.state != SessionState.MONITORING) {
            dismissInternal()
            return@withLock false
        }
        if (tappedNumber == current.challenge.targetNumber) {
            dismissInternal()
            setLastInteractionAt(nowMillis)
            logInfo(LOG_CHECK_PASSED)
            val prefs = monitorStateStore.current()
            val limitMin = effectiveInactivityLimitMin(prefs.inactivityLimitMin, otherAccessibilityServicesProvider())
            monitorStateStore.setLastInactivityScheduleAtMillis(nowMillis)
            alarmPort.scheduleInactivityCheck(nowMillis + limitMin * 60_000L, session.alarmId)
            return@withLock true
        }
        // Wrong tap: regenerate numbers and random positions while preserving original startedAtMillis.
        val nextChallenge = challengeGenerator(current.screenWidthDp, current.screenHeightDp)
        val updated = current.copy(challenge = nextChallenge)
        monitorStateStore.setPendingCheck(current.startedAtMillis, nextChallenge.targetNumber)
        _activeCheck.value = updated
        presentActiveCheck(updated)
        false
    }

    suspend fun onCheckTimeoutFired(nowMillis: Long = clockMillis()): Boolean {
        val shouldTriggerRelapse = mutex.withLock {
            val session = sessionRepository.refresh()
            if (session.state != SessionState.MONITORING) {
                dismissInternal()
                return@withLock false
            }
            val prefs = monitorStateStore.current()
            if (prefs.pendingCheckStartedAtMillis <= 0L) {
                dismissInternal()
                return@withLock false
            }
            if (!isScreenInteractive()) {
                // Defer relapse to the screen-off rule.
                dismissInternal()
                return@withLock false
            }
            if (isCallActive()) {
                dismissInternal()
                alarmPort.scheduleInactivityCheck(nowMillis + WAKEUP_CHECK_CALL_POSTPONE_MS, session.alarmId)
                logInfo(LOG_CHECK_POSTPONED_CALL)
                return@withLock false
            }
            dismissInternal()
            logInfo(LOG_CHECK_TIMEOUT)
            true
        }
        if (shouldTriggerRelapse) {
            onTriggerRelapse()
        }
        return shouldTriggerRelapse
    }

    suspend fun onScreenOffDuringMonitor() = mutex.withLock {
        dismissInternal()
        alarmPort.cancelInactivityCheck()
    }

    suspend fun onRelapseOrMonitorEnd() = mutex.withLock {
        dismissInternal()
        alarmPort.cancelInactivityCheck()
    }

    private fun presentActiveCheck(active: ActiveWakeupCheck) {
        if (isAccessibilityShieldEnabled()) {
            val shown = onShowOverlay(active) { tapped ->
                // Callback forwarded asynchronously from overlay view.
                overlayTapListener?.invoke(tapped)
            }
            if (!shown) {
                onPostFallbackNotification()
            }
        } else {
            onPostFallbackNotification()
        }
    }

    var overlayTapListener: ((Int) -> Unit)? = null

    private suspend fun dismissInternal() {
        alarmPort.cancelCheckTimeout()
        monitorStateStore.clearPendingCheck()
        _activeCheck.value = null
        onDismissOverlay()
        onCancelFallbackNotification()
    }

    companion object {
        private const val WAKEUP_TAG = "WakeupCheck"
    }
}
