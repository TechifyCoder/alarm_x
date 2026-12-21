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

private const val WAKE_WAIT_RECEIVER_TAG = "WakeWaitReceiver"

class WakeWaitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val expectedEndsAt = intent.getLongExtra(EXTRA_WAKE_WAIT_ENDS_AT, 0L).takeIf { it > 0L }
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val handled = AppContainer.wakeUpCheckFlowCoordinator.onWakeWaitEnded(expectedEndsAt)
                if (!handled) {
                    AppLog.log("I", WAKE_WAIT_RECEIVER_TAG, "wake wait delivery ignored")
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
