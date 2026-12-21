package com.riseup.alarm.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.riseup.alarm.AppContainer
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.SessionEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val AUTO_DISMISS_TAG = "AutoDismiss"

object AutoDismissScheduler {
    fun schedule(context: Context, triggerAtMillis: Long, ringStartedAtMillis: Long) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancel(appContext)
        val pending = buildPendingIntent(appContext, ringStartedAtMillis)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            }
            AppLog.log("I", AUTO_DISMISS_TAG, "auto dismiss scheduled triggerAt=$triggerAtMillis ringAt=$ringStartedAtMillis")
        } catch (err: SecurityException) {
            AppLog.log("W", AUTO_DISMISS_TAG, "auto dismiss fallback ${err.javaClass.simpleName}")
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            }
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val existing = PendingIntent.getBroadcast(
            appContext,
            AUTO_DISMISS_REQUEST_CODE,
            Intent(appContext, AutoDismissReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    private fun buildPendingIntent(context: Context, ringStartedAtMillis: Long): PendingIntent {
        val intent = Intent(context, AutoDismissReceiver::class.java).apply {
            putExtra(EXTRA_AUTO_DISMISS_RING_AT, ringStartedAtMillis)
        }
        return PendingIntent.getBroadcast(
            context,
            AUTO_DISMISS_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

class AutoDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val expectedRingAt = intent.getLongExtra(EXTRA_AUTO_DISMISS_RING_AT, 0L)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val session = AppContainer.sessionRepository.refresh()
                val actualRingAt = resolveRingStartMillis(session)
                if (!shouldHandleAutoDismissFire(session.state)) {
                    AppLog.log("I", AUTO_DISMISS_TAG, "auto dismiss ignored state=${session.state}")
                    return@launch
                }
                if (expectedRingAt > 0L && actualRingAt != expectedRingAt) {
                    AppLog.log("I", AUTO_DISMISS_TAG, "auto dismiss stale expected=$expectedRingAt actual=$actualRingAt")
                    return@launch
                }
                val now = System.currentTimeMillis()
                AppContainer.sessionRepository.apply(SessionEvent.AutoDismiss(now))
                AppLog.log("E", AUTO_DISMISS_TAG, ERROR_AUTO_DISMISS)
                AlarmNotificationHelper.showAutoDismissNotification(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
