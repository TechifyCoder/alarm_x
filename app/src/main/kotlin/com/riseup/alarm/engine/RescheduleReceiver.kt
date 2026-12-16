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

private const val RESCHEDULE_TAG = "RescheduleReceiver"

private val SUPPORTED_ACTIONS = setOf(
    Intent.ACTION_BOOT_COMPLETED,
    Intent.ACTION_MY_PACKAGE_REPLACED,
    Intent.ACTION_TIME_CHANGED,
    Intent.ACTION_TIMEZONE_CHANGED,
)

private val RECOVERY_ACTIONS = setOf(
    Intent.ACTION_BOOT_COMPLETED,
    Intent.ACTION_MY_PACKAGE_REPLACED,
)

class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val appContext = context.applicationContext
        AppContainer.init(appContext)
        AppLog.log("I", RESCHEDULE_TAG, "reschedule trigger action=$action")

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                AppContainer.realAlarmScheduler.scheduleAllAndAwait()
                AlarmWatchdogScheduler.schedulePeriodic(appContext)
                if (action == Intent.ACTION_TIME_CHANGED) {
                    AppContainer.prepTransitionCoordinator.handleWallClockChange()
                }
                if (action in RECOVERY_ACTIONS) {
                    AppContainer.recoveryCoordinator.recoverFromPersistedSession()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
