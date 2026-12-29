package com.riseup.alarm.ui.ringing

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.engine.ERROR_CLOCK_JUMP
import com.riseup.alarm.engine.PrepAlarmOptions
import com.riseup.alarm.engine.formatPrepCountdownMmSs
import com.riseup.alarm.engine.hasWallClockJumped
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MissionsDoneScreen(
    session: AlarmSession,
    onNavigateHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back while post-mission flow is active.
    }

    val colors = RiseupThemeTokens.colors
    val scope = rememberCoroutineScope()
    var options by remember(session.alarmId) { mutableStateOf<PrepAlarmOptions?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showEmergencySheet by remember { mutableStateOf(false) }
    var autoFinishedComplete by remember(session.alarmId) { mutableStateOf(false) }

    LaunchedEffect(session.alarmId, session.state, session.ringReason) {
        if (session.state == SessionState.MISSIONS_DONE && session.ringReason == RingReason.RELAPSE) {
            AppContainer.monitorCoordinator.returnFromRelapseMissionToMonitoring()
            return@LaunchedEffect
        }
        if (session.state == SessionState.MISSIONS_DONE && session.ringReason == RingReason.WAKE_CHECK) {
            AppContainer.wakeUpCheckFlowCoordinator.applyAfterPrep(session)
            return@LaunchedEffect
        }
        if (session.state == SessionState.MISSIONS_DONE && session.ringReason == RingReason.START_MISSED) {
            AppContainer.timelapseStartCoordinator.startTlWait()
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            AppContainer.prepTransitionCoordinator.loadOptionsForSession(session.alarmId)
        }
        options = loaded
        if (session.state == SessionState.MISSIONS_DONE &&
            loaded.prepMinutes == 0 &&
            !loaded.awakeMonitorEnabled &&
            !loaded.wakeUpCheckEnabled &&
            !loaded.timelapseEnabled
        ) {
            val finished = AppContainer.prepTransitionCoordinator.applyImmediateFinishIfNoPrepOrMonitor()
            if (finished) {
                autoFinishedComplete = true
            }
        }
    }

    val showCompleteCard = autoFinishedComplete ||
        (session.state == SessionState.COMPLETED && session.endReason == EndReason.DONE)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space32),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space24, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showCompleteCard) {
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
            val loadedOptions = options
            Text(
                text = stringResource(R.string.missions_done_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            if (loadedOptions != null) {
                Button(
                    onClick = {
                        if (!busy) {
                            busy = true
                            scope.launch {
                                val ok = AppContainer.prepTransitionCoordinator.startStudyingNow()
                                if (ok && !loadedOptions.awakeMonitorEnabled && !loadedOptions.wakeUpCheckEnabled) {
                                    AppContainer.sessionRepository.apply(SessionEvent.Clear)
                                    onNavigateHome()
                                }
                                busy = false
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
                        text = stringResource(R.string.missions_done_start_studying),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                if (loadedOptions.prepMinutes > 0) {
                    OutlinedButton(
                        onClick = {
                            if (!busy) {
                                busy = true
                                scope.launch {
                                    AppContainer.prepTransitionCoordinator.takePrepTime()
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp),
                        shape = CircleShape,
                        border = BorderStroke(width = 1.dp, color = colors.outline),
                    ) {
                        Text(
                            text = stringResource(R.string.missions_done_take_prep),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                    }
                }
            }
            EmergencyTextButton(onClick = { showEmergencySheet = true })
        }
    }

    EmergencyExitBottomSheet(
        visible = showEmergencySheet,
        onDismiss = { showEmergencySheet = false },
    )
}

@Composable
fun PrepScreen(
    session: AlarmSession,
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back while prep state is active.
    }

    val colors = RiseupThemeTokens.colors
    val scope = rememberCoroutineScope()
    var remainingMs by remember(session.prepEndsAt) {
        mutableLongStateOf((session.prepEndsAt - System.currentTimeMillis()).coerceAtLeast(0L))
    }
    var submitting by remember { mutableStateOf(false) }
    var showEmergencySheet by remember { mutableStateOf(false) }

    LaunchedEffect(session.prepEndsAt) {
        var prevWall = System.currentTimeMillis()
        var prevElapsed = SystemClock.elapsedRealtime()
        var clockJumpLogged = false
        while (true) {
            val nowWall = System.currentTimeMillis()
            val nowElapsed = SystemClock.elapsedRealtime()
            if (!clockJumpLogged && hasWallClockJumped(prevWall, prevElapsed, nowWall, nowElapsed)) {
                clockJumpLogged = true
                AppLog.log("E", "Prep", ERROR_CLOCK_JUMP)
            }
            prevWall = nowWall
            prevElapsed = nowElapsed

            val remaining = (session.prepEndsAt - nowWall).coerceAtLeast(0L)
            remainingMs = remaining
            if (remaining <= 0L) {
                scope.launch {
                    AppContainer.prepTransitionCoordinator.completePrep(
                        playChimeAndWake = true,
                        expectedPrepEndsAt = session.prepEndsAt,
                    )
                }
                break
            }
            delay(1_000L)
        }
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
        Text(
            text = formatPrepCountdownMmSs(remainingMs),
            style = MaterialTheme.typography.displayLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.prep_body_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textMuted,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = {
                if (!submitting) {
                    submitting = true
                    scope.launch {
                        AppContainer.prepTransitionCoordinator.completePrep(
                            playChimeAndWake = false,
                            expectedPrepEndsAt = session.prepEndsAt,
                        )
                        submitting = false
                    }
                }
            },
            enabled = !submitting,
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
                text = stringResource(R.string.prep_button_ready),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        EmergencyTextButton(onClick = { showEmergencySheet = true })
    }

    EmergencyExitBottomSheet(
        visible = showEmergencySheet,
        onDismiss = { showEmergencySheet = false },
    )
}
