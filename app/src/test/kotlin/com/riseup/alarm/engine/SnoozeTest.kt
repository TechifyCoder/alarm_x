package com.riseup.alarm.engine

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.ERROR_ILLEGAL_TRANSITION
import com.riseup.alarm.session.ERROR_SESSION_ACTIVE
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.session.decodeSession
import com.riseup.alarm.session.reduce
import com.riseup.alarm.shield.ShieldEnvironment
import com.riseup.alarm.shield.ShieldPolicy
import com.riseup.alarm.shield.ShieldVerdict
import com.riseup.alarm.shield.isEnforcedSessionState
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnoozeTest {

    @Test
    fun reducer_coversAllSnoozeRowsAndIllegalStates() {
        val start = 1_000_000L
        val until = start + 5 * 60_000L
        val ringing = (reduce(null, SessionEvent.Fire(alarmId = 10L, now = start)) as SessionReduction.Ok).session
        assertEquals(0, ringing.snoozeCount)
        assertEquals(0L, ringing.snoozeUntil)

        // RINGING + Snooze -> SNOOZED (snoozeCount+1, snoozeUntil)
        val snoozed1 = (reduce(ringing, SessionEvent.Snooze(now = start + 1_000L, until = until)) as SessionReduction.Ok).session
        assertEquals(SessionState.SNOOZED, snoozed1.state)
        assertEquals(1, snoozed1.snoozeCount)
        assertEquals(until, snoozed1.snoozeUntil)

        // Snooze twice in a row (SNOOZED + Snooze) -> Rejected
        assertEquals(
            SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION),
            reduce(snoozed1, SessionEvent.Snooze(now = until, until = until + 60_000L)),
        )

        // SNOOZED + Clear -> Rejected
        assertEquals(
            SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION),
            reduce(snoozed1, SessionEvent.Clear),
        )

        // SNOOZED + SnoozeEnd -> RINGING (ringStartedAt = now, preserves snoozeCount)
        val rering = (reduce(snoozed1, SessionEvent.SnoozeEnd(now = until)) as SessionReduction.Ok).session
        assertEquals(SessionState.RINGING, rering.state)
        assertEquals(until, rering.ringStartedAt)
        assertEquals(1, rering.snoozeCount)
        assertEquals(0L, rering.snoozeUntil)

        // Second snooze increments to 2
        val snoozed2 = (reduce(rering, SessionEvent.Snooze(now = until + 1_000L, until = until + 300_000L)) as SessionReduction.Ok).session
        assertEquals(2, snoozed2.snoozeCount)

        // SNOOZED + Fire (same alarm) -> Rejected ERROR_SESSION_ACTIVE
        assertEquals(
            SessionReduction.Rejected(ERROR_SESSION_ACTIVE),
            reduce(snoozed2, SessionEvent.Fire(alarmId = 10L, now = until + 2_000L)),
        )

        // SNOOZED + Fire (different alarm) -> takes over with snoozeCount 0
        val takenOver = (reduce(snoozed2, SessionEvent.Fire(alarmId = 99L, now = until + 2_000L)) as SessionReduction.Ok).session
        assertEquals(SessionState.RINGING, takenOver.state)
        assertEquals(99L, takenOver.alarmId)
        assertEquals(0, takenOver.snoozeCount)
        assertEquals(0L, takenOver.snoozeUntil)
        assertEquals(until + 2_000L, takenOver.ringStartedAt)

        // SNOOZED + EmergencyExit -> COMPLETED (EMERGENCY)
        val emergency = (reduce(snoozed2, SessionEvent.EmergencyExit(beyondLimit = false)) as SessionReduction.Ok).session
        assertEquals(SessionState.COMPLETED, emergency.state)
        assertEquals(EndReason.EMERGENCY, emergency.endReason)

        // Normal Fire from COMPLETED resets snoozeCount to 0
        val afterComplete = emergency.copy(snoozeCount = 3, snoozeUntil = 999L)
        val freshFire = (reduce(afterComplete, SessionEvent.Fire(alarmId = 5L, now = 9_999L)) as SessionReduction.Ok).session
        assertEquals(0, freshFire.snoozeCount)
        assertEquals(0L, freshFire.snoozeUntil)

        // Snooze from any state except RINGING -> Rejected E_ILLEGAL_TRANSITION
        SessionState.entries.filter { it != SessionState.RINGING }.forEach { state ->
            assertEquals(
                "Snooze from $state must be rejected",
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION),
                reduce(AlarmSession(alarmId = 1L, state = state), SessionEvent.Snooze(now = 100L, until = 200L)),
            )
        }

        // SnoozeEnd from any state except SNOOZED -> Rejected E_ILLEGAL_TRANSITION
        SessionState.entries.filter { it != SessionState.SNOOZED }.forEach { state ->
            assertEquals(
                "SnoozeEnd from $state must be rejected",
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION),
                reduce(AlarmSession(alarmId = 1L, state = state), SessionEvent.SnoozeEnd(now = 200L)),
            )
        }
    }

    @Test
    fun snoozeVisibilityAndTiming_coversLimitsAndExactBoundaries() {
        // Limit 0 (unlimited): always allowed, null count (no count shown)
        assertTrue(canSnooze(snoozeEnabled = true, snoozeLimit = 0, snoozeCount = 0))
        assertTrue(canSnooze(snoozeEnabled = true, snoozeLimit = 0, snoozeCount = 50))
        assertNull(remainingSnoozes(snoozeLimit = 0, snoozeCount = 5))

        // Limit 1: hidden after 1 snooze
        assertTrue(canSnooze(snoozeEnabled = true, snoozeLimit = 1, snoozeCount = 0))
        assertEquals(1, remainingSnoozes(snoozeLimit = 1, snoozeCount = 0))
        assertFalse(canSnooze(snoozeEnabled = true, snoozeLimit = 1, snoozeCount = 1))
        assertEquals(0, remainingSnoozes(snoozeLimit = 1, snoozeCount = 1))

        // Limit 10: hidden after 10 snoozes
        assertTrue(canSnooze(snoozeEnabled = true, snoozeLimit = 10, snoozeCount = 9))
        assertEquals(1, remainingSnoozes(snoozeLimit = 10, snoozeCount = 9))
        assertFalse(canSnooze(snoozeEnabled = true, snoozeLimit = 10, snoozeCount = 10))

        // Disabled hides button
        assertFalse(canSnooze(snoozeEnabled = false, snoozeLimit = 0, snoozeCount = 0))

        // Snooze minutes 1, 5 (6:00 -> 6:05 exact), 30, and clamping
        val sixAm = Instant.parse("2026-12-21T06:00:00Z").toEpochMilli()
        assertEquals(sixAm + 60_000L, computeSnoozeUntilMs(sixAm, 1))
        val sixOhFive = computeSnoozeUntilMs(sixAm, 5)
        assertEquals(Instant.parse("2026-12-21T06:05:00Z").toEpochMilli(), sixOhFive)
        assertEquals("06:05", formatSnoozeWakeTime(sixOhFive, ZoneId.of("UTC"), is24Hour = true))
        assertEquals("6:05 AM", formatSnoozeWakeTime(sixOhFive, ZoneId.of("UTC"), is24Hour = false))
        assertEquals(sixAm + 30 * 60_000L, computeSnoozeUntilMs(sixAm, 30))
        assertEquals(sixAm + 60_000L, computeSnoozeUntilMs(sixAm, 0))
        assertEquals(sixAm + 30 * 60_000L, computeSnoozeUntilMs(sixAm, 45))
        assertEquals("05:00", formatSnoozeCountdownMmSs(5 * 60_000L))
        assertEquals("00:59", formatSnoozeCountdownMmSs(59_000L))
    }

    @Test
    fun processKillAndDuplicateReceiver_andBootRecovery_workCorrectly() = runTest {
        val dir = Files.createTempDirectory("riseup_snooze_test").toFile()
        try {
            val ds = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "snooze_session.preferences_pb") },
            )
            val scheduled = mutableListOf<Pair<Long, Long>>()
            var cancelledAlarmCount = 0
            val notifications = mutableListOf<Long>()
            var cancelledNotifCount = 0
            val startedRingingIds = mutableListOf<Long>()
            var now = 1_000_000L

            val repoBeforeKill = SessionRepository(
                dataStore = ds,
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            repoBeforeKill.apply(SessionEvent.Fire(alarmId = 42L, now = now))
            val coordinatorBeforeKill = SnoozeCoordinator(
                sessionRepository = repoBeforeKill,
                scheduleAlarm = { id, until -> scheduled += id to until },
                cancelAlarm = { cancelledAlarmCount++ },
                showNotification = { until -> notifications += until },
                cancelNotification = { cancelledNotifCount++ },
                startRingingService = { id -> startedRingingIds += id },
                clockMillis = { now },
                logInfo = {},
            )
            assertTrue(coordinatorBeforeKill.snoozeCurrentAlarm(snoozeMinutes = 5))
            val expectedUntil = now + 300_000L
            assertEquals(listOf(42L to expectedUntil), scheduled)
            assertEquals(listOf(expectedUntil), notifications)

            // Process kill: create fresh repo & coordinator backed by same DataStore
            val repoAfterKill = SessionRepository(
                dataStore = ds,
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val persisted = repoAfterKill.refresh()
            assertEquals(SessionState.SNOOZED, persisted.state)
            assertEquals(expectedUntil, persisted.snoozeUntil)

            // Boot recovery before deadline -> ResumeSnooze
            val resumed = mutableListOf<Long>()
            val recoveryBefore = RecoveryCoordinator(
                sessionRepository = repoAfterKill,
                clockMillis = { expectedUntil - 1L },
                startRingingService = { id -> startedRingingIds += id },
                onResumeSnooze = { s -> resumed += s.snoozeUntil },
                logInfo = {},
            )
            assertEquals(BootRecoveryAction.ResumeSnooze, recoveryBefore.recoverFromPersistedSession())
            assertEquals(listOf(expectedUntil), resumed)

            // Receiver fires before deadline -> ignored
            val coordinatorAfterKill = SnoozeCoordinator(
                sessionRepository = repoAfterKill,
                scheduleAlarm = { id, until -> scheduled += id to until },
                cancelAlarm = { cancelledAlarmCount++ },
                showNotification = { until -> notifications += until },
                cancelNotification = { cancelledNotifCount++ },
                startRingingService = { id -> startedRingingIds += id },
                clockMillis = { expectedUntil },
                logInfo = {},
            )
            assertFalse(coordinatorAfterKill.endSnoozeIfDue(expectedUntil - 1L))
            assertTrue(startedRingingIds.isEmpty())

            // Receiver fires at deadline -> rings once; duplicate delivery ignored
            assertTrue(coordinatorAfterKill.endSnoozeIfDue(expectedUntil))
            assertFalse(coordinatorAfterKill.endSnoozeIfDue(expectedUntil + 1_000L))
            assertEquals(listOf(42L), startedRingingIds)
            assertEquals(1, cancelledAlarmCount)
            assertEquals(1, cancelledNotifCount)

            // Boot recovery at/after deadline while SNOOZED -> SnoozeEndAndRing
            val snoozedSession = AlarmSession(alarmId = 42L, state = SessionState.SNOOZED, snoozeUntil = expectedUntil)
            assertEquals(BootRecoveryAction.SnoozeEndAndRing, decideBootRecovery(snoozedSession, expectedUntil))
            assertEquals(BootRecoveryAction.SnoozeEndAndRing, decideBootRecovery(snoozedSession, expectedUntil + 5_000L))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun snoozedState_releasesServiceAndDisablesShield_andLegacyJsonDecodes() {
        assertFalse(shouldKeepRinging(SessionState.SNOOZED))
        assertFalse(isEnforcedSessionState(SessionState.SNOOZED))
        assertEquals(
            ShieldVerdict.ALLOW,
            ShieldPolicy.decide(
                pkg = "com.example.browser",
                cls = null,
                sessionState = SessionState.SNOOZED,
                nowMs = 10_000L,
                enforcementStartedAt = 1_000L,
                callActive = false,
                shieldEnabled = true,
                env = ShieldEnvironment(),
            ),
        )

        val decoded = decodeSession("""{"alarmId":7,"state":"RINGING","firedAt":1234}""")
        assertEquals(0, decoded.snoozeCount)
        assertEquals(0L, decoded.snoozeUntil)
    }
}
