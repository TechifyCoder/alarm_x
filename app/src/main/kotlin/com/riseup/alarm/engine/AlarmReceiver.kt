package com.riseup.alarm.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.riseup.alarm.AppContainer
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.ERROR_SESSION_ACTIVE
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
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
                val nowMillis = System.currentTimeMillis()
                val isSelfTest = alarmId == SELF_TEST_ALARM_ID || intent.getBooleanExtra(EXTRA_TEST, false)
                if (isSelfTest) {
                    val allowed = AppContainer.alarmMetaStore.checkAndMarkFired(alarmId, nowMillis)
                    if (!allowed) {
                        AppLog.log("E", RECEIVER_TAG, ERROR_DUPLICATE_FIRE)
                        return@launch
                    }
                    if (scheduledAt > 0L) {
                        val result = evaluateSelfTestResult(expectedMillis = scheduledAt, actualMillis = nowMillis)
                        AppContainer.reliabilityStore.recordSelfTestResult(
                            passed = result.passed,
                            deltaMs = result.deltaMillis,
                            recordedAtMs = result.recordedAtMillis,
                        )
                        val verdict = if (result.passed) "PASSED" else "FAILED"
                        val level = if (result.passed) "I" else "E"
                        AppLog.log(level, RECEIVER_TAG, "self-test $verdict deltaMs=${result.deltaMillis}")
                    }
                    val reduction = AppContainer.sessionRepository.apply(
                        SessionEvent.Fire(alarmId = alarmId, now = nowMillis),
                    )
                    val sessionActive = reduction is SessionReduction.Rejected &&
                        reduction.code == ERROR_SESSION_ACTIVE
                    if (sessionActive) {
                        AppLog.log("E", RECEIVER_TAG, ERROR_SESSION_ACTIVE)
                    }
                    if (shouldStartRingingService(sessionActive, AlarmRingingService.isRunning)) {
                        AppContainer.snoozeCoordinator.cancelSnoozeArtifacts()
                        AlarmRingingService.start(appContext, alarmId)
                    }
                    return@launch
                }

                if (alarmId == TEST_ALARM_ID) {
                    val allowed = AppContainer.alarmMetaStore.checkAndMarkFired(alarmId, nowMillis)
                    if (!allowed) {
                        AppLog.log("E", RECEIVER_TAG, ERROR_DUPLICATE_FIRE)
                        return@launch
                    }
                    val reduction = AppContainer.sessionRepository.apply(
                        SessionEvent.Fire(alarmId = TEST_ALARM_ID, now = nowMillis),
                    )
                    val sessionActive = reduction is SessionReduction.Rejected &&
                        reduction.code == ERROR_SESSION_ACTIVE
                    if (sessionActive) {
                        AppLog.log("E", RECEIVER_TAG, ERROR_SESSION_ACTIVE)
                    }
                    if (shouldStartRingingService(sessionActive, AlarmRingingService.isRunning)) {
                        AppContainer.snoozeCoordinator.cancelSnoozeArtifacts()
                        AlarmRingingService.start(appContext, TEST_ALARM_ID)
                        AppLog.log("I", RECEIVER_TAG, "test alarm ringing started scheduledAt=$scheduledAt")
                    }
                    return@launch
                }

                var sessionActive = false
                val outcome = handleAlarmFired(
                    alarmId = alarmId,
                    scheduledAt = scheduledAt,
                    nowMillis = nowMillis,
                    metaStore = AppContainer.alarmMetaStore,
                    alarmRepository = AppContainer.alarmRepository,
                    sessionRepository = AppContainer.sessionRepository,
                    scheduler = AppContainer.scheduler,
                    postNotification = {
                        // Replaced by AlarmRingingService foreground notification.
                    },
                    logInfo = { msg -> AppLog.log("I", RECEIVER_TAG, msg) },
                    logError = { code ->
                        if (code == ERROR_SESSION_ACTIVE) {
                            sessionActive = true
                        }
                        AppLog.log("E", RECEIVER_TAG, code)
                    },
                )
                if (outcome == FireOutcome.Fired &&
                    shouldStartRingingService(sessionActive, AlarmRingingService.isRunning)
                ) {
                    AppContainer.snoozeCoordinator.cancelSnoozeArtifacts()
                    AlarmRingingService.start(appContext, alarmId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
