package com.riseup.alarm.engine

import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

sealed interface BootRecoveryAction {
    data object NoOp : BootRecoveryAction
    data object ResumeRinging : BootRecoveryAction
    data object ResumeSnooze : BootRecoveryAction
    data object SnoozeEndAndRing : BootRecoveryAction
    data object ResumeWakeWait : BootRecoveryAction
    data object WakeWaitEndAndPrompt : BootRecoveryAction
    data object ResumeWakeCheck : BootRecoveryAction
    data object WakeCheckFailAndRing : BootRecoveryAction
    data object ResumeTlStart : BootRecoveryAction
    data object TlStartMissedAndRing : BootRecoveryAction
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

        SessionState.SNOOZED -> if (nowMillis < session.snoozeUntil) {
            BootRecoveryAction.ResumeSnooze
        } else {
            BootRecoveryAction.SnoozeEndAndRing
        }

        SessionState.WAKE_WAIT -> if (nowMillis < session.wakeWaitEndsAt) {
            BootRecoveryAction.ResumeWakeWait
        } else {
            BootRecoveryAction.WakeWaitEndAndPrompt
        }

        SessionState.WAKE_CHECK -> if (nowMillis < session.wakeCheckDeadline) {
            BootRecoveryAction.ResumeWakeCheck
        } else {
            BootRecoveryAction.WakeCheckFailAndRing
        }

        SessionState.TL_START -> if (nowMillis < session.tlStartDeadline) {
            BootRecoveryAction.ResumeTlStart
        } else {
            BootRecoveryAction.TlStartMissedAndRing
        }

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
    private val onResumeSnooze: ((AlarmSession) -> Unit)? = null,
    private val onSnoozeEndAndRing: (suspend (AlarmSession) -> Unit)? = null,
    private val onResumeWakeWait: ((AlarmSession) -> Unit)? = null,
    private val onWakeWaitEndAndPrompt: (suspend (AlarmSession) -> Unit)? = null,
    private val onResumeWakeCheck: ((AlarmSession) -> Unit)? = null,
    private val onWakeCheckFailAndRing: (suspend (AlarmSession) -> Unit)? = null,
    private val onResumeTlStart: ((AlarmSession) -> Unit)? = null,
    private val onTlStartMissedAndRing: (suspend (AlarmSession) -> Unit)? = null,
    private val onResumePrep: (suspend (AlarmSession) -> Unit)? = null,
    private val onFinishOrMonitor: (suspend (AlarmSession) -> Unit)? = null,
    private val onInterruptAndRelapse: (suspend (AlarmSession) -> Unit)? = null,
    private val onCompleteMonitor: (suspend () -> Unit)? = null,
    private val recoveryScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    @Volatile
    private var lastRingingStartAttemptMs: Long = 0L

    suspend fun recoverFromPersistedSession(): BootRecoveryAction {
        val session = sessionRepository.refresh()
        val action = decideBootRecovery(session, clockMillis())
        when (action) {
            BootRecoveryAction.NoOp -> {
                lastRingingStartAttemptMs = 0L
            }
            BootRecoveryAction.ResumeRinging -> {
                if (shouldStartRingingNow()) {
                    logInfo("resuming ringing service alarmId=${session.alarmId}")
                    startRingingService(session.alarmId)
                }
            }
            BootRecoveryAction.ResumeSnooze -> {
                onResumeSnooze?.invoke(session)
            }
            BootRecoveryAction.SnoozeEndAndRing -> {
                val handler = onSnoozeEndAndRing
                if (handler != null) {
                    handler(session)
                } else {
                    logInfo("TODO executor action=SnoozeEndAndRing")
                }
            }
            BootRecoveryAction.ResumeWakeWait -> {
                onResumeWakeWait?.invoke(session)
            }
            BootRecoveryAction.WakeWaitEndAndPrompt -> {
                val handler = onWakeWaitEndAndPrompt
                if (handler != null) {
                    handler(session)
                } else {
                    logInfo("TODO executor action=WakeWaitEndAndPrompt")
                }
            }
            BootRecoveryAction.ResumeWakeCheck -> {
                onResumeWakeCheck?.invoke(session)
            }
            BootRecoveryAction.WakeCheckFailAndRing -> {
                val handler = onWakeCheckFailAndRing
                if (handler != null) {
                    handler(session)
                } else {
                    logInfo("TODO executor action=WakeCheckFailAndRing")
                }
            }
            BootRecoveryAction.ResumeTlStart -> {
                onResumeTlStart?.invoke(session)
            }
            BootRecoveryAction.TlStartMissedAndRing -> {
                val handler = onTlStartMissedAndRing
                if (handler != null) {
                    handler(session)
                } else {
                    logInfo("TODO executor action=TlStartMissedAndRing")
                }
            }
            BootRecoveryAction.ResumePrep -> {
                val handler = onResumePrep
                if (handler != null) {
                    handler(session)
                } else {
                    logInfo("TODO executor action=ResumePrep")
                }
            }
            BootRecoveryAction.FinishOrMonitor -> {
                val handler = onFinishOrMonitor
                if (handler != null) {
                    handler(session)
                } else {
                    logInfo("TODO executor action=FinishOrMonitor")
                }
            }
            BootRecoveryAction.InterruptAndRelapse -> {
                val handler = onInterruptAndRelapse
                if (handler != null) {
                    handler(session)
                } else {
                    logInfo("TODO executor action=InterruptAndRelapse")
                }
            }
            BootRecoveryAction.Complete -> {
                val handler = onCompleteMonitor
                if (handler != null) {
                    handler()
                } else {
                    logInfo("TODO executor action=Complete")
                }
            }
        }
        return action
    }

    fun recoverForSession(session: AlarmSession?): BootRecoveryAction {
        val action = decideBootRecovery(session, clockMillis())
        when (action) {
            BootRecoveryAction.NoOp -> {
                lastRingingStartAttemptMs = 0L
            }
            BootRecoveryAction.ResumeRinging -> {
                if (shouldStartRingingNow() && session != null) {
                    logInfo("resuming ringing service alarmId=${session.alarmId}")
                    startRingingService(session.alarmId)
                }
            }
            BootRecoveryAction.ResumeSnooze -> {
                if (session != null) {
                    onResumeSnooze?.invoke(session)
                }
            }
            BootRecoveryAction.SnoozeEndAndRing -> {
                val handler = onSnoozeEndAndRing
                if (handler != null && session != null) {
                    recoveryScope.launch { handler(session) }
                } else {
                    logInfo("TODO executor action=SnoozeEndAndRing")
                }
            }
            BootRecoveryAction.ResumeWakeWait -> {
                if (session != null) {
                    onResumeWakeWait?.invoke(session)
                }
            }
            BootRecoveryAction.WakeWaitEndAndPrompt -> {
                val handler = onWakeWaitEndAndPrompt
                if (handler != null && session != null) {
                    recoveryScope.launch { handler(session) }
                } else {
                    logInfo("TODO executor action=WakeWaitEndAndPrompt")
                }
            }
            BootRecoveryAction.ResumeWakeCheck -> {
                if (session != null) {
                    onResumeWakeCheck?.invoke(session)
                }
            }
            BootRecoveryAction.WakeCheckFailAndRing -> {
                val handler = onWakeCheckFailAndRing
                if (handler != null && session != null) {
                    recoveryScope.launch { handler(session) }
                } else {
                    logInfo("TODO executor action=WakeCheckFailAndRing")
                }
            }
            BootRecoveryAction.ResumeTlStart -> {
                if (session != null) {
                    onResumeTlStart?.invoke(session)
                }
            }
            BootRecoveryAction.TlStartMissedAndRing -> {
                val handler = onTlStartMissedAndRing
                if (handler != null && session != null) {
                    recoveryScope.launch { handler(session) }
                } else {
                    logInfo("TODO executor action=TlStartMissedAndRing")
                }
            }
            BootRecoveryAction.ResumePrep -> {
                val handler = onResumePrep
                if (handler != null && session != null) {
                    recoveryScope.launch { handler(session) }
                } else {
                    logInfo("TODO executor action=ResumePrep")
                }
            }
            BootRecoveryAction.FinishOrMonitor -> {
                val handler = onFinishOrMonitor
                if (handler != null && session != null) {
                    recoveryScope.launch { handler(session) }
                } else {
                    logInfo("TODO executor action=FinishOrMonitor")
                }
            }
            BootRecoveryAction.InterruptAndRelapse -> {
                val handler = onInterruptAndRelapse
                if (handler != null && session != null) {
                    recoveryScope.launch { handler(session) }
                } else {
                    logInfo("TODO executor action=InterruptAndRelapse")
                }
            }
            BootRecoveryAction.Complete -> {
                val handler = onCompleteMonitor
                if (handler != null) {
                    recoveryScope.launch { handler() }
                } else {
                    logInfo("TODO executor action=Complete")
                }
            }
        }
        return action
    }

    private fun shouldStartRingingNow(): Boolean {
        if (!shouldResumeRingingService(BootRecoveryAction.ResumeRinging, isServiceRunning())) {
            return false
        }
        val now = clockMillis()
        if (lastRingingStartAttemptMs > 0L && (now - lastRingingStartAttemptMs) < START_DEBOUNCE_MS) {
            return false
        }
        lastRingingStartAttemptMs = now
        return true
    }

    companion object {
        private const val RECOVERY_TAG = "Recovery"
        private const val START_DEBOUNCE_MS = 3_000L
    }
}
