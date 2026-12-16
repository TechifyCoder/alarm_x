package com.riseup.alarm.engine

import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.shield.ShieldEnvironment
import com.riseup.alarm.shield.ShieldPolicy
import com.riseup.alarm.shield.ShieldVerdict
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyExitTest {

    @Test
    fun hold29Point9SecondsReleasedDoesNothing_and30SecondsCompletesOnce() {
        var elapsed = 1_000_000L
        val controller = EmergencyHoldController(
            requiredHoldMs = EMERGENCY_PASS_HOLD_MS,
            elapsedClockMs = { elapsed },
        )

        controller.startHold()
        elapsed += 29_900L
        assertFalse(controller.tick())
        assertFalse(controller.completed)
        assertTrue(controller.progress > 0.99f && controller.progress < 1.0f)

        controller.release()
        assertFalse(controller.isHolding)
        assertEquals(0f, controller.progress)
        assertFalse(controller.completed)

        controller.startHold()
        elapsed += 29_999L
        assertFalse(controller.tick())
        elapsed += 1L
        assertTrue(controller.tick())
        assertTrue(controller.completed)
        assertEquals(1f, controller.progress)

        // Calling tick/release again never completes twice.
        assertFalse(controller.tick())
        controller.release()
        assertTrue(controller.completed)
    }

    @Test
    fun zeroPassesRequires60Seconds_59Point9ReleasedResets_60ExitsBeyondLimit() = runTest {
        var elapsed = 500L
        val hold = EmergencyHoldController(
            requiredHoldMs = EMERGENCY_BEYOND_LIMIT_HOLD_MS,
            elapsedClockMs = { elapsed },
        )
        hold.startHold()
        elapsed += 59_900L
        assertFalse(hold.tick())
        hold.release()
        assertEquals(0f, hold.progress)

        hold.startHold()
        elapsed += 60_000L
        assertTrue(hold.tick())

        val dir = Files.createTempDirectory("riseup_em_zero").toFile()
        try {
            val settingsStore = SettingsStore(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "settings.preferences_pb") },
                ),
            )
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )

            settingsStore.setEmergencyPassesPerMonth(0)
            val status = resolveEmergencyPassStatus(settingsStore.settings.first(), "2026-12")
            assertEquals(0, status.remaining)
            assertTrue(status.beyondLimit)
            assertEquals(60_000L, status.holdDurationMs)

            sessionRepo.apply(SessionEvent.Fire(alarmId = 1L, now = 1_000L))
            val errors = mutableListOf<String>()
            val executor = EmergencyExitExecutor(
                settingsStore = settingsStore,
                sessionRepository = sessionRepo,
                logError = { errors += it },
            )
            assertTrue(executor.completeEmergencyExit(monthKey = "2026-12"))

            val finalSession = sessionRepo.refresh()
            assertEquals(SessionState.COMPLETED, finalSession.state)
            assertEquals(EndReason.EMERGENCY, finalSession.endReason)
            assertTrue(finalSession.emergencyBeyondLimit)
            assertFalse(shouldKeepRinging(finalSession.state))
            assertEquals(0, settingsStore.settings.first().emergencyUsedThisMonth)
            assertEquals(listOf("E_EMERGENCY_EXIT beyondLimit=true"), errors)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun monthRolloverJan31ToFeb01ResetsUsed_andDoubleCompletionAppliesOnce() = runTest {
        val dir = Files.createTempDirectory("riseup_em_rollover").toFile()
        try {
            val settingsStore = SettingsStore(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "settings.preferences_pb") },
                ),
            )
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )

            val utc = ZoneId.of("UTC")
            val jan31 = Instant.parse("2026-01-31T23:59:00Z").toEpochMilli()
            val feb01 = Instant.parse("2026-02-01T00:00:00Z").toEpochMilli()
            val janKey = currentEmergencyMonthKey(jan31, utc)
            val febKey = currentEmergencyMonthKey(feb01, utc)
            assertEquals("2026-01", janKey)
            assertEquals("2026-02", febKey)

            sessionRepo.apply(SessionEvent.Fire(alarmId = 2L, now = jan31))
            val errors = mutableListOf<String>()
            val executor = EmergencyExitExecutor(
                settingsStore = settingsStore,
                sessionRepository = sessionRepo,
                logError = { errors += it },
            )

            assertTrue(executor.completeEmergencyExit(monthKey = janKey))
            // Second call on same executor AND on a fresh executor do not apply twice.
            assertFalse(executor.completeEmergencyExit(monthKey = janKey))
            val secondExecutor = EmergencyExitExecutor(settingsStore, sessionRepo, logError = { errors += it })
            assertFalse(secondExecutor.completeEmergencyExit(monthKey = janKey))

            val afterJan = settingsStore.settings.first()
            assertEquals(2, afterJan.emergencyPassesPerMonth)
            assertEquals(1, afterJan.emergencyUsedThisMonth)
            assertEquals("2026-01", afterJan.emergencyMonthKey)
            assertEquals(listOf("E_EMERGENCY_EXIT beyondLimit=false"), errors)
            assertFalse(sessionRepo.refresh().emergencyBeyondLimit)

            // Month rollover on 2026-02-01 resets used to 0.
            val rolledOverStatus = resolveEmergencyPassStatus(afterJan, febKey)
            assertEquals(0, rolledOverStatus.usedThisMonth)
            assertEquals(2, rolledOverStatus.remaining)

            val syncedFeb = settingsStore.syncEmergencyMonth(febKey)
            assertEquals(0, syncedFeb.emergencyUsedThisMonth)
            assertEquals("2026-02", syncedFeb.emergencyMonthKey)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun killMidHoldResetsHoldProgressAndKeepsAlarmRinging() = runTest {
        val dir = Files.createTempDirectory("riseup_em_kill").toFile()
        val sessionFile = File(dir, "session.preferences_pb")
        try {
            val repoBeforeKill = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { sessionFile },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            repoBeforeKill.apply(SessionEvent.Fire(alarmId = 9L, now = 5_000L))
            repoBeforeKill.apply(SessionEvent.StartMission)

            var elapsed = 10_000L
            val holdBeforeKill = EmergencyHoldController(EMERGENCY_PASS_HOLD_MS) { elapsed }
            holdBeforeKill.startHold()
            elapsed += 15_000L
            assertFalse(holdBeforeKill.tick())
            assertTrue(holdBeforeKill.progress >= 0.49f)

            // Simulate process restart reading the same persisted session DataStore.
            val repoAfterRestart = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { sessionFile },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val restored = repoAfterRestart.refresh()
            assertEquals(SessionState.MISSION, restored.state)
            assertTrue(shouldKeepRinging(restored.state))

            val holdAfterRestart = EmergencyHoldController(EMERGENCY_PASS_HOLD_MS) { elapsed }
            assertFalse(holdAfterRestart.isHolding)
            assertEquals(0f, holdAfterRestart.progress)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun emergencyPassesClamped0To5_andDialButtonWorksUnderShieldAcrossEnforcedStates() = runTest {
        val dir = Files.createTempDirectory("riseup_em_clamp").toFile()
        try {
            val settingsStore = SettingsStore(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "settings.preferences_pb") },
                ),
            )
            assertEquals(2, settingsStore.settings.first().emergencyPassesPerMonth)
            settingsStore.setEmergencyPassesPerMonth(-1)
            assertEquals(0, settingsStore.settings.first().emergencyPassesPerMonth)
            settingsStore.setEmergencyPassesPerMonth(9)
            assertEquals(5, settingsStore.settings.first().emergencyPassesPerMonth)
        } finally {
            dir.deleteRecursively()
        }

        val dialIntent = buildEmergencyDialIntent()
        assertEquals(Intent.ACTION_DIAL, dialIntent.action)
        assertEquals("tel:112", dialIntent.data?.toString())

        val env = ShieldEnvironment(
            ownPackage = "com.riseup.alarm",
            dialerPackages = setOf("com.android.contacts", "com.samsung.android.dialer"),
            defaultDialerPackage = "com.google.android.dialer",
            settingsPackages = setOf("com.android.settings"),
        )
        listOf(
            SessionState.RINGING,
            SessionState.MISSION,
            SessionState.MISSIONS_DONE,
            SessionState.PREP,
        ).forEach { state ->
            assertEquals(
                ShieldVerdict.ALLOW,
                ShieldPolicy.decide(
                    pkg = "com.android.contacts",
                    cls = "com.android.dialtacts.DialtactsActivity",
                    sessionState = state,
                    nowMs = 10_000L,
                    enforcementStartedAt = 1_000L,
                    callActive = false,
                    shieldEnabled = true,
                    env = env,
                ),
            )
            assertEquals(
                ShieldVerdict.ALLOW,
                ShieldPolicy.decide(
                    pkg = "com.google.android.dialer",
                    cls = null,
                    sessionState = state,
                    nowMs = 10_000L,
                    enforcementStartedAt = 1_000L,
                    callActive = false,
                    shieldEnabled = true,
                    env = env,
                ),
            )
        }
    }
}
