package com.riseup.alarm.shield

import android.media.AudioManager
import com.riseup.alarm.session.SessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShieldPolicyTest {

    private val defaultEnv = ShieldEnvironment(
        ownPackage = "com.riseup.alarm",
        enabledImePackages = setOf("com.google.android.inputmethod.latin"),
        defaultDialerPackage = "com.google.android.dialer",
        settingsPackages = setOf("com.android.settings", "com.miui.securitycenter"),
        keyguardLocked = false,
    )

    private fun decide(
        pkg: String?,
        cls: String? = null,
        sessionState: SessionState = SessionState.RINGING,
        nowMs: Long = 10_000L,
        enforcementStartedAt: Long = 1_000L,
        callActive: Boolean = false,
        shieldEnabled: Boolean = true,
        env: ShieldEnvironment = defaultEnv,
    ): ShieldVerdict = ShieldPolicy.decide(
        pkg = pkg,
        cls = cls,
        sessionState = sessionState,
        nowMs = nowMs,
        enforcementStartedAt = enforcementStartedAt,
        callActive = callActive,
        shieldEnabled = shieldEnabled,
        env = env,
    )

    @Test
    fun stateRingingIsEnforcedAndBlocksUnknownApp() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.example.browser", sessionState = SessionState.RINGING),
        )
    }

    @Test
    fun stateMissionIsEnforcedAndBlocksUnknownApp() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.example.browser", sessionState = SessionState.MISSION),
        )
    }

    @Test
    fun stateMissionsDoneIsEnforcedAndBlocksUnknownApp() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.example.browser", sessionState = SessionState.MISSIONS_DONE),
        )
    }

    @Test
    fun statePrepIsEnforcedAndBlocksUnknownApp() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.example.browser", sessionState = SessionState.PREP),
        )
    }

    @Test
    fun stateIdleAllowsUnknownApp() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.example.browser", sessionState = SessionState.IDLE),
        )
    }

    @Test
    fun stateMonitoringAllowsUnknownApp() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.example.browser", sessionState = SessionState.MONITORING),
        )
    }

    @Test
    fun stateCompletedAllowsUnknownApp() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.example.browser", sessionState = SessionState.COMPLETED),
        )
    }

    @Test
    fun stateInterruptedAllowsUnknownApp() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.example.browser", sessionState = SessionState.INTERRUPTED),
        )
    }

    @Test
    fun ownPackageAllowedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.riseup.alarm", cls = "com.riseup.alarm.MainActivity"),
        )
    }

    @Test
    fun enabledImePackageAllowedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.google.android.inputmethod.latin"),
        )
    }

    @Test
    fun defaultDialerAllowedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.google.android.dialer"),
        )
    }

    @Test
    fun inCallUiPackageAllowedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.android.incallui"),
        )
    }

    @Test
    fun telecomPackageAllowedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.samsung.android.server.telecom"),
        )
    }

    @Test
    fun systemUiAllowedWhenKeyguardLockedForLockScreen() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(
                pkg = SYSTEM_UI_PACKAGE,
                cls = "com.android.systemui.keyguard.KeyguardView",
                env = defaultEnv.copy(keyguardLocked = true),
            ),
        )
    }

    @Test
    fun emptyPackageAndClassAllowedWithoutAction() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = null, cls = ""),
        )
    }

    @Test
    fun systemUiBlockedWhenKeyguardUnlocked() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(
                pkg = SYSTEM_UI_PACKAGE,
                cls = "com.android.systemui.statusbar.phone.ShadeWindow",
                env = defaultEnv.copy(keyguardLocked = false),
            ),
        )
    }

    @Test
    fun settingsPackageBlockedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.android.settings", cls = "com.android.settings.Settings"),
        )
    }

    @Test
    fun customResolvedSettingsPackageBlockedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.miui.securitycenter"),
        )
    }

    @Test
    fun androidPackageInstallerBlockedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.android.packageinstaller"),
        )
    }

    @Test
    fun googlePackageInstallerBlockedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.google.android.packageinstaller"),
        )
    }

    @Test
    fun oemPackageInstallerVariantBlockedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.vendor.packageinstaller.ui"),
        )
    }

    @Test
    fun unknownAppBlockedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(pkg = "com.instagram.android", sessionState = SessionState.PREP),
        )
    }

    @Test
    fun recentsClassBlockedEvenWhenKeyguardLockedOrOwnPkg() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(
                pkg = "com.android.launcher3",
                cls = "com.android.quickstep.RecentsActivity",
                env = defaultEnv.copy(keyguardLocked = true),
            ),
        )
    }

    @Test
    fun overviewClassBlockedDuringEnforcement() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(
                pkg = SYSTEM_UI_PACKAGE,
                cls = "com.android.systemui.recents.OverviewActivity",
                env = defaultEnv.copy(keyguardLocked = true),
            ),
        )
    }

    @Test
    fun globalActionsPowerMenuBlockedAndClassified() {
        val pkg = "android"
        val cls = "com.android.server.policy.GlobalActionsDialog"
        val verdict = decide(pkg = pkg, cls = cls)
        assertEquals(ShieldVerdict.BLOCK, verdict)
        assertEquals(
            ShieldThreatAction.DISMISS_POWER_MENU,
            ShieldPolicy.classifyThreat(pkg, cls, verdict),
        )
    }

    @Test
    fun notificationShadeBlockedEvenOnLockScreenAndClassified() {
        val pkg = SYSTEM_UI_PACKAGE
        val cls = "com.android.systemui.shade.NotificationShadeWindowView"
        val verdict = decide(
            pkg = pkg,
            cls = cls,
            env = defaultEnv.copy(keyguardLocked = true),
        )
        assertEquals(ShieldVerdict.BLOCK, verdict)
        assertEquals(
            ShieldThreatAction.DISMISS_NOTIFICATION_SHADE,
            ShieldPolicy.classifyThreat(pkg, cls, verdict),
        )
    }

    @Test
    fun quickSettingsAndStatusBarClassifiedAsDismissNotificationShade() {
        val qsCls = "com.android.systemui.qs.QuickSettingsPanel"
        val qsVerdict = decide(pkg = SYSTEM_UI_PACKAGE, cls = qsCls)
        assertEquals(ShieldVerdict.BLOCK, qsVerdict)
        assertEquals(
            ShieldThreatAction.DISMISS_NOTIFICATION_SHADE,
            ShieldPolicy.classifyThreat(SYSTEM_UI_PACKAGE, qsCls, qsVerdict),
        )

        val sbCls = "com.android.systemui.statusbar.StatusBarWindow"
        val sbVerdict = decide(pkg = SYSTEM_UI_PACKAGE, cls = sbCls)
        assertEquals(ShieldVerdict.BLOCK, sbVerdict)
        assertEquals(
            ShieldThreatAction.DISMISS_NOTIFICATION_SHADE,
            ShieldPolicy.classifyThreat(SYSTEM_UI_PACKAGE, sbCls, sbVerdict),
        )
    }

    @Test
    fun callActiveSuspendsShieldDuringEnforcement() {
        assertEquals(
            ShieldVerdict.SUSPEND,
            decide(
                pkg = "com.android.settings",
                sessionState = SessionState.RINGING,
                callActive = true,
            ),
        )
    }

    @Test
    fun audioCallModeMatchesInCallCommunicationAndRingtoneOnly() {
        assertTrue(isAudioCallModeActive(AudioManager.MODE_IN_CALL))
        assertTrue(isAudioCallModeActive(AudioManager.MODE_IN_COMMUNICATION))
        assertTrue(isAudioCallModeActive(AudioManager.MODE_RINGTONE))
        assertFalse(isAudioCallModeActive(AudioManager.MODE_NORMAL))
    }

    @Test
    fun autoReleaseAt1799999MsStillEnforces() {
        assertEquals(
            ShieldVerdict.BLOCK,
            decide(
                pkg = "com.android.settings",
                enforcementStartedAt = 1_000L,
                nowMs = 1_000L + 1_799_999L,
            ),
        )
    }

    @Test
    fun autoReleaseAt1800000MsReleasesShield() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(
                pkg = "com.android.settings",
                enforcementStartedAt = 1_000L,
                nowMs = 1_000L + 1_800_000L,
            ),
        )
    }

    @Test
    fun shieldDisabledAllowsSettingsAndUnknownPackages() {
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.android.settings", shieldEnabled = false),
        )
        assertEquals(
            ShieldVerdict.ALLOW,
            decide(pkg = "com.example.browser", shieldEnabled = false),
        )
    }

    @Test
    fun classifyThreatReturnsBringToFrontForBlockedAppAndNoneOtherwise() {
        assertEquals(
            ShieldThreatAction.BRING_RISEUP_TO_FRONT,
            ShieldPolicy.classifyThreat("com.android.settings", "Main", ShieldVerdict.BLOCK),
        )
        assertEquals(
            ShieldThreatAction.NONE,
            ShieldPolicy.classifyThreat("com.android.settings", "Main", ShieldVerdict.ALLOW),
        )
        assertEquals(
            ShieldThreatAction.NONE,
            ShieldPolicy.classifyThreat("com.android.settings", "Main", ShieldVerdict.SUSPEND),
        )
    }

    @Test
    fun coordinatorTestModeEnforcesForTwoMinutesThenTurnsOffAndStaysOff() {
        var now = 50_000L
        val logs = mutableListOf<String>()
        val coordinator = ShieldCoordinator(
            clockMillis = { now },
            logInfo = { logs += it },
        )

        coordinator.enableTestMode()
        assertTrue(coordinator.testModeActive.value)

        now = 50_000L + 119_999L
        assertEquals(
            ShieldVerdict.BLOCK,
            coordinator.evaluateWindow(
                pkg = "com.android.settings",
                cls = "com.android.settings.Settings",
                sessionState = SessionState.RINGING,
                callActive = false,
                env = defaultEnv,
            ),
        )
        assertTrue(coordinator.testModeActive.value)

        now = 50_000L + 120_000L
        assertEquals(
            ShieldVerdict.ALLOW,
            coordinator.evaluateWindow(
                pkg = "com.android.settings",
                cls = "com.android.settings.Settings",
                sessionState = SessionState.RINGING,
                callActive = false,
                env = defaultEnv,
            ),
        )
        assertFalse(coordinator.testModeActive.value)

        // Remains released on subsequent events during the same active session
        now = 50_000L + 125_000L
        assertEquals(
            ShieldVerdict.ALLOW,
            coordinator.evaluateWindow(
                pkg = "com.android.settings",
                cls = "com.android.settings.Settings",
                sessionState = SessionState.RINGING,
                callActive = false,
                env = defaultEnv,
            ),
        )
        assertTrue(logs.any { it.contains("expired") })
    }

    @Test
    fun interactionClockUpdatesTimestampInMemoryOnly() {
        InteractionClock.reset()
        assertEquals(0L, InteractionClock.lastInteractionAt)
        InteractionClock.recordInteraction(123_456_789L)
        assertEquals(123_456_789L, InteractionClock.lastInteractionAt)
        InteractionClock.reset()
        assertEquals(0L, InteractionClock.lastInteractionAt)
    }
}
