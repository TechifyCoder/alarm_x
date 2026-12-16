package com.riseup.alarm.shield

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShieldWindowFilterTest {

    @Test
    fun ignoresUnfocusedLauncherAndIdleSystemBars_whileCatchingRealThreats() {
        // Cached/background Xiaomi HyperOS launcher windows while Riseup is focused must be ignored.
        assertFalse(shouldInspectShieldWindow(1, false, "com.miui.home", "com.miui.home.launcher.Launcher"))
        assertFalse(shouldInspectShieldWindow(1, false, "com.mi.globalminusscreen", "android.widget.FrameLayout"))

        // Idle permanent StatusBar / NavigationBar windows must be ignored when unfocused.
        assertFalse(shouldInspectShieldWindow(3, false, "com.android.systemui", "android.widget.FrameLayout"))
        assertFalse(shouldInspectShieldWindow(3, false, "com.android.systemui", "com.android.systemui.statusbar.StatusBar"))

        // Actually focused external app (Home / Settings) must be inspected.
        assertTrue(shouldInspectShieldWindow(1, true, "com.miui.home", "com.miui.home.launcher.Launcher"))
        assertTrue(shouldInspectShieldWindow(1, true, "com.android.settings", "com.android.settings.Settings"))

        // Expanded shade, QuickSettings, Recents, Overview, and GlobalActions power menu must be inspected.
        assertTrue(shouldInspectShieldWindow(3, true, "com.android.systemui", "android.widget.FrameLayout"))
        assertTrue(shouldInspectShieldWindow(3, false, "com.android.systemui", "com.android.systemui.shade.NotificationShadeWindowView"))
        assertTrue(shouldInspectShieldWindow(3, false, "com.android.systemui", "com.android.systemui.qs.QuickSettings"))
        assertTrue(shouldInspectShieldWindow(3, false, "android", "com.android.server.policy.GlobalActionsDialog"))
        assertTrue(shouldInspectShieldWindow(3, false, "com.miui.home", "com.miui.home.recents.RecentsActivity"))
    }
}
