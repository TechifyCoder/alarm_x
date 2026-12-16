package com.riseup.alarm.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens

@Composable
internal fun HeroNextAlarmCard(
    nextTriggerMillis: Long?,
    nextAlarm: Alarm?,
    nowMillis: Long,
    is24Hour: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val gradient = remember(colors.accent, colors.accentAlt) {
        Brush.linearGradient(colors = listOf(colors.accent, colors.accentAlt))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(brush = gradient)
            .padding(RiseupSpacing.Space24),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8)) {
            Text(
                text = stringResource(R.string.hero_next_alarm),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onAccent,
            )
            if (nextTriggerMillis == null || nextAlarm == null) {
                Text(
                    text = stringResource(R.string.hero_no_alarm),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onAccent,
                )
            } else {
                val countdown = localizedCountdown(nextTriggerMillis - nowMillis)
                Text(
                    text = stringResource(R.string.hero_countdown_in, countdown),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onAccent,
                )
                val formattedTime = formatAlarmTime(nextAlarm.hour, nextAlarm.minute, is24Hour)
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onAccent,
                )
                if (nextAlarm.label.isNotBlank()) {
                    Text(
                        text = nextAlarm.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onAccent,
                    )
                }
            }
        }
    }
}

@Composable
private fun localizedCountdown(remainingMs: Long): String =
    when (val parts = classifyCountdown(remainingMs)) {
        CountdownFormat.LessThanOneMinute -> stringResource(R.string.countdown_less_than_min)
        is CountdownFormat.Minutes -> stringResource(R.string.countdown_minutes, parts.minutes)
        is CountdownFormat.HoursMinutes ->
            stringResource(R.string.countdown_hours_minutes, parts.hours, parts.minutes)
        is CountdownFormat.DaysHours ->
            stringResource(R.string.countdown_days_hours, parts.days, parts.hours)
    }

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun AlarmCard(
    alarm: Alarm,
    is24Hour: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDuplicate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    var menuExpanded by remember { mutableStateOf(false) }
    val missions = remember(alarm.missionsJson) { decodeMissions(alarm.missionsJson) }
    val formattedTime = remember(alarm.hour, alarm.minute, is24Hour) {
        formatAlarmTime(alarm.hour, alarm.minute, is24Hour)
    }
    val switchDesc = stringResource(R.string.alarm_switch_description, formattedTime)

    Box(modifier = modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { menuExpanded = true },
                ),
            color = colors.surface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(RiseupSpacing.Space16),
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = RiseupSpacing.Space12),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                    ) {
                        Text(
                            text = formattedTime,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary,
                        )
                        if (alarm.label.isNotBlank()) {
                            Text(
                                text = alarm.label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textMuted,
                            )
                        }
                    }
                    Switch(
                        checked = alarm.enabled,
                        onCheckedChange = onToggle,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = switchDesc },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onAccent,
                            checkedTrackColor = colors.accent,
                            checkedBorderColor = colors.accent,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.surfaceHigh,
                            uncheckedBorderColor = colors.outline,
                        ),
                    )
                }

                DayDotsRow(repeatDaysMask = alarm.repeatDaysMask)

                if (missions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    ) {
                        missions.forEach { mission ->
                            val labelRes = when (mission) {
                                is MissionConfig.Maths -> R.string.mission_maths
                                is MissionConfig.Squats -> R.string.mission_squats
                                is MissionConfig.Running -> R.string.mission_running
                            }
                            Surface(
                                color = colors.surfaceHigh,
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.textPrimary,
                                    modifier = Modifier.padding(
                                        horizontal = RiseupSpacing.Space12,
                                        vertical = RiseupSpacing.Space4,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            containerColor = colors.surfaceHigh,
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.action_duplicate),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                },
                onClick = {
                    menuExpanded = false
                    onDuplicate()
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayDotsRow(repeatDaysMask: Int) {
    val colors = RiseupThemeTokens.colors
    if (repeatDaysMask == 0) {
        Text(
            text = stringResource(R.string.alarm_once),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textMuted,
        )
        return
    }

    val dayLabels = listOf(
        R.string.day_mon,
        R.string.day_tue,
        R.string.day_wed,
        R.string.day_thu,
        R.string.day_fri,
        R.string.day_sat,
        R.string.day_sun,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
    ) {
        dayLabels.forEachIndexed { index, labelRes ->
            val active = (repeatDaysMask and (1 shl index)) != 0
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 24.dp, minHeight = 24.dp)
                    .clip(CircleShape)
                    .background(if (active) colors.accent else colors.surfaceHigh)
                    .padding(horizontal = RiseupSpacing.Space4, vertical = RiseupSpacing.Space4),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) colors.onAccent else colors.textMuted,
                )
            }
        }
    }
}

@Composable
internal fun LoadingSkeletonCards(modifier: Modifier = Modifier) {
    val colors = RiseupThemeTokens.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
    ) {
        repeat(3) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(RiseupSpacing.Space16),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.35f)
                            .height(24.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(colors.surfaceHigh),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.60f)
                            .height(16.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(colors.surfaceHigh),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.45f)
                            .height(16.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(colors.surfaceHigh),
                    )
                }
            }
        }
    }
}

@Composable
internal fun EmptyAlarmsCard(
    onAddAlarm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(RiseupSpacing.Space24),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
        ) {
            Text(
                text = stringResource(R.string.empty_alarms_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            Text(
                text = stringResource(R.string.empty_alarms_body),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
            )
            Button(
                onClick = onAddAlarm,
                modifier = Modifier
                    .padding(top = RiseupSpacing.Space4)
                    .defaultMinSize(minHeight = 48.dp),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
            ) {
                Text(
                    text = stringResource(R.string.fab_add_alarm),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}

@Composable
internal fun ErrorAlarmsCard(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(RiseupSpacing.Space24),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
        ) {
            Text(
                text = stringResource(R.string.error_load_alarms),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            Button(
                onClick = onRetry,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
            ) {
                Text(
                    text = stringResource(R.string.action_try_again),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}
