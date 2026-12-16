package com.riseup.alarm.engine

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeupCheckTest {

    private class FakeInactivityAlarmPort : InactivityAlarmPort {
        val scheduledChecks = mutableListOf<Long>()
        val scheduledTimeouts = mutableListOf<Long>()
        var cancelChecks = 0
        var cancelTimeouts = 0

        override fun scheduleInactivityCheck(triggerAtMillis: Long, alarmId: Long) {
            scheduledChecks += triggerAtMillis
        }

        override fun cancelInactivityCheck() {
            cancelChecks += 1
        }

        override fun scheduleCheckTimeout(timeoutAtMillis: Long, alarmId: Long) {
            scheduledTimeouts += timeoutAtMillis
        }

        override fun cancelCheckTimeout() {
            cancelTimeouts += 1
        }
    }

    @Test
    fun thousandLayoutGenerations_noOverlaps_inBounds_distinctTwoDigitNumbers() {
        val rng = Random(42)
        val width = 360f
        val height = 740f
        val margin = 16f

        repeat(1000) {
            val challenge = generateWakeupCheckChallenge(
                screenWidthDp = width,
                screenHeightDp = height,
                edgeMarginDp = margin,
                random = rng,
            )
            assertEquals(4, challenge.buttons.size)
            val numbers = challenge.buttons.map { it.number }
            assertEquals(4, numbers.toSet().size)
            assertTrue(numbers.all { it in 10..99 })
            assertTrue(challenge.targetNumber in numbers)

            for (i in challenge.buttons.indices) {
                val a = challenge.buttons[i]
                assertTrue("width >= 56", a.widthDp >= 56f)
                assertTrue("height >= 56", a.heightDp >= 56f)
                assertTrue("left >= margin", a.xDp >= margin - 0.01f)
                assertTrue("right <= width - margin", (a.xDp + a.widthDp) <= (width - margin + 0.01f))
                assertTrue("top >= margin", a.yDp >= margin - 0.01f)
                assertTrue("bottom <= height - margin", (a.yDp + a.heightDp) <= (height - margin + 0.01f))
                for (j in i + 1 until challenge.buttons.size) {
                    val b = challenge.buttons[j]
                    assertFalse("buttons overlapped on iteration", rectsOverlapWithGap(a, b, minGapDp = 0f))
                }
            }
        }
    }

    @Test
    fun limits5_20_21_otherAccessibilityTightensTo5_andInteractionAt9Min59ResetsTimer() = runTest {
        assertEquals(5, clampInactivityLimitMin(4))
        assertEquals(5, clampInactivityLimitMin(5))
        assertEquals(20, clampInactivityLimitMin(20))
        assertEquals(20, clampInactivityLimitMin(21))
        assertEquals(5, effectiveInactivityLimitMin(15, listOf("com.other.a11y")))
        assertEquals(15, effectiveInactivityLimitMin(15, emptyList()))
        assertEquals(30, resolveEffectiveMonitorMinutes(0, 30))
        assertEquals(45, resolveEffectiveMonitorMinutes(0, 45))
        assertEquals(60, resolveEffectiveMonitorMinutes(0, 60))
        assertEquals(90, resolveEffectiveMonitorMinutes(0, 90))
        assertEquals(60, resolveEffectiveMonitorMinutes(0, 77))
        assertEquals(5, resolveEffectiveMonitorMinutes(5, 90))

        val dir = Files.createTempDirectory("riseup_wc_reset").toFile()
        try {
            val sessionRepo = SessionRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) { File(dir, "s.preferences_pb") },
                backgroundScope, {}, {},
            )
            val stateStore = MonitorStateStore(
                PreferenceDataStoreFactory.create(scope = backgroundScope) { File(dir, "m.preferences_pb") },
            )
            stateStore.setInactivityLimitMin(21)
            assertEquals(20, stateStore.current().inactivityLimitMin)
            stateStore.setInactivityLimitMin(10)

            val port = FakeInactivityAlarmPort()
            var now = 1_000_000L
            var lastInteraction = now
            var overlayShown = 0
            val coord = WakeupCheckCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                alarmPort = port,
                isAccessibilityShieldEnabled = { true },
                otherAccessibilityServicesProvider = { emptyList() },
                isScreenInteractive = { true },
                isCallActive = { false },
                getLastInteractionAt = { lastInteraction },
                setLastInteractionAt = { lastInteraction = it },
                onTriggerRelapse = { true },
                onShowOverlay = { _, _ -> overlayShown++; true },
                clockMillis = { now },
                logInfo = {},
            )

            sessionRepo.apply(SessionEvent.Fire(1L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(true))
            sessionRepo.apply(SessionEvent.StartMonitor(now + 3_600_000L))
            coord.onMonitorStarted(now, 1L)

            // Interaction at 9:59 resets timer cleanly -> no check shown
            lastInteraction = now + 599_000L
            now += 600_000L
            assertFalse(coord.onInactivityTimerFired(now))
            assertEquals(0, overlayShown)
            assertEquals(lastInteraction + 600_000L, port.scheduledChecks.last())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun correctWrongAndTimeoutPaths_andCallPostponed_andScreenOffDuringCheck() = runTest {
        val dir = Files.createTempDirectory("riseup_wc_paths").toFile()
        try {
            val sessionRepo = SessionRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) { File(dir, "s.preferences_pb") },
                backgroundScope, {}, {},
            )
            val stateStore = MonitorStateStore(
                PreferenceDataStoreFactory.create(scope = backgroundScope) { File(dir, "m.preferences_pb") },
                // Keep limit 5
            )
            stateStore.setInactivityLimitMin(5)

            val port = FakeInactivityAlarmPort()
            val logs = mutableListOf<String>()
            var now = 2_000_000L
            var lastInteraction = now - 600_000L
            var callActive = true
            var interactive = true
            var relapses = 0
            var overlaysDismissed = 0

            val coord = WakeupCheckCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                alarmPort = port,
                isAccessibilityShieldEnabled = { true },
                otherAccessibilityServicesProvider = { emptyList() },
                isScreenInteractive = { interactive },
                isCallActive = { callActive },
                getLastInteractionAt = { lastInteraction },
                setLastInteractionAt = { lastInteraction = it },
                onTriggerRelapse = { relapses++; true },
                onShowOverlay = { _, _ -> true },
                onDismissOverlay = { overlaysDismissed++ },
                clockMillis = { now },
                logInfo = logs::add,
            )

            sessionRepo.apply(SessionEvent.Fire(2L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(true))
            sessionRepo.apply(SessionEvent.StartMonitor(now + 3_600_000L))

            // Call active postpones by 60 s
            assertFalse(coord.onInactivityTimerFired(now))
            assertEquals(now + 60_000L, port.scheduledChecks.last())
            assertTrue(logs.contains(LOG_CHECK_POSTPONED_CALL))

            // Call ends -> check opens
            callActive = false
            now += 60_000L
            assertTrue(coord.onInactivityTimerFired(now))
            val firstActive = coord.activeCheck.value
            assertNotNull(firstActive)
            val firstStart = firstActive!!.startedAtMillis
            val wrongNumber = firstActive.challenge.buttons.first { it.number != firstActive.challenge.targetNumber }.number

            // Wrong tap -> new challenge, same countdown start time
            now += 5_000L
            assertFalse(coord.onAnswerTapped(wrongNumber, now))
            val secondActive = coord.activeCheck.value
            assertNotNull(secondActive)
            assertEquals(firstStart, secondActive!!.startedAtMillis)

            // Correct tap -> dismissed, lastInteraction updated, CHECK_PASSED logged
            assertTrue(coord.onAnswerTapped(secondActive.challenge.targetNumber, now))
            assertNull(coord.activeCheck.value)
            assertEquals(now, lastInteraction)
            assertTrue(logs.contains(LOG_CHECK_PASSED))

            // Trigger again, then screen turns off during check -> defers to screen-off rule (no check timeout relapse)
            lastInteraction = now - 600_000L
            assertTrue(coord.onInactivityTimerFired(now))
            interactive = false
            coord.onScreenOffDuringMonitor()
            assertNull(coord.activeCheck.value)
            assertFalse(coord.onCheckTimeoutFired(now + 35_000L))
            assertEquals(0, relapses)

            // Timeout while interactive triggers relapse & CHECK_TIMEOUT
            interactive = true
            lastInteraction = now - 600_000L
            assertTrue(coord.onInactivityTimerFired(now))
            now += 30_000L
            assertTrue(coord.onCheckTimeoutFired(now))
            assertEquals(1, relapses)
            assertTrue(logs.contains(LOG_CHECK_TIMEOUT))
            assertTrue(overlaysDismissed > 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun serviceRestartMidCheckOver30s_triggersRelapse_andWithoutA11yUsesNotification() = runTest {
        val dir = Files.createTempDirectory("riseup_wc_restart").toFile()
        try {
            val sessionRepo = SessionRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) { File(dir, "s.preferences_pb") },
                backgroundScope, {}, {},
            )
            val stateStore = MonitorStateStore(
                PreferenceDataStoreFactory.create(scope = backgroundScope) { File(dir, "m.preferences_pb") },
            )
            var now = 3_000_000L
            var relapses = 0
            var fallbackNotifs = 0
            val logs = mutableListOf<String>()

            sessionRepo.apply(SessionEvent.Fire(3L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(true))
            sessionRepo.apply(SessionEvent.StartMonitor(now + 3_600_000L))

            // Without accessibility service -> heads-up notification fallback
            val noA11yCoord = WakeupCheckCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                alarmPort = FakeInactivityAlarmPort(),
                isAccessibilityShieldEnabled = { false },
                otherAccessibilityServicesProvider = { emptyList() },
                isScreenInteractive = { true },
                isCallActive = { false },
                getLastInteractionAt = { now },
                setLastInteractionAt = {},
                onTriggerRelapse = { relapses++; true },
                onPostFallbackNotification = { fallbackNotifs++ },
                clockMillis = { now },
                logInfo = logs::add,
            )
            assertTrue(noA11yCoord.onInactivityTimerFired(now))
            assertEquals(1, fallbackNotifs)

            // Simulate service restart 31 s later while check was pending -> relapse
            now += 31_000L
            assertFalse(noA11yCoord.onServiceRestartEvaluate(now))
            assertEquals(1, relapses)
            assertTrue(logs.contains(LOG_CHECK_TIMEOUT))
            assertEquals(0L, stateStore.current().pendingCheckStartedAtMillis)
        } finally {
            dir.deleteRecursively()
        }
    }
}
