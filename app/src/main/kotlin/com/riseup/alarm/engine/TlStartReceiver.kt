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

private const val TL_START_RECEIVER_TAG = "TlStartReceiver"

class TlStartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val expectedDeadline = intent.getLongExtra(EXTRA_TL_START_DEADLINE, 0L).takeIf { it > 0L }
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val handled = AppContainer.timelapseStartCoordinator.onTlStartDeadlineExpired(
                    expectedDeadline = expectedDeadline,
                )
                if (!handled) {
                    AppLog.log("I", TL_START_RECEIVER_TAG, "tl start deadline delivery ignored")
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
