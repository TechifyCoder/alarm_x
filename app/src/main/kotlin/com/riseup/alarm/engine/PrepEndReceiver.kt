package com.riseup.alarm.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.riseup.alarm.AppContainer
import com.riseup.alarm.MainActivity
import com.riseup.alarm.diag.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val PREP_RECEIVER_TAG = "PrepEndReceiver"

class PrepEndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val expectedEndsAt = intent.getLongExtra(EXTRA_PREP_ENDS_AT, 0L).takeIf { it > 0L }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val transitioned = AppContainer.prepTransitionCoordinator.completePrep(
                    playChimeAndWake = true,
                    expectedPrepEndsAt = expectedEndsAt,
                )
                if (transitioned) {
                    AppLog.log("I", PREP_RECEIVER_TAG, "prep ended transition applied")
                    val launchIntent = Intent(appContext, MainActivity::class.java).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP,
                        )
                    }
                    runCatching { appContext.startActivity(launchIntent) }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
