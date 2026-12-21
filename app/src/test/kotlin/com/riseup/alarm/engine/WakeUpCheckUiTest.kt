package com.riseup.alarm.engine

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.shield.isEnforcedSessionState
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeUiWakeAlarmDao(initial: List<Alarm>) : AlarmDao {
    private val rows = MutableStateFlow(initial)
    override fun observeAll(): Flow<List<Alarm>> = rows.map { it }
    override suspend fun getById(id: Long): Alarm? = rows.value.firstOrNull { it.id == id }
    override suspend fun insert(alarm: Alarm): Long = alarm.id
    override suspend fun update(alarm: Alarm) = Unit
    override suspend fun deleteById(id: Long) = Unit
    override suspend fun setEnabled(id: Long, enabled: Boolean) = Unit
}

private class FakeUiWakeAlarmPort : WakeUpCheckAlarmPort {
    var cancelWaitCalls = 0
    var cancelDeadlineCalls = 0
    override fun scheduleWakeWaitEnd(endsAtMillis: Long, alarmId: Long) = Unit
    override fun cancelWakeWaitEnd() {
        cancelWaitCalls++
    }
    override fun scheduleWakeCheckDeadline(deadlineMillis: Long, alarmId: Long) = Unit
    override fun cancelWakeCheckDeadline() {
        cancelDeadlineCalls++
    }
}

class WakeUpCheckUiTest {

    @Test
    fun phraseMatching_handlesAllRequiredCases() {
        assertTrue(isWakePhraseMatch("I am awake and ready"))
        assertTrue(isWakePhraseMatch("i AM aWaKe AnD rEaDy"))
        assertTrue(isWakePhraseMatch("  I   am    awake   and   ready  "))
        assertTrue(isWakePhraseMatch("I am awake and ready. "))
        assertTrue(isWakePhraseMatch("  i am   awake and ready .  "))

        assertFalse(isWakePhraseMatch("I am awake and tired"))
        assertFalse(isWakePhraseMatch(""))
        assertFalse(isWakePhraseMatch("   "))
        assertFalse(isWakePhraseMatch("a".repeat(500)))
        assertFalse(isWakePhraseMatch("I am awake and ready " + "x".repeat(480)))

        // Bulk paste rejected; single char and deletion allowed
        assertTrue(shouldAllowPhraseInputEdit("I ", "I a"))
        assertTrue(shouldAllowPhraseInputEdit("I am", "I a"))
        assertFalse(shouldAllowPhraseInputEdit("", "I am awake and ready"))
    }

    @Test
    fun tapGuardAndFormatters_matchSpec() {
        assertFalse(canAcceptWakeCheckTap(screenOpenedElapsedMs = 1_000L, nowElapsedMs = 1_299L, alreadySubmitting = false))
        assertTrue(canAcceptWakeCheckTap(screenOpenedElapsedMs = 1_000L, nowElapsedMs = 1_300L, alreadySubmitting = false))
        assertFalse(canAcceptWakeCheckTap(screenOpenedElapsedMs = 1_000L, nowElapsedMs = 2_000L, alreadySubmitting = true))

        assertEquals(1, formatWakeWaitMinutes(1L))
        assertEquals(1, formatWakeWaitMinutes(60_000L))
        assertEquals(2, formatWakeWaitMinutes(60_001L))
        assertEquals(100, formatWakeCheckSeconds(100_000L))
        assertEquals(100, formatWakeCheckSeconds(99_100L))
        assertEquals(0, formatWakeCheckSeconds(0L))

        assertFalse(isEnforcedSessionState(SessionState.WAKE_WAIT))
        assertFalse(isEnforcedSessionState(SessionState.WAKE_CHECK))
        assertFalse(shouldKeepRinging(SessionState.WAKE_WAIT))
        assertFalse(shouldKeepRinging(SessionState.WAKE_CHECK))
    }

    @Test
    fun raceRuleAndDoubleTapAndTurnOffAndProcessKill_workCorrectly() = runTest {
        val dir = Files.createTempDirectory("riseup_wakecheck_ui").toFile()
        try {
            val alarm = Alarm(
                id = 12L,
                hour = 6,
                minute = 0,
                missionsJson = "[]",
                wakeUpCheckEnabled = true,
                wakeUpCheckWaitMin = 3,
                awakeMonitorEnabled = false,
                createdAt = 1L,
            )
            val alarmRepo = AlarmRepository(FakeUiWakeAlarmDao(listOf(alarm)))
            val ds = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "wake_ui.preferences_pb") },
            )
            val sessionRepo = SessionRepository(ds, backgroundScope, logInfo = {}, logError = {})
            val port = FakeUiWakeAlarmPort()
            var waitNotifCancelled = 0
            var checkNotifCancelled = 0
            var now = 1_000_000L

            val coordinator = WakeUpCheckFlowCoordinator(
                alarmRepository = alarmRepo,
                sessionRepository = sessionRepo,
                alarmPort = port,
                startRingingService = {},
                clockMillis = { now },
                onCancelWakeWaitNotification = { waitNotifCancelled++ },
                onCancelWakeCheckNotification = { checkNotifCancelled++ },
                logInfo = {},
            )

            // 99.9 s tap passes; second tap (double tap) is ignored
            val deadline = now + 100_000L
            sessionRepo.apply(SessionEvent.Fire(12L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartWakeWait(now + 60_000L))
            sessionRepo.apply(SessionEvent.WakeWaitEnded(deadline))

            now = deadline - 100L // 99.9 s
            assertTrue(coordinator.confirmAwake())
            assertFalse(coordinator.confirmAwake())
            val doneState = sessionRepo.refresh()
            assertEquals(SessionState.COMPLETED, doneState.state)
            assertEquals(EndReason.DONE, doneState.endReason)
            assertEquals(1, checkNotifCancelled)

            // 100.0 s tap fails (deadline already reached — receiver wins)
            sessionRepo.apply(SessionEvent.Clear)
            val base2 = 2_000_000L
            val deadline2 = base2 + 100_000L
            now = base2
            sessionRepo.apply(SessionEvent.Fire(12L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartWakeWait(now + 60_000L))
            sessionRepo.apply(SessionEvent.WakeWaitEnded(deadline2))

            // Simulate process kill mid-check -> restores exact remaining seconds
            val repoAfterKill = SessionRepository(ds, backgroundScope, logInfo = {}, logError = {})
            val restored = repoAfterKill.refresh()
            assertEquals(SessionState.WAKE_CHECK, restored.state)
            assertEquals(40, formatWakeCheckSeconds(restored.wakeCheckDeadline - (base2 + 60_000L)))

            now = deadline2 // 100.0 s
            assertFalse(coordinator.confirmAwake())
            assertEquals(SessionState.WAKE_CHECK, sessionRepo.refresh().state)

            // Turn off from WAKE_WAIT cancels wait/deadline alarms and notifications
            sessionRepo.apply(SessionEvent.Finish)
            sessionRepo.apply(SessionEvent.Clear)
            sessionRepo.apply(SessionEvent.Fire(12L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartWakeWait(now + 180_000L))
            assertTrue(coordinator.turnOffFromWakeWait())
            assertEquals(SessionState.COMPLETED, sessionRepo.refresh().state)
            assertTrue(waitNotifCancelled >= 1)
        } finally {
            dir.deleteRecursively()
        }
    }
}
