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
import androidx.compose.runtime.derivedStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.R
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.formatLockUntilTime
import com.riseup.alarm.ui.icons.MathsOutlineIcon
import com.riseup.alarm.ui.icons.PhotoOutlineIcon
import com.riseup.alarm.ui.icons.QrOutlineIcon
import java.time.ZoneId
import com.riseup.alarm.ui.icons.RunningOutlineIcon
import com.riseup.alarm.ui.icons.SquatsOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import com.riseup.alarm.ui.theme.RiseupTypeScale
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun HeroNextAlarmCardHost(
    heroTimerStateFlow: StateFlow<HeroTimerState>,
    is24Hour: Boolean,
    modifier: Modifier = Modifier,
) {
    val heroState by heroTimerStateFlow.collectAsStateWithLifecycle()
    HeroNextAlarmCard(
        nextTriggerMillis = heroState.nextTriggerMillis,
        nextAlarm = heroState.nextAlarm,
        nowMillis = heroState.nowMillis,
        is24Hour = is24Hour,
        modifier = modifier,
    )
}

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
    val countdownParts by remember(nextTriggerMillis, nowMillis) {
        derivedStateOf {
            nextTriggerMillis?.let { classifyCountdown(it - nowMillis) }
        }
    }
    val formattedNextTime by remember(nextAlarm?.hour, nextAlarm?.minute, is24Hour) {
        derivedStateOf {
            nextAlarm?.let { formatAlarmTime(it.hour, it.minute, is24Hour) }
        }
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
            if (countdownParts == null || nextAlarm == null || formattedNextTime == null) {
                Text(
                    text = stringResource(R.string.hero_no_alarm),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onAccent,
                )
            } else {
                val countdown = localizedCountdown(countdownParts!!)
                Text(
                    text = stringResource(R.string.hero_countdown_in, countdown),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onAccent,
                )
                Text(
                    text = formattedNextTime!!,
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
private fun localizedCountdown(parts: CountdownFormat): String =
    when (parts) {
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
    alarm: AlarmCardUiModel,
    is24Hour: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDuplicate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    var menuExpanded by remember { mutableStateOf(false) }
    val formattedTime by remember(alarm.hour, alarm.minute, is24Hour) {
        derivedStateOf { formatAlarmTime(alarm.hour, alarm.minute, is24Hour) }
    }
    val repeatSummary = localizedRepeatSummary(alarm.repeatDaysMask)
    val subtitle by remember(repeatSummary, alarm.label) {
        derivedStateOf {
            if (alarm.label.isNotBlank()) "$repeatSummary · ${alarm.label}" else repeatSummary
        }
    }
    val switchDesc = stringResource(R.string.alarm_switch_description, formattedTime)
    val timeColor = if (alarm.enabled) colors.textPrimary else colors.textMuted
    val iconTint = if (alarm.enabled) colors.accent else colors.textMuted

    Box(modifier = modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 88.dp)
                .clip(MaterialTheme.shapes.medium)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { menuExpanded = true },
                ),
            color = colors.surface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(RiseupSpacing.Space16),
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
                        style = RiseupTypeScale.TimeLarge,
                        color = timeColor,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textMuted,
                    )
                    if (alarm.lockedUntilMillis != null) {
                        val lockTime = remember(alarm.lockedUntilMillis, is24Hour) {
                            formatLockUntilTime(alarm.lockedUntilMillis, ZoneId.systemDefault(), is24Hour)
                        }
                        Surface(
                            color = colors.surfaceHigh,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(width = 1.dp, color = colors.outline),
                            modifier = Modifier.padding(top = RiseupSpacing.Space4),
                        ) {
                            Text(
                                text = stringResource(R.string.alarm_locked_chip, lockTime),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                                modifier = Modifier.padding(
                                    horizontal = RiseupSpacing.Space8,
                                    vertical = RiseupSpacing.Space4,
                                ),
                            )
                        }
                    }
                    if (alarm.missions.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                            modifier = Modifier.padding(top = RiseupSpacing.Space4),
                        ) {
                            alarm.missions.forEach { mission ->
                                val descRes = when (mission) {
                                    is MissionConfig.Maths -> R.string.mission_maths
                                    is MissionConfig.Squats -> R.string.mission_squats
                                    is MissionConfig.Running -> R.string.mission_running
                                    is MissionConfig.Qr -> R.string.mission_qr
                                    is MissionConfig.Photo -> R.string.mission_photo
                                }
                                val desc = stringResource(descRes)
                                val iconModifier = Modifier.semantics { contentDescription = desc }
                                when (mission) {
                                    is MissionConfig.Maths -> MathsOutlineIcon(tint = iconTint, modifier = iconModifier)
                                    is MissionConfig.Squats -> SquatsOutlineIcon(tint = iconTint, modifier = iconModifier)
                                    is MissionConfig.Running -> RunningOutlineIcon(tint = iconTint, modifier = iconModifier)
                                    is MissionConfig.Qr -> QrOutlineIcon(tint = iconTint, modifier = iconModifier)
                                    is MissionConfig.Photo -> PhotoOutlineIcon(tint = iconTint, modifier = iconModifier)
                                }
                            }
                        }
                    }
                }
                Switch(
                    checked = alarm.enabled,
                    onCheckedChange = onToggle,
                    enabled = alarm.lockedUntilMillis == null,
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

@Composable
private fun localizedRepeatSummary(repeatDaysMask: Int): String =
    when (val summary = classifyRepeatSummary(repeatDaysMask)) {
        RepeatSummary.Once -> stringResource(R.string.alarm_once)
        RepeatSummary.EveryDay -> stringResource(R.string.repeat_every_day)
        RepeatSummary.Weekdays -> stringResource(R.string.repeat_weekdays)
        is RepeatSummary.Days -> {
            val resIds = listOf(
                R.string.repeat_short_mon,
                R.string.repeat_short_tue,
                R.string.repeat_short_wed,
                R.string.repeat_short_thu,
                R.string.repeat_short_fri,
                R.string.repeat_short_sat,
                R.string.repeat_short_sun,
            )
            val labels = ArrayList<String>(summary.dayIndices.size)
            for (index in summary.dayIndices) {
                labels.add(stringResource(resIds[index]))
            }
            labels.joinToString(separator = " ")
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
                    .defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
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
                modifier = Modifier.defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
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
