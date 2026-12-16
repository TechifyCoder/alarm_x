package com.riseup.alarm.engine

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MonitorEngineTest {

    private class FakeMonitorAlarmPort : MonitorAlarmPort {
        val scheduledEnds = mutableListOf<Long>()
        val scheduledRelapses = mutableListOf<Long>()
        var cancelEndCalls = 0
        var cancelRelapseCalls = 0

        override fun scheduleMonitorEnd(monitorEndsAtMillis: Long, alarmId: Long) {
            scheduledEnds += monitorEndsAtMillis
        }

        override fun cancelMonitorEnd() {
            cancelEndCalls += 1
        }

        override fun scheduleRelapse(triggerAtMillis: Long, alarmId: Long) {
            scheduledRelapses += triggerAtMillis
        }

        override fun cancelRelapse() {
            cancelRelapseCalls += 1
        }
    }

    @Test
    fun screenOff2Min59ThenOn_noRelapse_andOff3Min_triggersRelapseAndReturnsWithSameEnd() = runTest {
        val dir = Files.createTempDirectory("riseup_mon_relapse").toFile()
        try {
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val stateStore = MonitorStateStore(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "monitor.preferences_pb") },
                ),
            )
            val port = FakeMonitorAlarmPort()
            val logs = mutableListOf<String>()
            var monitorServiceStarts = 0
            var ringingServiceStarts = 0
            var now = 1_000_000L
            val originalEndsAt = now + 3_600_000L

            val coord = MonitorCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                monitorAlarmPort = port,
                startMonitorService = { monitorServiceStarts += 1 },
                startRingingService = { ringingServiceStarts += 1 },
                clockMillis = { now },
                logInfo = logs::add,
            )

            sessionRepo.apply(SessionEvent.Fire(1L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartMonitor(originalEndsAt))
            coord.onMonitorStarted(startedAt = now, endsAt = originalEndsAt, alarmId = 1L)
            assertEquals(1, monitorServiceStarts)

            // Screen off, then back on at 2:59 -> no relapse
            assertTrue(coord.onScreenOff(now))
            assertEquals(now + 180_000L, port.scheduledRelapses.last())
            now += 179_000L
            assertTrue(coord.onScreenOn())
            assertTrue(logs.contains(LOG_SCREEN_ON_CANCEL))
            assertFalse(coord.onRelapseAlarmFired(now, isScreenInteractive = true))
            assertEquals(SessionState.MONITORING, sessionRepo.refresh().state)
            assertEquals(0, ringingServiceStarts)

            // Screen off for full 3:00 -> relapse rings
            assertTrue(coord.onScreenOff(now))
            now += 180_000L
            assertTrue(coord.onRelapseAlarmFired(now, isScreenInteractive = false))
            val relapsed = sessionRepo.refresh()
            assertEquals(SessionState.RINGING, relapsed.state)
            assertEquals(RingReason.RELAPSE, relapsed.ringReason)
            assertEquals(1, relapsed.relapseCount)
            assertEquals(1, ringingServiceStarts)
            assertTrue(logs.contains(LOG_SCREEN_OFF_LIMIT))

            // Complete relapse missions -> skips prep and returns to MONITORING with EXACT SAME monitorEndsAt
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(coord.returnFromRelapseMissionToMonitoring())
            val resumed = sessionRepo.refresh()
            assertEquals(SessionState.MONITORING, resumed.state)
            assertEquals(originalEndsAt, resumed.monitorEndsAt)
            assertTrue(logs.contains(LOG_RELAPSE_COMPLETED))
            assertEquals(2, monitorServiceStarts)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun twoOffOnCycles_andScreenOffLimitClamping3_10_11() = runTest {
        assertEquals(3, clampScreenOffLimitMin(2))
        assertEquals(3, clampScreenOffLimitMin(3))
        assertEquals(10, clampScreenOffLimitMin(10))
        assertEquals(10, clampScreenOffLimitMin(11))

        val dir = Files.createTempDirectory("riseup_mon_cycles").toFile()
        try {
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val stateStore = MonitorStateStore(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "monitor.preferences_pb") },
                ),
            )
            stateStore.setScreenOffLimitMin(11)
            assertEquals(10, stateStore.current().screenOffLimitMin)
            stateStore.setScreenOffLimitMin(2)
            assertEquals(3, stateStore.current().screenOffLimitMin)
            stateStore.setScreenOffLimitMin(10)
            assertEquals(10, stateStore.current().screenOffLimitMin)

            val port = FakeMonitorAlarmPort()
            val logs = mutableListOf<String>()
            val now = 500_000L
            val coord = MonitorCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                monitorAlarmPort = port,
                startMonitorService = {},
                startRingingService = {},
                clockMillis = { now },
                logInfo = logs::add,
            )

            sessionRepo.apply(SessionEvent.Fire(2L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartMonitor(now + 3_600_000L))

            // Cycle 1
            assertTrue(coord.onScreenOff(now))
            assertEquals(now + 10 * 60_000L, port.scheduledRelapses.last())
            assertTrue(coord.onScreenOn())

            // Cycle 2
            assertTrue(coord.onScreenOff(now + 30_000L))
            assertEquals(now + 30_000L + 10 * 60_000L, port.scheduledRelapses.last())
            assertTrue(coord.onScreenOn())

            assertEquals(2, logs.count { it == LOG_SCREEN_ON_CANCEL })
            assertEquals(SessionState.MONITORING, sessionRepo.refresh().state)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun killServiceDuringMonitoring_restartsAndReevaluatesPersistedScreenOffState() = runTest {
        val dir = Files.createTempDirectory("riseup_mon_restart").toFile()
        try {
            val sessionDs = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "session.preferences_pb") },
            )
            val monitorDs = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "monitor.preferences_pb") },
            )
            val sessionRepo1 = SessionRepository(sessionDs, backgroundScope, {}, {})
            val stateStore1 = MonitorStateStore(monitorDs)
            var now = 1_000_000L
            val endsAt = now + 3_600_000L

            sessionRepo1.apply(SessionEvent.Fire(3L, now))
            sessionRepo1.apply(SessionEvent.StartMission)
            sessionRepo1.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo1.apply(SessionEvent.StartMonitor(endsAt))
            stateStore1.saveMonitorWindow(now, endsAt)

            // Simulate service start while screen is already off -> treats now as offSince
            val portAfterRestart = FakeMonitorAlarmPort()
            val sessionRepo2 = SessionRepository(sessionDs, backgroundScope, {}, {})
            val stateStore2 = MonitorStateStore(monitorDs)
            val coordAfterRestart = MonitorCoordinator(
                sessionRepository = sessionRepo2,
                monitorStateStore = stateStore2,
                monitorAlarmPort = portAfterRestart,
                startMonitorService = {},
                startRingingService = {},
                clockMillis = { now },
            )

            assertTrue(coordAfterRestart.onServiceStartEvaluate(isScreenInteractive = false))
            assertEquals(now, stateStore2.current().offSinceMillis)
            assertEquals(endsAt, portAfterRestart.scheduledEnds.last())
            assertEquals(now + 180_000L, portAfterRestart.scheduledRelapses.last())

            // Kill and restart 60 s later while still off -> keeps original offSince deadline
            now += 60_000L
            assertTrue(coordAfterRestart.onServiceStartEvaluate(isScreenInteractive = false))
            assertEquals(1_000_000L, stateStore2.current().offSinceMillis)
            assertEquals(1_000_000L + 180_000L, portAfterRestart.scheduledRelapses.last())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun monitorEndWhileScreenOff_completesCleanly_andRelapseDuringRingingIgnored() = runTest {
        val dir = Files.createTempDirectory("riseup_mon_end").toFile()
        try {
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val stateStore = MonitorStateStore(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "monitor.preferences_pb") },
                ),
            )
            val port = FakeMonitorAlarmPort()
            val logs = mutableListOf<String>()
            val now = 200_000L
            val endsAt = now + 300_000L
            val coord = MonitorCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                monitorAlarmPort = port,
                startMonitorService = {},
                startRingingService = {},
                clockMillis = { now },
                logInfo = logs::add,
            )

            // Monitor events during RINGING are ignored
            sessionRepo.apply(SessionEvent.Fire(4L, now))
            assertFalse(coord.onScreenOff(now))
            assertFalse(coord.onRelapseAlarmFired(now, isScreenInteractive = false))
            assertEquals(SessionState.RINGING, sessionRepo.refresh().state)

            // Monitor end while screen is off completes cleanly
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartMonitor(endsAt))
            assertTrue(coord.onScreenOff(now))
            assertTrue(coord.onMonitorEndFired(expectedEndsAt = endsAt))
            val completed = sessionRepo.refresh()
            assertEquals(SessionState.COMPLETED, completed.state)
            assertEquals(EndReason.DONE, completed.endReason)
            assertTrue(logs.contains(LOG_MONITOR_DONE))
            assertEquals(0L, stateStore.current().offSinceMillis)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun bootRecoveryInterruptAndRelapse_complete_andFormatters() = runTest {
        assertEquals("01:00:00", formatMonitorDurationHhMmSs(3_600_000L))
        assertEquals("00:42:15", formatMonitorDurationHhMmSs(2_535_000L))
        assertEquals("00:00:00", formatMonitorDurationHhMmSs(0L))
        assertEquals(60, formatMonitorMinutesLeft(3_600_000L))
        assertEquals(2, formatMonitorMinutesLeft(61_000L))
        assertEquals(0, formatMonitorMinutesLeft(0L))

        val dir = Files.createTempDirectory("riseup_mon_boot").toFile()
        try {
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val stateStore = MonitorStateStore(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "monitor.preferences_pb") },
                ),
            )
            var ringingStarts = 0
            val coord = MonitorCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                monitorAlarmPort = FakeMonitorAlarmPort(),
                startMonitorService = {},
                startRingingService = { ringingStarts++ },
                clockMillis = { 10_000L },
            )

            sessionRepo.apply(SessionEvent.Fire(5L, 1_000L))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartMonitor(50_000L))

            assertTrue(coord.handleBootInterruptAndRelapse(AlarmSession(alarmId = 5L, state = SessionState.MONITORING)))
            assertEquals(SessionState.RINGING, sessionRepo.refresh().state)
            assertEquals(1, ringingStarts)

            // Now test Complete recovery executor
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartMonitor(5_000L))
            assertTrue(coord.handleBootMonitorComplete())
            assertEquals(SessionState.COMPLETED, sessionRepo.refresh().state)
            assertEquals(EndReason.DONE, sessionRepo.refresh().endReason)
        } finally {
            dir.deleteRecursively()
        }
    }
}
