package com.riseup.alarm.missions

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.engine.MISSION_TIMEOUT_DANGER_THRESHOLD_MS
import com.riseup.alarm.engine.MissionUiBus
import com.riseup.alarm.engine.missionCounterIndices
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.ui.ringing.EmergencyExitBottomSheet
import com.riseup.alarm.ui.ringing.EmergencyTextButton
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.delay

@Composable
fun MissionHostScreen(
    session: AlarmSession,
    modifier: Modifier = Modifier,
    viewModel: MissionHostViewModel = viewModel(
        factory = MissionHostViewModel.factory(
            alarmRepository = AppContainer.alarmRepository,
            sessionRepository = AppContainer.sessionRepository,
            onRelapseCompleted = {
                AppContainer.monitorCoordinator.returnFromRelapseMissionToMonitoring()
            },
            onWakeCheckMissionCompleted = {
                AppContainer.wakeUpCheckFlowCoordinator.applyAfterPrep()
            },
        ),
    ),
) {
    BackHandler {
        // Consume back while missions are active.
    }

    val colors = RiseupThemeTokens.colors
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val deadlineMs by MissionUiBus.deadlineMs.collectAsStateWithLifecycle()
    val timeoutDurationMs by MissionUiBus.timeoutDurationMs.collectAsStateWithLifecycle()
    val isMuted by MissionUiBus.isMuted.collectAsStateWithLifecycle()
    val muteLimitExhausted by MissionUiBus.muteLimitExhausted.collectAsStateWithLifecycle()
    val timeoutMessageVisible by MissionUiBus.timeoutMessageVisible.collectAsStateWithLifecycle()
    val timeoutGeneration by MissionUiBus.timeoutGeneration.collectAsStateWithLifecycle()
    var showEmergencySheet by remember { mutableStateOf(false) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(deadlineMs) {
        while (deadlineMs > 0L) {
            nowMillis = System.currentTimeMillis()
            delay(250L)
        }
    }

    LaunchedEffect(session.alarmId, session.ringReason, session.missionIndex, session.missionProgressJson) {
        viewModel.bindSession(session)
    }

    val (displayCurrent, displayTotal) = missionCounterIndices(
        missionIndex = uiState.missionIndex,
        totalMissions = uiState.totalMissions,
    )
    val remainingMs = if (deadlineMs > 0L) (deadlineMs - nowMillis).coerceAtLeast(0L) else timeoutDurationMs
    val progressFraction = (remainingMs.toFloat() / timeoutDurationMs.coerceAtLeast(1_000L).toFloat()).coerceIn(0f, 1f)
    val inDangerWindow = deadlineMs > 0L && remainingMs <= MISSION_TIMEOUT_DANGER_THRESHOLD_MS

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space24),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        ) {
            Text(
                text = stringResource(R.string.ringing_mission_progress, displayCurrent, displayTotal),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceHigh),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(if (inDangerWindow) colors.danger else colors.accent),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(displayTotal) { index ->
                    val completedOrCurrent = index <= uiState.missionIndex
                    Box(
                        modifier = Modifier
                            .width(if (index == uiState.missionIndex) 24.dp else 8.dp)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(if (completedOrCurrent) colors.accent else colors.surfaceHigh),
                    )
                }
            }
            if (isMuted) {
                Text(
                    text = stringResource(R.string.mission_sound_paused),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                    textAlign = TextAlign.Center,
                )
            } else if (muteLimitExhausted) {
                Text(
                    text = stringResource(R.string.mission_no_mutes_left),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.danger,
                    textAlign = TextAlign.Center,
                )
            }
            if (timeoutMessageVisible) {
                Surface(
                    color = colors.danger,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = stringResource(R.string.mission_time_up_restarted),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onAccent,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(
                            horizontal = RiseupSpacing.Space12,
                            vertical = RiseupSpacing.Space8,
                        ),
                    )
                }
            }
        }

        val currentMission = uiState.currentMission
        if (!uiState.isLoading && currentMission != null) {
            key(session.alarmId, uiState.missionIndex, timeoutGeneration) {
                val runner = MissionRegistry.runnerFor(currentMission)
                runner(
                    currentMission,
                    if (session.missionProgressJson.isEmpty()) "" else uiState.startProgressJson,
                    viewModel::onProgress,
                    viewModel::onComplete,
                )
            }
        }

        EmergencyTextButton(onClick = { showEmergencySheet = true })
    }

    EmergencyExitBottomSheet(
        visible = showEmergencySheet,
        onDismiss = { showEmergencySheet = false },
    )
}
