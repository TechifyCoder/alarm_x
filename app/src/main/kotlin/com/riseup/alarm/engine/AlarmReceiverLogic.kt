package com.riseup.alarm.engine

import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.session.ERROR_SESSION_ACTIVE
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository

const val TEST_ALARM_ID = -1L
const val ERROR_DUPLICATE_FIRE = "E_DUPLICATE_FIRE"
const val ERROR_ALARM_MISSING = "E_ALARM_MISSING"

sealed interface FireOutcome {
    data object Fired : FireOutcome
    data object TestFired : FireOutcome
    data object DuplicateIgnored : FireOutcome
    data object AlarmMissing : FireOutcome
}

suspend fun handleAlarmFired(
    alarmId: Long,
    scheduledAt: Long,
    nowMillis: Long,
    metaStore: AlarmMetaStore,
    alarmRepository: AlarmRepository,
    sessionRepository: SessionRepository,
    scheduler: AlarmSchedulerPort,
    postNotification: () -> Unit,
    logInfo: (String) -> Unit,
    logError: (String) -> Unit,
): FireOutcome {
    val allowed = metaStore.checkAndMarkFired(alarmId, nowMillis)
    if (!allowed) {
        logError(ERROR_DUPLICATE_FIRE)
        return FireOutcome.DuplicateIgnored
    }

    if (alarmId == TEST_ALARM_ID) {
        logInfo("test alarm fired scheduledAt=$scheduledAt")
        postNotification()
        return FireOutcome.TestFired
    }

    val alarm = alarmRepository.getById(alarmId)
    if (alarm == null) {
        logError(ERROR_ALARM_MISSING)
        return FireOutcome.AlarmMissing
    }

    val reduction = sessionRepository.apply(SessionEvent.Fire(alarmId = alarmId, now = nowMillis))
    if (reduction is SessionReduction.Rejected && reduction.code == ERROR_SESSION_ACTIVE) {
        logError(ERROR_SESSION_ACTIVE)
    }

    if (alarm.repeatDaysMask != 0) {
        scheduler.schedule(alarmId)
    } else {
        alarmRepository.setEnabledSystem(alarmId, false)
        scheduler.cancel(alarmId)
    }

    postNotification()
    logInfo("alarm fired id=$alarmId scheduledAt=$scheduledAt")
    return FireOutcome.Fired
}
