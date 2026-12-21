package com.riseup.alarm.ui.ringing

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.engine.WAKE_CHECK_SECONDS
import com.riseup.alarm.engine.canAcceptWakeCheckTap
import com.riseup.alarm.engine.formatWakeCheckSeconds
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WakeCheckPromptScreen(
    session: AlarmSession,
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back during the 100-second Wake Up Check.
    }

    val colors = RiseupThemeTokens.colors
    val scope = rememberCoroutineScope()
    val screenOpenedElapsedMs = remember(session.wakeCheckDeadline) { SystemClock.elapsedRealtime() }
    val totalWindowMs = WAKE_CHECK_SECONDS.toLong() * 1_000L

    var remainingMs by remember(session.wakeCheckDeadline) {
        mutableLongStateOf((session.wakeCheckDeadline - System.currentTimeMillis()).coerceAtLeast(0L))
    }
    var submitting by remember { mutableStateOf(false) }
    var timeUp by remember(session.wakeCheckDeadline) { mutableStateOf(false) }
    var showEmergencySheet by remember { mutableStateOf(false) }

    LaunchedEffect(session.wakeCheckDeadline) {
        while (session.wakeCheckDeadline > 0L) {
            val remaining = (session.wakeCheckDeadline - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMs = remaining
            if (remaining <= 0L) {
                timeUp = true
                AppContainer.wakeUpCheckFlowCoordinator.onWakeCheckDeadlineExpired(
                    session.wakeCheckDeadline,
                )
                break
            }
            delay(200L)
        }
    }

    val progressFraction = (remainingMs.toFloat() / totalWindowMs.toFloat()).coerceIn(0f, 1f)
    val secondsLeft = formatWakeCheckSeconds(remainingMs)
    val urgent = remainingMs <= 15_000L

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
            text = stringResource(R.string.wake_check_screen_title),
            style = MaterialTheme.typography.displayLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceHigh),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(if (urgent) colors.danger else colors.accent),
                )
            }
            Text(
                text = if (timeUp) {
                    stringResource(R.string.wake_check_time_up)
                } else {
                    stringResource(R.string.wake_check_seconds_format, secondsLeft)
                },
                style = MaterialTheme.typography.titleLarge,
                color = if (timeUp || urgent) colors.danger else colors.textPrimary,
                textAlign = TextAlign.Center,
            )
        }
        Button(
            onClick = {
                val nowElapsed = SystemClock.elapsedRealtime()
                if (!timeUp && canAcceptWakeCheckTap(screenOpenedElapsedMs, nowElapsed, submitting)) {
                    submitting = true
                    scope.launch {
                        val confirmed = AppContainer.wakeUpCheckFlowCoordinator.confirmAwake()
                        if (!confirmed) {
                            submitting = false
                        }
                    }
                }
            },
            enabled = !submitting && !timeUp,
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
                text = stringResource(R.string.wake_check_confirm_button),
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
