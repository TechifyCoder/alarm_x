package com.riseup.alarm.ui.ringing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.UserSettings
import com.riseup.alarm.engine.EMERGENCY_BEYOND_LIMIT_HOLD_MS
import com.riseup.alarm.engine.EmergencyHoldController
import com.riseup.alarm.engine.currentEmergencyMonthKey
import com.riseup.alarm.engine.executeTimelapseEmergencyExit
import com.riseup.alarm.engine.openEmergencyDialer
import com.riseup.alarm.engine.resolveEmergencyPassStatus
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.timelapse.TimelapseEncodeRuntime
import com.riseup.alarm.timelapse.TimelapseEncodeService
import com.riseup.alarm.timelapse.TimelapseRuntime
import com.riseup.alarm.timelapse.TimelapseService
import com.riseup.alarm.timelapse.scanFrameFiles
import com.riseup.alarm.timelapse.scanUnfinishedTimelapses
import com.riseup.alarm.ui.icons.ArrowBackOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TimelapseEmergencyExitScreen(
    session: com.riseup.alarm.session.AlarmSession,
    onBack: () -> Unit,
    onOpenEncode: () -> Unit,
    onDoneEmpty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val userSettings by AppContainer.settingsStore.settings.collectAsStateWithLifecycle(
        initialValue = UserSettings(),
    )
    val monthKey = remember { currentEmergencyMonthKey() }

    LaunchedEffect(monthKey) {
        AppContainer.settingsStore.syncEmergencyMonth(monthKey)
    }

    val passStatus = remember(userSettings, monthKey) {
        resolveEmergencyPassStatus(userSettings, monthKey)
    }
    val holdController = remember {
        EmergencyHoldController(requiredHoldMs = EMERGENCY_BEYOND_LIMIT_HOLD_MS)
    }

    var isHolding by remember(holdController) { mutableStateOf(false) }
    var holdProgress by remember(holdController) { mutableFloatStateOf(0f) }
    var elapsedSeconds by remember(holdController) { mutableIntStateOf(0) }
    var completing by remember { mutableStateOf(false) }
    var showEmptySummary by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }

    val showEmptyComplete = showEmptySummary || (
        session.state == SessionState.COMPLETED &&
            session.endReason == EndReason.EMERGENCY &&
            TimelapseEncodeRuntime.snapshot.collectAsStateWithLifecycle().value.sessionId.isBlank()
        )

    if (showEmptyComplete) {
        SessionCompleteSummaryContent(
            timelapseUri = session.timelapseUri,
            savedFilePath = "",
            busy = clearing,
            onDone = {
                if (!clearing) {
                    clearing = true
                    scope.launch {
                        AppContainer.sessionRepository.apply(SessionEvent.Clear)
                        clearing = false
                        onDoneEmpty()
                    }
                }
            },
            modifier = modifier,
        )
        return
    }

    LaunchedEffect(isHolding, holdController) {
        while (isHolding && !holdController.completed && !completing) {
            val finished = holdController.tick()
            holdProgress = holdController.progress
            elapsedSeconds = (holdController.elapsedMs / 1000L).toInt()
            if (finished) {
                isHolding = false
                completing = true
                scope.launch {
                    val result = executeTimelapseEmergencyExit(
                        settingsStore = AppContainer.settingsStore,
                        sessionRepository = AppContainer.sessionRepository,
                        abortMonitor = { AppContainer.monitorCoordinator.abortMonitorForEmergency() },
                        stopCapture = {
                            TimelapseService.stopCapture(context)
                            TimelapseRuntime.stopSession()
                        },
                        resolveSessionId = {
                            TimelapseRuntime.snapshot.value.sessionId.ifBlank {
                                scanUnfinishedTimelapses(context.filesDir).firstOrNull()?.sessionId.orEmpty()
                            }
                        },
                        hasFramesForSession = { sid ->
                            scanFrameFiles(File(context.filesDir, "timelapse/$sid")).isNotEmpty()
                        },
                        startEncode = { sid ->
                            TimelapseEncodeService.start(context, sid)
                        },
                        monthKey = monthKey,
                    )
                    completing = false
                    if (!result.isNullOrBlank()) {
                        onOpenEncode()
                    } else if (result != null) {
                        showEmptySummary = true
                    }
                }
                break
            }
            delay(32L)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space24),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space24),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        ) {
            IconButton(
                onClick = {
                    if (!completing) {
                        holdController.release()
                        isHolding = false
                        onBack()
                    }
                },
                enabled = !completing,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                ArrowBackOutlineIcon(tint = colors.textPrimary)
            }
            Text(
                text = stringResource(R.string.emergency_exit_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12)) {
            Text(
                text = stringResource(R.string.tl_emergency_hold_prompt),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            Text(
                text = if (!passStatus.beyondLimit) {
                    stringResource(
                        R.string.tl_emergency_passes_body,
                        passStatus.passesPerMonth,
                        passStatus.remaining,
                    )
                } else {
                    stringResource(R.string.emergency_exit_no_passes_body)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
            )
        }

        val ringTrackColor = colors.surfaceHigh
        val ringProgressColor = if (passStatus.beyondLimit) colors.danger else colors.onAccent
        val buttonContainer = if (isHolding) colors.surfaceHigh else colors.accent
        val buttonTextColor = if (isHolding) colors.textPrimary else colors.onAccent
        val activeArcColor = if (isHolding) {
            if (passStatus.beyondLimit) colors.danger else colors.accent
        } else {
            ringProgressColor
        }
        val totalSeconds = (EMERGENCY_BEYOND_LIMIT_HOLD_MS / 1000L).toInt()

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .pointerInput(holdController, completing) {
                    detectTapGestures(
                        onPress = {
                            if (!completing && !holdController.completed) {
                                holdController.startHold()
                                isHolding = true
                                holdProgress = 0f
                                elapsedSeconds = 0
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    if (!holdController.completed) {
                                        holdController.release()
                                        isHolding = false
                                        holdProgress = 0f
                                        elapsedSeconds = 0
                                    }
                                }
                            }
                        },
                    )
                },
            color = buttonContainer,
            shape = CircleShape,
            border = BorderStroke(
                width = 1.dp,
                color = if (passStatus.beyondLimit) colors.danger else colors.accent,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space12),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
            ) {
                Canvas(modifier = Modifier.size(32.dp)) {
                    val strokeWidth = 3.dp.toPx()
                    val inset = strokeWidth / 2f
                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                    val topLeft = Offset(inset, inset)
                    drawArc(
                        color = ringTrackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                    if (holdProgress > 0f) {
                        drawArc(
                            color = activeArcColor,
                            startAngle = -90f,
                            sweepAngle = 360f * holdProgress.coerceIn(0f, 1f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.emergency_hold_to_exit),
                    style = MaterialTheme.typography.bodyLarge,
                    color = buttonTextColor,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(
                        R.string.emergency_hold_seconds,
                        elapsedSeconds,
                        totalSeconds,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = buttonTextColor,
                )
            }
        }

        OutlinedButton(
            onClick = { openEmergencyDialer(context) },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp),
            shape = CircleShape,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Text(
                text = stringResource(R.string.emergency_call_number),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
        }
    }
}
