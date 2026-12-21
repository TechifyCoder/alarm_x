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

private const val SNOOZE_RECEIVER_TAG = "SnoozeReceiver"

class SnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val nowMillis = System.currentTimeMillis()
                val fired = AppContainer.snoozeCoordinator.endSnoozeIfDue(nowMillis)
                if (!fired) {
                    AppLog.log("I", SNOOZE_RECEIVER_TAG, "snooze delivery ignored")
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
