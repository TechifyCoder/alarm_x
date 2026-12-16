package com.riseup.alarm.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.riseup.alarm.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MonitorEndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val expectedEndsAt = intent.getLongExtra(EXTRA_MONITOR_ENDS_AT, 0L).takeIf { it > 0L }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                AppContainer.monitorCoordinator.onMonitorEndFired(expectedEndsAt = expectedEndsAt)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
