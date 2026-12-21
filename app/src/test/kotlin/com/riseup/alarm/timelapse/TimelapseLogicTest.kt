package com.riseup.alarm.timelapse

import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.MonitorMode
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.session.decodeSession
import com.riseup.alarm.session.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelapseLogicTest {

    @Test
    fun frameCountAndInterval_60SecondsAt2SecondsIs30PlusMinus1() {
        var lastSaved = 0L
        var savedCount = 0
        for (sec in 0..60) {
            val now = 1_000_000L + sec * 1_000L
            if (shouldAcceptFrame(lastSaved, now, intervalSec = 2)) {
                lastSaved = now
                savedCount++
            }
        }
        assertTrue("Expected 30 +/- 1 frames, got $savedCount", savedCount in 29..31)
        assertEquals(30, computeExpectedFramesInWindow(durationSec = 60, intervalSec = 2))
        assertEquals(20, computeExpectedFramesInWindow(durationSec = 60, intervalSec = 3))
        assertEquals(12, computeExpectedFramesInWindow(durationSec = 60, intervalSec = 5))
        assertEquals("frame_000001.jpg", formatFrameFilename(1))
        assertEquals("frame_000030.jpg", formatFrameFilename(30))
        assertEquals(70, JPEG_QUALITY)
        assertEquals(100L, MIN_FREE_MB_TO_CAPTURE)
    }

    @Test
    fun evenScaledSize_handlesPortraitLandscapeAndOddDimensions() {
        // Landscape 1920x1080 -> 960x540
        val land960 = computeEvenScaledSize(1920, 1080, 960)
        assertEquals(960 to 540, land960)
        assertEquals(0, land960.first % 2)
        assertEquals(0, land960.second % 2)

        // Portrait 1081x1921 -> 540x960 (rounded even)
        val port960 = computeEvenScaledSize(1081, 1921, 960)
        assertEquals(0, port960.first % 2)
        assertEquals(0, port960.second % 2)
        assertTrue(port960.second <= 960 && port960.first <= 960)

        // Smaller 640 target
        val port640 = computeEvenScaledSize(1080, 1920, 640)
        assertEquals(360 to 640, port640)
        assertEquals(0, port640.first % 2)
        assertEquals(0, port640.second % 2)

        // Frame size setting normalization
        assertEquals(640, SettingsStore.normalizeTimelapseFrameSize(640))
        assertEquals(960, SettingsStore.normalizeTimelapseFrameSize(960))
        assertEquals(960, SettingsStore.normalizeTimelapseFrameSize(720))
    }

    @Test
    fun storageHeatAndBatteryGuards_enforceExactBoundaries() {
        // Storage: 299 MB blocks start, 300 MB allows; 99 MB stops capture, 100 MB continues
        assertFalse(shouldAllowTimelapseStart(299L))
        assertTrue(shouldAllowTimelapseStart(300L))
        assertTrue(shouldStopForLowStorage(99L))
        assertFalse(shouldStopForLowStorage(100L))

        // Heat hysteresis: >=42.0 pauses HOT, stays HOT at 40.1, resumes at 40.0
        assertEquals(TimelapsePauseReason.NONE, evaluateTimelapseGuard(TimelapsePauseReason.NONE, 41.9f, 50, false))
        assertEquals(TimelapsePauseReason.HOT, evaluateTimelapseGuard(TimelapsePauseReason.NONE, 42.0f, 50, true))
        assertEquals(TimelapsePauseReason.HOT, evaluateTimelapseGuard(TimelapsePauseReason.HOT, 40.1f, 50, true))
        assertEquals(TimelapsePauseReason.NONE, evaluateTimelapseGuard(TimelapsePauseReason.HOT, 40.0f, 50, true))

        // Battery: <15% and not charging pauses; charging or >=15% runs/resumes
        assertEquals(TimelapsePauseReason.LOW_BATTERY, evaluateTimelapseGuard(TimelapsePauseReason.NONE, 30.0f, 14, false))
        assertEquals(TimelapsePauseReason.NONE, evaluateTimelapseGuard(TimelapsePauseReason.LOW_BATTERY, 30.0f, 14, true))
        assertEquals(TimelapsePauseReason.NONE, evaluateTimelapseGuard(TimelapsePauseReason.LOW_BATTERY, 30.0f, 15, false))
    }

    @Test
    fun metaJsonRestartPolicyAndMonitorMode_workCorrectly() {
        val meta = TimelapseMeta(
            startedAt = 1_766_286_000_000L,
            intervalSec = 2,
            width = 540,
            height = 960,
            frameCount = 30,
            finished = false,
        )
        val json = encodeTimelapseMeta(meta)
        val decoded = decodeTimelapseMeta(json)
        assertNotNull(decoded)
        assertEquals(meta, decoded)

        assertTrue(shouldFlushMeta(1))
        assertFalse(shouldFlushMeta(19))
        assertTrue(shouldFlushMeta(20))

        // Background restart without explicit start extra never opens camera
        assertFalse(shouldStartCameraOnServiceIntent(hasStartCaptureExtra = false))
        assertTrue(shouldStartCameraOnServiceIntent(hasStartCaptureExtra = true))

        // MonitorMode transitions and legacy JSON decode default
        val legacy = decodeSession("""{"alarmId":4,"state":"MONITORING","monitorEndsAt":5000}""")
        assertEquals(MonitorMode.SCREEN, legacy.monitorMode)

        val stand = (reduce(
            AlarmSession(alarmId = 4L, state = SessionState.MISSIONS_DONE),
            SessionEvent.StartMonitor(monitorEndsAt = 9_000L, mode = MonitorMode.STAND),
        ) as SessionReduction.Ok).session
        assertEquals(MonitorMode.STAND, stand.monitorMode)

        val backToScreen = (reduce(stand, SessionEvent.SetMonitorMode(MonitorMode.SCREEN)) as SessionReduction.Ok).session
        assertEquals(MonitorMode.SCREEN, backToScreen.monitorMode)
    }
}
