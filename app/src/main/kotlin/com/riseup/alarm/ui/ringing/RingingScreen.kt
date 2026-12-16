package com.riseup.alarm.ui.ringing

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.engine.SELF_TEST_ALARM_ID
import com.riseup.alarm.engine.TEST_ALARM_ID
import com.riseup.alarm.engine.missionCounterIndices
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.ui.home.formatAlarmTime
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RingingScreen(
    session: AlarmSession,
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back while the alarm is ringing.
    }

    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val testAlarmLabel = stringResource(R.string.ringing_test_alarm_label)
    val relapseLabel = stringResource(R.string.ringing_relapse_label)

    var label by remember(session.alarmId, session.ringReason) {
        mutableStateOf(
            when {
                session.ringReason == RingReason.RELAPSE -> relapseLabel
                session.alarmId == TEST_ALARM_ID || session.alarmId == SELF_TEST_ALARM_ID -> testAlarmLabel
                else -> ""
            },
        )
    }
    var totalMissions by remember(session.alarmId) { mutableIntStateOf(1) }
    var displayHour by remember(session.alarmId, session.firedAt) {
        val local = Instant.ofEpochMilli(
            if (session.firedAt > 0L) session.firedAt else System.currentTimeMillis(),
        ).atZone(ZoneId.systemDefault())
        mutableIntStateOf(local.hour)
    }
    var displayMinute by remember(session.alarmId, session.firedAt) {
        val local = Instant.ofEpochMilli(
            if (session.firedAt > 0L) session.firedAt else System.currentTimeMillis(),
        ).atZone(ZoneId.systemDefault())
        mutableIntStateOf(local.minute)
    }
    var starting by remember { mutableStateOf(false) }
    var showEmergencySheet by remember { mutableStateOf(false) }

    LaunchedEffect(session.alarmId, session.ringReason) {
        if (session.alarmId > 0L) {
            val alarm = withContext(Dispatchers.IO) {
                AppContainer.alarmRepository.getById(session.alarmId)
            }
            if (alarm != null) {
                if (session.ringReason != RingReason.RELAPSE) {
                    label = alarm.label
                }
                displayHour = alarm.hour
                displayMinute = alarm.minute
                totalMissions = decodeMissions(alarm.missionsJson).size.coerceAtLeast(1)
            }
        }
    }

    val (currentIndex, safeTotal) = missionCounterIndices(session.missionIndex, totalMissions)
    val formattedTime = formatAlarmTime(displayHour, displayMinute, is24Hour)

    val pulseTransition = rememberInfiniteTransition(label = "ringing_glow")
    val glowStrength by pulseTransition.animateFloat(
        initialValue = 0.20f,
        targetValue = 0.36f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_strength",
    )

    val glowBrush = Brush.radialGradient(
        colors = listOf(
            colors.accentAlt.copy(alpha = glowStrength),
            colors.danger.copy(alpha = glowStrength * 0.7f),
            colors.background.copy(alpha = 0f),
        ),
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space32),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space24, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(brush = glowBrush)
                .padding(vertical = RiseupSpacing.Space32, horizontal = RiseupSpacing.Space16),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            ) {
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.displayLarge,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                if (label.isNotBlank()) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.ringing_mission_progress, currentIndex, safeTotal),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )

        Button(
            onClick = {
                if (!starting) {
                    starting = true
                    scope.launch {
                        AppContainer.sessionRepository.apply(SessionEvent.StartMission)
                        starting = false
                    }
                }
            },
            enabled = !starting,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp),
            shape = MaterialTheme.shapes.small,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
        ) {
            Text(
                text = stringResource(R.string.ringing_start_mission),
                style = MaterialTheme.typography.bodyLarge,
            )
        }

        Text(
            text = stringResource(R.string.ringing_locked_caption),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textMuted,
            textAlign = TextAlign.Center,
        )

        EmergencyTextButton(onClick = { showEmergencySheet = true })
    }

    EmergencyExitBottomSheet(
        visible = showEmergencySheet,
        onDismiss = { showEmergencySheet = false },
    )
}
