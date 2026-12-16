package com.riseup.alarm.ui.ringing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.riseup.alarm.R
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens

@Composable
fun MissionsDoneScreen(
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back while session post-mission state is active.
    }
    EnforcedPostMissionShell(
        title = stringResource(R.string.title_missions_done),
        modifier = modifier,
    )
}

@Composable
fun PrepScreen(
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back while prep state is active.
    }
    EnforcedPostMissionShell(
        title = stringResource(R.string.title_prep),
        modifier = modifier,
    )
}

@Composable
private fun EnforcedPostMissionShell(
    title: String,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    var showEmergencySheet by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space32),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space24, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
        )
        EmergencyTextButton(onClick = { showEmergencySheet = true })
    }

    EmergencyExitBottomSheet(
        visible = showEmergencySheet,
        onDismiss = { showEmergencySheet = false },
    )
}
