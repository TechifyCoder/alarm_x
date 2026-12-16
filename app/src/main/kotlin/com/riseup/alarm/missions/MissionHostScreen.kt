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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.engine.missionCounterIndices
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.ui.ringing.EmergencyExitBottomSheet
import com.riseup.alarm.ui.ringing.EmergencyTextButton
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens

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
        ),
    ),
) {
    BackHandler {
        // Consume back while missions are active.
    }

    val colors = RiseupThemeTokens.colors
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showEmergencySheet by remember { mutableStateOf(false) }

    LaunchedEffect(session.alarmId, session.ringReason, session.missionIndex, session.missionProgressJson) {
        viewModel.bindSession(session)
    }

    val (displayCurrent, displayTotal) = missionCounterIndices(
        missionIndex = uiState.missionIndex,
        totalMissions = uiState.totalMissions,
    )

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
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        ) {
            Text(
                text = stringResource(R.string.ringing_mission_progress, displayCurrent, displayTotal),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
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
        }

        val currentMission = uiState.currentMission
        if (!uiState.isLoading && currentMission != null) {
            key(session.alarmId, uiState.missionIndex) {
                val runner = MissionRegistry.runnerFor(currentMission)
                runner(
                    currentMission,
                    uiState.startProgressJson,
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
