package com.riseup.alarm.ui.navigation

import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import com.riseup.alarm.R
import kotlinx.serialization.Serializable

object RiseupRoutes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val EDIT = "edit/{alarmId?}"
    const val SETTINGS = "settings"
    const val DIAGNOSTICS = "diagnostics"
    const val SENSOR_LAB = "sensor_lab"
    const val PHOTO_LAB = "photo_lab"
    const val RELIABILITY = "reliability"
    const val SETUP_WIZARD = "setup_wizard"
    const val SHIELD_GUIDE = "shield_guide"
    const val RINGING = "ringing"
    const val SNOOZED = "snoozed"
    const val MISSION_PLACEHOLDER = "mission_placeholder"
    const val MISSIONS_DONE = "missions_done"
    const val PREP = "prep"
    const val MONITOR_PLACEHOLDER = "monitor_placeholder"
    const val WAKEUP_CHECK = "wakeup_check"
    const val WAKE_WAIT = "wake_wait"
    const val WAKE_CHECK_PROMPT = "wake_check_prompt"
    const val TIMELAPSE_SETUP = "timelapse_setup"
    const val STUDY_STAND = "study_stand"
    const val TIMELAPSE_ENCODE = "timelapse_encode"
    const val TIMELAPSE_EMERGENCY_EXIT = "timelapse_emergency_exit"
}

@Serializable
data object OnboardingRoute : NavKey

@Serializable
data object HomeRoute : NavKey

@Serializable
data class EditRoute(val alarmId: String? = null) : NavKey

@Serializable
data object SettingsRoute : NavKey

@Serializable
data object DiagnosticsRoute : NavKey

@Serializable
data object SensorLabRoute : NavKey

@Serializable
data object PhotoLabRoute : NavKey

@Serializable
data object ReliabilityRoute : NavKey

@Serializable
data class SetupWizardRoute(val startAtFirstMissingCritical: Boolean = false) : NavKey

@Serializable
data object ShieldGuideRoute : NavKey

@Serializable
data object RingingRoute : NavKey

@Serializable
data object SnoozedRoute : NavKey

@Serializable
data object MissionPlaceholderRoute : NavKey

@Serializable
data object MissionsDoneRoute : NavKey

@Serializable
data object PrepRoute : NavKey

@Serializable
data object MonitorPlaceholderRoute : NavKey

@Serializable
data object WakeupCheckRoute : NavKey

@Serializable
data object WakeWaitRoute : NavKey

@Serializable
data object WakeCheckPromptRoute : NavKey

@Serializable
data object TimelapseSetupRoute : NavKey

@Serializable
data object StudyStandRoute : NavKey

@Serializable
data object TimelapseEncodeRoute : NavKey

@Serializable
data object TimelapseEmergencyExitRoute : NavKey

enum class RiseupTab(
    val route: NavKey,
    @param:StringRes val labelRes: Int,
) {
    Alarms(route = HomeRoute, labelRes = R.string.nav_alarms),
    Settings(route = SettingsRoute, labelRes = R.string.nav_settings),
}
