package com.riseup.alarm.ui.ringing

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.engine.SELF_TEST_ALARM_ID
import com.riseup.alarm.engine.TEST_ALARM_ID
import com.riseup.alarm.engine.canSnooze
import com.riseup.alarm.engine.missionCounterIndices
import com.riseup.alarm.engine.remainingSnoozes
import com.riseup.alarm.engine.shouldMuteOnMissionStart
import com.riseup.alarm.engine.MissionActivityClock
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.ui.home.formatAlarmTime
import com.riseup.alarm.ui.theme.RiseupColors
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val RINGING_GLOW_STATIC_ALPHA = 0.60f

fun shouldAnimateRingingGlow(reduceMotion: Boolean, isScreenVisible: Boolean): Boolean =
    !reduceMotion && isScreenVisible

fun ringingGlowColorPair(ringReason: RingReason, colors: RiseupColors): Pair<Color, Color> =
    if (ringReason == RingReason.RELAPSE) {
        colors.danger to colors.accent
    } else {
        colors.accent to colors.accentAlt
    }

@Composable
fun RingingScreen(
    session: AlarmSession,
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back while the alarm is ringing.
    }

    val colors = RiseupThemeTokens.colors
    val reduceMotion = RiseupThemeTokens.reduceMotion
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val testAlarmLabel = stringResource(R.string.ringing_test_alarm_label)
    val relapseLabel = stringResource(R.string.ringing_relapse_label)

    var isScreenVisible by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> isScreenVisible = true
                Lifecycle.Event.ON_STOP -> isScreenVisible = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
    var snoozing by remember { mutableStateOf(false) }
    var showEmergencySheet by remember { mutableStateOf(false) }
    var snoozeEnabled by remember(session.alarmId) { mutableStateOf(false) }
    var snoozeMinutes by remember(session.alarmId) { mutableIntStateOf(5) }
    var snoozeLimit by remember(session.alarmId) { mutableIntStateOf(3) }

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
                snoozeEnabled = alarm.snoozeEnabled
                snoozeMinutes = alarm.snoozeMinutes
                snoozeLimit = alarm.snoozeLimit
            }
        }
    }

    val showSnoozeButton = canSnooze(
        snoozeEnabled = snoozeEnabled,
        snoozeLimit = snoozeLimit,
        snoozeCount = session.snoozeCount,
    )
    val snoozesLeft = remainingSnoozes(
        snoozeLimit = snoozeLimit,
        snoozeCount = session.snoozeCount,
    )

    val (currentIndex, safeTotal) = remember(session.missionIndex, totalMissions) {
        missionCounterIndices(session.missionIndex, totalMissions)
    }
    val formattedTime = remember(displayHour, displayMinute, is24Hour) {
        formatAlarmTime(displayHour, displayMinute, is24Hour)
    }

    val (glowStart, glowEnd) = remember(session.ringReason, colors) {
        ringingGlowColorPair(session.ringReason, colors)
    }
    val glowBrush = remember(glowStart, glowEnd, colors.background) {
        Brush.radialGradient(
            colors = listOf(
                glowStart.copy(alpha = 0.72f),
                glowEnd.copy(alpha = 0.45f),
                colors.background.copy(alpha = 0f),
            ),
        )
    }
    val animateGlow = shouldAnimateRingingGlow(reduceMotion, isScreenVisible)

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
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (animateGlow) {
                AnimatedRingingGlowLayer(
                    brush = glowBrush,
                    modifier = Modifier.matchParentSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer { alpha = RINGING_GLOW_STATIC_ALPHA }
                        .background(brush = glowBrush),
                )
            }
            Column(
                modifier = Modifier.padding(
                    vertical = RiseupSpacing.Space32,
                    horizontal = RiseupSpacing.Space16,
                ),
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

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
        ) {
            Button(
                onClick = {
                    if (!starting && !snoozing) {
                        starting = true
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val alarm = if (session.alarmId > 0L) {
                                withContext(Dispatchers.IO) {
                                    AppContainer.alarmRepository.getById(session.alarmId)
                                }
                            } else {
                                null
                            }
                            val useMute = alarm != null && shouldMuteOnMissionStart(
                                muteDuringMission = alarm.muteDuringMission,
                                maxMuteCount = alarm.maxMuteCount,
                                currentMuteCount = session.muteCount,
                            )
                            MissionActivityClock.touch(now)
                            AppContainer.sessionRepository.apply(
                                SessionEvent.StartMissionAt(now = now, usedMute = useMute),
                            )
                            starting = false
                        }
                    }
                },
                enabled = !starting && !snoozing,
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
                    text = stringResource(R.string.ringing_start_mission),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            if (showSnoozeButton) {
                OutlinedButton(
                    onClick = {
                        if (!starting && !snoozing) {
                            snoozing = true
                            scope.launch {
                                AppContainer.snoozeCoordinator.snoozeCurrentAlarm(snoozeMinutes)
                                snoozing = false
                            }
                        }
                    },
                    enabled = !starting && !snoozing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.ringing_snooze_button, snoozeMinutes),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
                if (snoozesLeft != null) {
                    Text(
                        text = if (snoozesLeft == 1) {
                            stringResource(R.string.ringing_snooze_left_one)
                        } else {
                            stringResource(R.string.ringing_snooze_left_many, snoozesLeft)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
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

@Composable
private fun AnimatedRingingGlowLayer(
    brush: Brush,
    modifier: Modifier = Modifier,
) {
    val pulseTransition = rememberInfiniteTransition(label = "ringing_glow")
    val glowAlphaState = pulseTransition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.70f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_alpha",
    )
    Box(
        modifier = modifier
            .graphicsLayer { alpha = glowAlphaState.value }
            .background(brush = brush),
    )
}
