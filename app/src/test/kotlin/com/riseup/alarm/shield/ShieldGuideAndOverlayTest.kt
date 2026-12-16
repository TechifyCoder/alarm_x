package com.riseup.alarm.shield

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.engine.shouldKeepRinging
import com.riseup.alarm.reliability.ReliabilityItemId
import com.riseup.alarm.reliability.ReliabilityStatus
import com.riseup.alarm.reliability.ReliabilitySystemSignals
import com.riseup.alarm.reliability.evaluateReliability
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.ui.settings.areShieldGuideActionsEnabled
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShieldGuideAndOverlayTest {

    private class FakeOverlayHost : ShieldOverlayHost {
        var attachedNow = 0
        var addCalls = 0
        var removeCalls = 0

        override fun attachOverlay(): Boolean {
            addCalls += 1
            attachedNow += 1
            return true
        }

        override fun detachOverlay(): Boolean {
            removeCalls += 1
            if (attachedNow > 0) attachedNow -= 1
            return true
        }
    }

    private class FakeOverlayTimer : OverlayTimer {
        var lastDelayMs: Long? = null
        private var pending: (() -> Unit)? = null

        override fun schedule(delayMs: Long, onTimeout: () -> Unit) {
            lastDelayMs = delayMs
            pending = onTimeout
        }

        override fun cancel() {
            pending = null
        }

        fun fireTimeout() {
            val action = pending
            pending = null
            action?.invoke()
        }
    }

    @Test
    fun overlayAppearsThenRemovedAtTimeoutAndWhenMainActivityReturns() {
        val host = FakeOverlayHost()
        val timer = FakeOverlayTimer()
        val controller = ShieldGuardOverlayController(host = host, timer = timer)

        controller.onBlock()
        assertTrue(controller.isShowing)
        assertEquals(GUARD_OVERLAY_MAX_MS, timer.lastDelayMs)
        assertEquals(1, host.addCalls)
        assertEquals(1, host.attachedNow)

        timer.fireTimeout()
        assertFalse(controller.isShowing)
        assertEquals(1, host.removeCalls)
        assertEquals(0, host.attachedNow)

        controller.onBlock()
        assertTrue(controller.isShowing)
        assertEquals(1, host.attachedNow)

        controller.onMainActivityInFront()
        assertFalse(controller.isShowing)
        assertEquals(2, host.removeCalls)
        assertEquals(0, host.attachedNow)
    }

    @Test
    fun hundredConsecutiveBlocksLeaveNoLeakedWindow() {
        val burstHost = FakeOverlayHost()
        val burstTimer = FakeOverlayTimer()
        val burstController = ShieldGuardOverlayController(host = burstHost, timer = burstTimer)

        repeat(100) {
            burstController.onBlock()
        }
        assertTrue(burstHost.attachedNow <= 1)
        burstController.releaseAll()
        println(
            "Overlay 100 consecutive burst blocks: added=${burstController.addedCount}, " +
                "removed=${burstController.removedCount}, active=${burstController.activeWindowCount}",
        )
        assertEquals(burstController.addedCount, burstController.removedCount)
        assertEquals(0, burstController.activeWindowCount)
        assertEquals(0, burstHost.attachedNow)

        val cycleHost = FakeOverlayHost()
        val cycleTimer = FakeOverlayTimer()
        val cycleController = ShieldGuardOverlayController(host = cycleHost, timer = cycleTimer)

        repeat(100) {
            cycleController.onBlock()
            cycleTimer.fireTimeout()
        }
        println(
            "Overlay 100 consecutive block+timeout cycles: added=${cycleController.addedCount}, " +
                "removed=${cycleController.removedCount}, active=${cycleController.activeWindowCount}",
        )
        assertEquals(100, cycleController.addedCount)
        assertEquals(100, cycleController.removedCount)
        assertEquals(0, cycleController.activeWindowCount)
        assertEquals(0, cycleHost.attachedNow)
    }

    @Test
    fun serviceDisabledMidSessionLogsShieldLostAndRingingContinues() {
        val warnings = mutableListOf<String>()
        val coordinator = ShieldCoordinator(logWarn = { warnings += it })

        assertTrue(coordinator.logServiceLostIfEnforced(SessionState.RINGING))
        assertEquals(listOf(ShieldCoordinator.LOG_SHIELD_LOST), warnings)
        assertTrue(shouldKeepRinging(SessionState.RINGING))

        assertFalse(coordinator.logServiceLostIfEnforced(SessionState.IDLE))
        assertEquals(1, warnings.size)
    }

    @Test
    fun shieldSwitchOffDisablesBlockingAndLogs_andUnderstandGatingWorks() = runTest {
        assertFalse(areShieldGuideActionsEnabled(false))
        assertTrue(areShieldGuideActionsEnabled(true))

        val dir = Files.createTempDirectory("riseup_shield_settings").toFile()
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "settings.preferences_pb") },
            )
            val store = SettingsStore(dataStore)
            assertTrue(store.settings.first().shieldDuringAlarms)

            val infos = mutableListOf<String>()
            val coordinator = ShieldCoordinator(logInfo = { infos += it })
            val env = ShieldEnvironment(
                ownPackage = "com.riseup.alarm",
                settingsPackages = setOf("com.android.settings"),
            )

            assertEquals(
                ShieldVerdict.BLOCK,
                coordinator.evaluateWindow(
                    pkg = "com.android.settings",
                    cls = "com.android.settings.Settings",
                    sessionState = SessionState.RINGING,
                    callActive = false,
                    env = env,
                ),
            )

            store.setShieldDuringAlarms(false)
            assertFalse(store.settings.first().shieldDuringAlarms)
            coordinator.setShieldSettingEnabled(false, fromUserAction = true)

            assertTrue(infos.contains(ShieldCoordinator.LOG_SHIELD_DISABLED_BY_USER))
            assertEquals(
                ShieldVerdict.ALLOW,
                coordinator.evaluateWindow(
                    pkg = "com.android.settings",
                    cls = "com.android.settings.Settings",
                    sessionState = SessionState.RINGING,
                    callActive = false,
                    env = env,
                ),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun otherAccessibilityAppsCountUpdatesAndReliabilityShieldRowTracksComponent() {
        val ownPackage = "com.riseup.alarm"
        val serviceClass = "com.riseup.alarm.shield.RiseupAccessibilityService"

        val initial = inspectAccessibilityState(
            enabledServicesSetting = null,
            enabledServiceIds = listOf("$ownPackage/$serviceClass"),
            ownPackage = ownPackage,
            serviceClassName = serviceClass,
        )
        assertFalse(initial.shieldEnabledInSystem)
        assertEquals(0, initial.otherAccessibilityServices.size)

        val oneOther = inspectAccessibilityState(
            enabledServicesSetting = "$ownPackage/.shield.RiseupAccessibilityService:com.other.app/.HelperService",
            enabledServiceIds = listOf(
                "$ownPackage/.shield.RiseupAccessibilityService",
                "com.other.app/.HelperService",
            ),
            ownPackage = ownPackage,
            serviceClassName = serviceClass,
        )
        assertTrue(oneOther.shieldEnabledInSystem)
        assertEquals(listOf("com.other.app"), oneOther.otherAccessibilityServices)

        val twoOthers = inspectAccessibilityState(
            enabledServicesSetting = "$ownPackage/$serviceClass:com.other.app/.A:com.talkback.app/.TB",
            enabledServiceIds = listOf(
                "$ownPackage/$serviceClass",
                "com.other.app/.A",
                "com.other.app/.B",
                "com.talkback.app/.TB",
            ),
            ownPackage = ownPackage,
            serviceClassName = serviceClass,
        )
        assertEquals(listOf("com.other.app", "com.talkback.app"), twoOthers.otherAccessibilityServices)

        val coordinator = ShieldCoordinator()
        coordinator.updateOtherAccessibilityServices(twoOthers.otherAccessibilityServices)
        assertEquals(2, coordinator.otherAccessibilityServices.value.size)

        val snapshot = evaluateReliability(
            ReliabilitySystemSignals(
                sdkInt = 35,
                hasPostNotificationsPermission = true,
                canScheduleExactAlarms = true,
                hasUseExactAlarmPermission = true,
                canUseFullScreenIntent = true,
                isIgnoringBatteryOptimizations = true,
                autostartConfirmed = true,
                hasRunningMission = false,
                hasActivityRecognitionPermission = true,
                includeAccessibilityShield = true,
                hasAccessibilityShield = oneOther.shieldEnabledInSystem,
                otherAccessibilityPackages = oneOther.otherAccessibilityServices,
            ),
        )
        val shieldItem = snapshot.items.first { it.itemId == ReliabilityItemId.ACCESSIBILITY_SHIELD }
        assertEquals("Shield (accessibility)", shieldItem.title)
        assertFalse(shieldItem.critical)
        assertEquals(ReliabilityStatus.OK, shieldItem.status)
        assertEquals(10, snapshot.score.totalWeight)
        assertEquals(1, snapshot.otherAccessibilityServices.size)
    }
}
