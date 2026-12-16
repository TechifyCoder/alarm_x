package com.riseup.alarm.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.riseup.alarm.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WakeupCheckTimeoutReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                AppContainer.wakeupCheckCoordinator.onCheckTimeoutFired()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
