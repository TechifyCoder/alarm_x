package com.riseup.alarm.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.riseup.alarm.AppContainer
import com.riseup.alarm.diag.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val TIMEOUT_TAG = "MissionTimeout"
const val ERROR_MISSION_TIMEOUT_ALARM = "E_MISSION_TIMEOUT_ALARM_FAILED"

object MissionTimeoutScheduler {
    fun schedule(context: Context, deadlineMs: Long): Boolean {
        if (deadlineMs <= 0L) return false
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancel(appContext)
        val pending = buildPendingIntent(appContext, deadlineMs)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                AppLog.log("W", TIMEOUT_TAG, ERROR_MISSION_TIMEOUT_ALARM)
                false
            } else {
                // Schedule 1 ms past deadlineMs because now <= deadlineMs is still inside the pause window.
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadlineMs + 1L, pending)
                true
            }
        } catch (err: SecurityException) {
            AppLog.log("W", TIMEOUT_TAG, "$ERROR_MISSION_TIMEOUT_ALARM ${err.javaClass.simpleName}")
            false
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val existing = PendingIntent.getBroadcast(
            appContext,
            MISSION_TIMEOUT_REQUEST_CODE,
            Intent(appContext, MissionTimeoutReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    private fun buildPendingIntent(context: Context, deadlineMs: Long): PendingIntent {
        val intent = Intent(context, MissionTimeoutReceiver::class.java).apply {
            putExtra(EXTRA_MISSION_TIMEOUT_DEADLINE, deadlineMs)
        }
        return PendingIntent.getBroadcast(
            context,
            MISSION_TIMEOUT_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

class MissionTimeoutReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                AlarmRingingService.handleBackupMissionTimeout(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
