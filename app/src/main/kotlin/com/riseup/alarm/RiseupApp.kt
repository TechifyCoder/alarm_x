package com.riseup.alarm

import android.app.Application
import com.riseup.alarm.engine.AlarmWatchdogScheduler
import com.riseup.alarm.timelapse.TimelapseEncodeService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RiseupApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContainer.init(this)
        AppContainer.scheduler.scheduleAll()
        AlarmWatchdogScheduler.schedulePeriodic(this)
        AlarmWatchdogScheduler.enqueueOneTime(this)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            TimelapseEncodeService.cleanupOrphanedPendingRows(this@RiseupApp)
            AppContainer.recoveryCoordinator.recoverFromPersistedSession()
        }
    }
}
