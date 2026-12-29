package com.riseup.alarm.ui.ringing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppConfig
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.engine.MonitorPrefs
import com.riseup.alarm.engine.formatMonitorDurationHhMmSs
import com.riseup.alarm.engine.resolveEffectiveMonitorMinutes
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.shield.AccessibilityInspector
import com.riseup.alarm.timelapse.TimelapseEncodeRuntime
import com.riseup.alarm.timelapse.TimelapseRuntime
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonitorStatusScreen(
    session: AlarmSession,
    onNavigateHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back while monitoring session is active.
    }

    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val monitorPrefs by AppContainer.monitorStateStore.prefs.collectAsStateWithLifecycle(
        initialValue = MonitorPrefs(),
    )
    val timelapseSnap by TimelapseRuntime.snapshot.collectAsStateWithLifecycle()
    val encodeSnap by TimelapseEncodeRuntime.snapshot.collectAsStateWithLifecycle()

    var shieldEnabled by remember { mutableStateOf(AccessibilityInspector.isShieldEnabled(context)) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showEmergencySheet by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context) {
        shieldEnabled = AccessibilityInspector.isShieldEnabled(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                shieldEnabled = AccessibilityInspector.isShieldEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(session.monitorEndsAt, session.state) {
        while (session.state == SessionState.MONITORING) {
            nowMillis = System.currentTimeMillis()
            if (session.monitorEndsAt > 0L && nowMillis >= session.monitorEndsAt) {
                AppContainer.monitorCoordinator.onMonitorEndFired(session.monitorEndsAt)
                break
            }
            delay(1_000L)
        }
    }

    val showComplete = session.state == SessionState.COMPLETED && session.endReason == EndReason.DONE

    if (showComplete) {
        SessionCompleteSummaryContent(
            timelapseUri = session.timelapseUri.ifBlank { encodeSnap.encodedUri },
            savedFilePath = encodeSnap.savedFilePath,
            busy = busy,
            onDone = {
                if (!busy) {
                    busy = true
                    TimelapseEncodeRuntime.reset()
                    scope.launch {
                        AppContainer.sessionRepository.apply(SessionEvent.Clear)
                        busy = false
                        onNavigateHome()
                    }
                }
            },
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space32),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space24, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showComplete) {
            Text(
                text = stringResource(R.string.missions_done_session_complete),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            AppContainer.sessionRepository.apply(SessionEvent.Clear)
                            busy = false
                            onNavigateHome()
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
            ) {
                Text(
                    text = stringResource(R.string.action_done),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else {
            val endsAt = session.monitorEndsAt
            val totalDurationMs = when {
                monitorPrefs.monitorStartedAtMillis > 0L && endsAt > monitorPrefs.monitorStartedAtMillis ->
                    endsAt - monitorPrefs.monitorStartedAtMillis
                else -> resolveEffectiveMonitorMinutes(
                    monitorPrefs.monitorOverrideMin,
                    monitorPrefs.studySessionLengthMin,
                ) * 60_000L
            }
            val remainingMs = (endsAt - nowMillis).coerceAtLeast(0L)

            Text(
                text = stringResource(R.string.monitor_status_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(RiseupSpacing.Space24),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
                ) {
                    Text(
                        text = stringResource(
                            R.string.monitor_status_progress,
                            formatMonitorDurationHhMmSs(remainingMs),
                            formatMonitorDurationHhMmSs(totalDurationMs),
                        ),
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    ) {
                        Surface(
                            color = colors.surfaceHigh,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(width = 1.dp, color = colors.success),
                        ) {
                            Text(
                                text = stringResource(R.string.monitor_chip_awake),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.success,
                                modifier = Modifier.padding(
                                    horizontal = RiseupSpacing.Space12,
                                    vertical = RiseupSpacing.Space4,
                                ),
                            )
                        }
                        if (!shieldEnabled) {
                            Surface(
                                color = colors.surfaceHigh,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(width = 1.dp, color = colors.danger),
                            ) {
                                Text(
                                    text = stringResource(R.string.monitor_chip_reduced_protection),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.danger,
                                    modifier = Modifier.padding(
                                        horizontal = RiseupSpacing.Space12,
                                        vertical = RiseupSpacing.Space4,
                                    ),
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.monitor_screen_off_limit, monitorPrefs.screenOffLimitMin),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textMuted,
                        textAlign = TextAlign.Center,
                    )
                    if (timelapseSnap.cameraFallbackMessageVisible) {
                        Text(
                            text = stringResource(
                                if (timelapseSnap.cameraFallbackIsError) {
                                    R.string.tl_start_camera_not_working
                                } else {
                                    R.string.timelapse_camera_fallback
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.danger,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            DebugMonitorFinishAction()
            EmergencyTextButton(onClick = { showEmergencySheet = true })
        }
    }

    EmergencyExitBottomSheet(
        visible = showEmergencySheet,
        onDismiss = { showEmergencySheet = false },
    )
}
