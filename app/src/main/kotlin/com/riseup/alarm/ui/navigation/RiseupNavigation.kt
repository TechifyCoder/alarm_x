package com.riseup.alarm.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.engine.TimelapseStartNotifier
import com.riseup.alarm.engine.WakeWaitAndCheckNotifier
import com.riseup.alarm.missions.MissionHostScreen
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.MonitorMode
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.timelapse.TimelapseEncodeRuntime
import com.riseup.alarm.timelapse.TimelapseEncodeStatus
import com.riseup.alarm.timelapse.TimelapseRuntime
import com.riseup.alarm.ui.edit.EditAlarmScreen
import com.riseup.alarm.ui.home.ExactAlarmDeniedDialog
import com.riseup.alarm.ui.home.HomeScreen
import com.riseup.alarm.ui.home.rememberAddAlarmWithNotificationFlow
import com.riseup.alarm.ui.icons.AlarmOutlineIcon
import com.riseup.alarm.ui.icons.SettingsOutlineIcon
import com.riseup.alarm.ui.ringing.MissionsDoneScreen
import com.riseup.alarm.ui.ringing.MonitorStatusScreen
import com.riseup.alarm.ui.ringing.PrepScreen
import com.riseup.alarm.ui.ringing.RingingScreen
import com.riseup.alarm.ui.ringing.SnoozedScreen
import com.riseup.alarm.ui.ringing.StudyStandScreen
import com.riseup.alarm.ui.ringing.TimelapseEmergencyExitScreen
import com.riseup.alarm.ui.ringing.TimelapseEncodeScreen
import com.riseup.alarm.ui.ringing.TimelapseSetupScreen
import com.riseup.alarm.ui.ringing.WakeCheckPromptScreen
import com.riseup.alarm.ui.ringing.WakeWaitScreen
import com.riseup.alarm.ui.ringing.WakeupCheckScreen
import com.riseup.alarm.ui.screens.OnboardingScreen
import com.riseup.alarm.ui.settings.DiagnosticsScreen
import com.riseup.alarm.ui.settings.PhotoLabScreen
import com.riseup.alarm.ui.settings.ReliabilityScreen
import com.riseup.alarm.ui.settings.SensorLabScreen
import com.riseup.alarm.ui.settings.SettingsScreen
import com.riseup.alarm.ui.settings.ShieldGuideScreen
import com.riseup.alarm.ui.setup.SetupWizardScreen
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.launch

@Composable
fun RiseupNavigation(
    startRoute: NavKey = HomeRoute,
) {
    val colors = RiseupThemeTokens.colors
    val scope = rememberCoroutineScope()
    val backStack = rememberNavBackStack(startRoute)
    val currentRoute = backStack.lastOrNull()
    val showBottomBar = currentRoute == HomeRoute || currentRoute == SettingsRoute
    val exactAlarmDenied by AppContainer.realAlarmScheduler.exactAlarmDenied.collectAsStateWithLifecycle()
    val session by AppContainer.sessionRepository.session.collectAsStateWithLifecycle()
    val activeWakeupCheck by AppContainer.wakeupCheckCoordinator.activeCheck.collectAsStateWithLifecycle()
    val timelapseSnap by TimelapseRuntime.snapshot.collectAsStateWithLifecycle()
    val encodeSnap by TimelapseEncodeRuntime.snapshot.collectAsStateWithLifecycle()
    val addAlarmWithPermission = rememberAddAlarmWithNotificationFlow(
        onProceed = { backStack.add(EditRoute(alarmId = null)) },
    )

    val context = androidx.compose.ui.platform.LocalContext.current

    val settingsAllowedRoutes = setOf<NavKey>(
        SettingsRoute,
        TimelapseEmergencyExitRoute,
        DiagnosticsRoute,
        SensorLabRoute,
        PhotoLabRoute,
        ReliabilityRoute,
        ShieldGuideRoute,
    )

    LaunchedEffect(session.state) {
        if (session.state != SessionState.WAKE_WAIT) {
            WakeWaitAndCheckNotifier.cancelWakeWaitNotification(context)
        }
        if (session.state != SessionState.WAKE_CHECK) {
            WakeWaitAndCheckNotifier.cancelWakeCheckNotification(context)
        }
        if (session.state != SessionState.TL_START) {
            TimelapseStartNotifier.cancelNotification(context)
        }
        when (session.state) {
            SessionState.RINGING -> {
                if (backStack.lastOrNull() != RingingRoute) {
                    backStack.clear()
                    backStack.add(RingingRoute)
                }
            }
            SessionState.SNOOZED -> {
                if (backStack.lastOrNull() != SnoozedRoute) {
                    backStack.clear()
                    backStack.add(SnoozedRoute)
                }
            }
            SessionState.MISSION -> {
                if (backStack.lastOrNull() != MissionPlaceholderRoute) {
                    backStack.clear()
                    backStack.add(MissionPlaceholderRoute)
                }
            }
            SessionState.MISSIONS_DONE -> {
                if (backStack.lastOrNull() != MissionsDoneRoute) {
                    backStack.clear()
                    backStack.add(MissionsDoneRoute)
                }
            }
            SessionState.PREP -> {
                if (backStack.lastOrNull() != PrepRoute) {
                    backStack.clear()
                    backStack.add(PrepRoute)
                }
            }
            SessionState.MONITORING -> {
                if (activeWakeupCheck != null) {
                    if (backStack.lastOrNull() != WakeupCheckRoute) {
                        backStack.clear()
                        backStack.add(WakeupCheckRoute)
                    }
                } else if (session.monitorMode == MonitorMode.STAND) {
                    if (backStack.lastOrNull() !in settingsAllowedRoutes) {
                        val target = when {
                            timelapseSnap.setupPending -> TimelapseSetupRoute
                            else -> StudyStandRoute
                        }
                        if (backStack.lastOrNull() != target) {
                            backStack.clear()
                            backStack.add(target)
                        }
                    }
                } else if (backStack.lastOrNull() !in settingsAllowedRoutes && backStack.lastOrNull() != MonitorPlaceholderRoute) {
                    backStack.clear()
                    backStack.add(MonitorPlaceholderRoute)
                }
            }
            SessionState.WAKE_WAIT -> {
                if (backStack.lastOrNull() != WakeWaitRoute) {
                    backStack.clear()
                    backStack.add(WakeWaitRoute)
                }
            }
            SessionState.WAKE_CHECK -> {
                if (backStack.lastOrNull() != WakeCheckPromptRoute) {
                    backStack.clear()
                    backStack.add(WakeCheckPromptRoute)
                }
            }
            SessionState.TL_START -> {
                if (backStack.lastOrNull() != TimelapseSetupRoute) {
                    backStack.clear()
                    backStack.add(TimelapseSetupRoute)
                }
            }
            SessionState.IDLE,
            SessionState.COMPLETED,
            SessionState.INTERRUPTED,
            -> {
                val last = backStack.lastOrNull()
                val keepCompleteScreen = (
                    last == MissionsDoneRoute ||
                        last == MonitorPlaceholderRoute ||
                        last == TimelapseEncodeRoute ||
                        last == TimelapseEmergencyExitRoute
                    ) &&
                    session.state == SessionState.COMPLETED &&
                    (session.endReason == EndReason.DONE || session.endReason == EndReason.EMERGENCY)
                if (encodeSnap.status != TimelapseEncodeStatus.IDLE &&
                    (last == StudyStandRoute || last == TimelapseEmergencyExitRoute)
                ) {
                    backStack.clear()
                    backStack.add(TimelapseEncodeRoute)
                } else if (!keepCompleteScreen && (
                        last == RingingRoute ||
                            last == SnoozedRoute ||
                            last == WakeWaitRoute ||
                            last == WakeCheckPromptRoute ||
                            last == MissionPlaceholderRoute ||
                            last == MissionsDoneRoute ||
                            last == PrepRoute ||
                            last == MonitorPlaceholderRoute ||
                            last == StudyStandRoute ||
                            last == TimelapseSetupRoute ||
                            last == TimelapseEncodeRoute ||
                            last == TimelapseEmergencyExitRoute ||
                            last == WakeupCheckRoute
                        )
                ) {
                    backStack.clear()
                    backStack.add(HomeRoute)
                }
            }
        }
    }

    LaunchedEffect(encodeSnap.status) {
        if (encodeSnap.status != TimelapseEncodeStatus.IDLE &&
            backStack.lastOrNull() != TimelapseEncodeRoute
        ) {
            backStack.add(TimelapseEncodeRoute)
        }
    }

    LaunchedEffect(timelapseSnap.setupPending, timelapseSnap.isRecording, timelapseSnap.openStudyStandRequested, timelapseSnap.isTestMode, session.state, session.monitorMode) {
        if (timelapseSnap.openStudyStandRequested && backStack.lastOrNull() != StudyStandRoute) {
            backStack.clear()
            backStack.add(StudyStandRoute)
        } else if (session.state == SessionState.MONITORING &&
            session.monitorMode == MonitorMode.STAND &&
            activeWakeupCheck == null &&
            backStack.lastOrNull() !in settingsAllowedRoutes
        ) {
            val target = when {
                timelapseSnap.setupPending -> TimelapseSetupRoute
                else -> StudyStandRoute
            }
            if (backStack.lastOrNull() != target) {
                backStack.clear()
                backStack.add(target)
            }
        }
    }

    LaunchedEffect(activeWakeupCheck, session.state) {
        if (session.state == SessionState.MONITORING) {
            if (activeWakeupCheck != null && backStack.lastOrNull() != WakeupCheckRoute) {
                backStack.clear()
                backStack.add(WakeupCheckRoute)
            } else if (activeWakeupCheck == null && backStack.lastOrNull() == WakeupCheckRoute) {
                backStack.clear()
                backStack.add(MonitorPlaceholderRoute)
            }
        }
    }

    ExactAlarmDeniedDialog(
        visible = exactAlarmDenied,
        onDismiss = { AppContainer.realAlarmScheduler.dismissExactAlarmDenied() },
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.background,
        bottomBar = {
            if (showBottomBar) {
                RiseupBottomBar(
                    currentRoute = currentRoute,
                    onSelectTab = { tab ->
                        if (currentRoute != tab.route) {
                            when (tab) {
                                RiseupTab.Alarms -> {
                                    backStack.clear()
                                    if (session.state == SessionState.MONITORING && session.monitorMode == MonitorMode.STAND) {
                                        backStack.add(StudyStandRoute)
                                    } else {
                                        backStack.add(HomeRoute)
                                    }
                                }
                                RiseupTab.Settings -> {
                                    if (backStack.firstOrNull() != HomeRoute) {
                                        backStack.clear()
                                        backStack.add(HomeRoute)
                                    }
                                    backStack.removeAll { it == SettingsRoute }
                                    backStack.add(SettingsRoute)
                                }
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        NavDisplay(
            backStack = backStack,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            onBack = {
                val last = backStack.lastOrNull()
                if (last != RingingRoute &&
                    last != WakeCheckPromptRoute &&
                    last != MissionPlaceholderRoute &&
                    last != MissionsDoneRoute &&
                    last != PrepRoute &&
                    last != MonitorPlaceholderRoute &&
                    last != StudyStandRoute &&
                    last != WakeupCheckRoute &&
                    !(last == TimelapseSetupRoute && !timelapseSnap.isTestMode) &&
                    backStack.size > 1
                ) {
                    backStack.removeLastOrNull()
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            entryProvider = entryProvider {
                entry<OnboardingRoute> {
                    OnboardingScreen(
                        onFinished = {
                            backStack.clear()
                            backStack.add(HomeRoute)
                            backStack.add(SetupWizardRoute(startAtFirstMissingCritical = false))
                        },
                        onOpenShieldGuide = {
                            backStack.clear()
                            backStack.add(HomeRoute)
                            backStack.add(ShieldGuideRoute)
                        },
                        onOpenReliability = {
                            backStack.clear()
                            backStack.add(HomeRoute)
                            backStack.add(ReliabilityRoute)
                        },
                    )
                }
                entry<HomeRoute> {
                    HomeScreen(
                        onAddAlarm = addAlarmWithPermission,
                        onEditAlarm = { id -> backStack.add(EditRoute(alarmId = id.toString())) },
                        onOpenReliability = { backStack.add(SetupWizardRoute(startAtFirstMissingCritical = false)) },
                        onOpenSetupWizard = { firstMissing ->
                            backStack.add(SetupWizardRoute(startAtFirstMissingCritical = firstMissing))
                        },
                    )
                }
                entry<EditRoute> { key ->
                    EditAlarmScreen(
                        alarmId = key.alarmId?.toLongOrNull(),
                        onBack = {
                            if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                        },
                        onOpenReliability = {
                            backStack.add(SetupWizardRoute(startAtFirstMissingCritical = true))
                        },
                    )
                }
                entry<SettingsRoute> {
                    SettingsScreen(
                        onOpenDiagnostics = { backStack.add(DiagnosticsRoute) },
                        onOpenSensorLab = { backStack.add(SensorLabRoute) },
                        onOpenPhotoLab = { backStack.add(PhotoLabRoute) },
                        onOpenReliability = { backStack.add(ReliabilityRoute) },
                        onOpenTimelapseTest = {
                            TimelapseRuntime.beginOneMinuteTest("test_${System.currentTimeMillis()}")
                            backStack.add(TimelapseSetupRoute)
                        },
                        onOpenTimelapseEmergencyExit = {
                            backStack.add(TimelapseEmergencyExitRoute)
                        },
                    )
                }
                entry<ReliabilityRoute> {
                    ReliabilityScreen(
                        onBack = {
                            if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                        },
                        onOpenShieldGuide = { backStack.add(ShieldGuideRoute) },
                        onOpenSetupWizard = {
                            backStack.add(SetupWizardRoute(startAtFirstMissingCritical = false))
                        },
                    )
                }
                entry<SetupWizardRoute> { key ->
                    SetupWizardScreen(
                        startAtFirstMissingCritical = key.startAtFirstMissingCritical,
                        onClose = {
                            if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            } else {
                                backStack.clear()
                                backStack.add(HomeRoute)
                            }
                        },
                    )
                }
                entry<ShieldGuideRoute> {
                    ShieldGuideScreen(
                        onBack = {
                            if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                        },
                    )
                }
                entry<DiagnosticsRoute> {
                    DiagnosticsScreen(
                        onBack = {
                            if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                        },
                    )
                }
                entry<SensorLabRoute> {
                    SensorLabScreen(
                        onBack = {
                            if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                        },
                    )
                }
                entry<PhotoLabRoute> {
                    PhotoLabScreen(
                        onBack = {
                            if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                        },
                    )
                }
                entry<RingingRoute> {
                    RingingScreen(session = session)
                }
                entry<SnoozedRoute> {
                    SnoozedScreen(session = session)
                }
                entry<MissionPlaceholderRoute> {
                    MissionHostScreen(session = session)
                }
                entry<MissionsDoneRoute> {
                    MissionsDoneScreen(
                        session = session,
                        onNavigateHome = {
                            backStack.clear()
                            backStack.add(HomeRoute)
                        },
                    )
                }
                entry<PrepRoute> {
                    PrepScreen(session = session)
                }
                entry<MonitorPlaceholderRoute> {
                    MonitorStatusScreen(
                        session = session,
                        onNavigateHome = {
                            backStack.clear()
                            backStack.add(HomeRoute)
                        },
                    )
                }
                entry<WakeupCheckRoute> {
                    WakeupCheckScreen()
                }
                entry<WakeWaitRoute> {
                    WakeWaitScreen(session = session)
                }
                entry<WakeCheckPromptRoute> {
                    WakeCheckPromptScreen(session = session)
                }
                entry<TimelapseSetupRoute> {
                    TimelapseSetupScreen(
                        session = session,
                        isTestMode = timelapseSnap.isTestMode,
                        onStartCapture = {
                            if (backStack.lastOrNull() != StudyStandRoute) {
                                backStack.add(StudyStandRoute)
                            }
                        },
                        onFallbackToScreen = {
                            if (session.state == SessionState.MONITORING) {
                                backStack.clear()
                                backStack.add(MonitorPlaceholderRoute)
                            } else if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                        },
                    )
                }
                entry<StudyStandRoute> {
                    StudyStandScreen(
                        session = session,
                        onOpenSettings = {
                            if (backStack.lastOrNull() != SettingsRoute) {
                                backStack.add(SettingsRoute)
                            }
                        },
                    )
                }
                entry<TimelapseEmergencyExitRoute> {
                    TimelapseEmergencyExitScreen(
                        session = session,
                        onBack = {
                            if (backStack.size > 1) {
                                backStack.removeLastOrNull()
                            }
                        },
                        onOpenEncode = {
                            if (backStack.lastOrNull() != TimelapseEncodeRoute) {
                                backStack.clear()
                                backStack.add(TimelapseEncodeRoute)
                            }
                        },
                        onDoneEmpty = {
                            backStack.clear()
                            backStack.add(HomeRoute)
                        },
                    )
                }
                entry<TimelapseEncodeRoute> {
                    TimelapseEncodeScreen(
                        session = session,
                        onDone = {
                            TimelapseEncodeRuntime.reset()
                            if (session.state == SessionState.MONITORING) {
                                backStack.clear()
                                backStack.add(MonitorPlaceholderRoute)
                            } else {
                                if (session.state == SessionState.COMPLETED ||
                                    session.state == SessionState.INTERRUPTED
                                ) {
                                    scope.launch {
                                        AppContainer.sessionRepository.apply(SessionEvent.Clear)
                                    }
                                }
                                backStack.clear()
                                backStack.add(HomeRoute)
                            }
                        },
                    )
                }
            },
        )
    }
}

@Composable
private fun RiseupBottomBar(
    currentRoute: NavKey?,
    onSelectTab: (RiseupTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 1.dp, color = colors.outline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space8),
                horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            ) {
                RiseupTab.entries.forEach { tab ->
                    val selected = currentRoute == tab.route
                    val label = stringResource(tab.labelRes)
                    val iconTint = if (selected) colors.onAccent else colors.textMuted
                    val labelColor = if (selected) colors.textPrimary else colors.textMuted
                    val indicatorColor = if (selected) colors.accent else colors.surface

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 56.dp)
                            .clip(MaterialTheme.shapes.small)
                            .selectable(
                                selected = selected,
                                onClick = { onSelectTab(tab) },
                                role = Role.Tab,
                            )
                            .padding(vertical = RiseupSpacing.Space8, horizontal = RiseupSpacing.Space8),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .background(indicatorColor)
                                .padding(
                                    horizontal = RiseupSpacing.Space16,
                                    vertical = RiseupSpacing.Space4,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (tab) {
                                RiseupTab.Alarms -> AlarmOutlineIcon(tint = iconTint)
                                RiseupTab.Settings -> SettingsOutlineIcon(tint = iconTint)
                            }
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = labelColor,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
