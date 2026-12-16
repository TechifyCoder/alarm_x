package com.riseup.alarm.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.riseup.alarm.AppContainer
import com.riseup.alarm.diag.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val RECEIVER_TAG = "AlarmReceiver"

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
        val scheduledAt = intent.getLongExtra(EXTRA_SCHEDULED_AT, 0L)
        if (alarmId == 0L) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handleAlarmFired(
                    alarmId = alarmId,
                    scheduledAt = scheduledAt,
                    nowMillis = System.currentTimeMillis(),
                    metaStore = AppContainer.alarmMetaStore,
                    alarmRepository = AppContainer.alarmRepository,
                    sessionRepository = AppContainer.sessionRepository,
                    scheduler = AppContainer.scheduler,
                    postNotification = {
                        AlarmNotificationHelper.showTemporaryAlarmNotification(appContext, alarmId)
                    },
                    logInfo = { msg -> AppLog.log("I", RECEIVER_TAG, msg) },
                    logError = { code -> AppLog.log("E", RECEIVER_TAG, code) },
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
