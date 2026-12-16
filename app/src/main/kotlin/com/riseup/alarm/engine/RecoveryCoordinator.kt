package com.riseup.alarm.engine

import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState

sealed interface BootRecoveryAction {
    data object NoOp : BootRecoveryAction
    data object ResumeRinging : BootRecoveryAction
    data object ResumePrep : BootRecoveryAction
    data object FinishOrMonitor : BootRecoveryAction
    data object InterruptAndRelapse : BootRecoveryAction
    data object Complete : BootRecoveryAction
}

fun decideBootRecovery(
    session: AlarmSession?,
    nowMillis: Long,
): BootRecoveryAction {
    if (session == null) return BootRecoveryAction.NoOp
    return when (session.state) {
        SessionState.IDLE,
        SessionState.COMPLETED,
        SessionState.INTERRUPTED,
        SessionState.MISSIONS_DONE,
        -> BootRecoveryAction.NoOp

        SessionState.RINGING,
        SessionState.MISSION,
        -> BootRecoveryAction.ResumeRinging

        SessionState.PREP -> if (nowMillis < session.prepEndsAt) {
            BootRecoveryAction.ResumePrep
        } else {
            BootRecoveryAction.FinishOrMonitor
        }

        SessionState.MONITORING -> if (nowMillis < session.monitorEndsAt) {
            BootRecoveryAction.InterruptAndRelapse
        } else {
            BootRecoveryAction.Complete
        }
    }
}

fun shouldResumeRingingService(
    action: BootRecoveryAction,
    serviceAlreadyRunning: Boolean,
): Boolean = action == BootRecoveryAction.ResumeRinging && !serviceAlreadyRunning

class RecoveryCoordinator(
    private val sessionRepository: SessionRepository,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val isServiceRunning: () -> Boolean = { AlarmRingingService.isRunning },
    private val startRingingService: (Long) -> Unit,
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", RECOVERY_TAG, msg) },
) {
    suspend fun recoverFromPersistedSession(): BootRecoveryAction {
        val session = sessionRepository.refresh()
        return recoverForSession(session)
    }

    fun recoverForSession(session: AlarmSession?): BootRecoveryAction {
        val action = decideBootRecovery(session, clockMillis())
        when (action) {
            BootRecoveryAction.NoOp -> Unit
            BootRecoveryAction.ResumeRinging -> {
                if (shouldResumeRingingService(action, isServiceRunning()) && session != null) {
                    logInfo("resuming ringing service alarmId=${session.alarmId}")
                    startRingingService(session.alarmId)
                }
            }
            BootRecoveryAction.ResumePrep,
            BootRecoveryAction.FinishOrMonitor,
            BootRecoveryAction.InterruptAndRelapse,
            BootRecoveryAction.Complete,
            -> {
                logInfo("TODO executor action=${action::class.simpleName}")
            }
        }
        return action
    }

    companion object {
        private const val RECOVERY_TAG = "Recovery"
    }
}
