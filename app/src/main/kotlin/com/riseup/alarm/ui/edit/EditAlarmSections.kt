package com.riseup.alarm.ui.edit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.riseup.alarm.AppConfig
import com.riseup.alarm.R
import com.riseup.alarm.data.NON_TIMELAPSE_PREP_MAX_MINUTES
import com.riseup.alarm.data.MAX_ALARM_LABEL_LENGTH
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.RunningMode
import com.riseup.alarm.ui.icons.ChevronDownOutlineIcon
import com.riseup.alarm.ui.icons.ChevronRightOutlineIcon
import com.riseup.alarm.ui.icons.ChevronUpOutlineIcon
import com.riseup.alarm.ui.icons.TrashOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlin.math.roundToInt

@Composable
internal fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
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
                .padding(RiseupSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            content()
        }
    }
}

@Composable
internal fun ValidationBanner(
    message: String,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.danger,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onAccent,
            modifier = Modifier.padding(
                horizontal = RiseupSpacing.Space12,
                vertical = RiseupSpacing.Space8,
            ),
        )
    }
}

@Composable
internal fun LockedBanner(
    message: String,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surfaceHigh,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(width = 1.dp, color = colors.danger),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier.padding(
                horizontal = RiseupSpacing.Space16,
                vertical = RiseupSpacing.Space12,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeSection(
    timePickerState: TimePickerState,
    useKeypadInput: Boolean,
    onToggleInputMode: () -> Unit,
    errorMessage: String?,
    enabled: Boolean = true,
) {
    val colors = RiseupThemeTokens.colors
    val pickerColors = TimePickerDefaults.colors(
        clockDialColor = colors.surfaceHigh,
        clockDialSelectedContentColor = colors.onAccent,
        clockDialUnselectedContentColor = colors.textPrimary,
        selectorColor = colors.accent,
        containerColor = colors.surface,
        periodSelectorBorderColor = colors.outline,
        periodSelectorSelectedContainerColor = colors.accent,
        periodSelectorSelectedContentColor = colors.onAccent,
        periodSelectorUnselectedContainerColor = colors.surface,
        periodSelectorUnselectedContentColor = colors.textPrimary,
        timeSelectorSelectedContainerColor = colors.accent,
        timeSelectorSelectedContentColor = colors.onAccent,
        timeSelectorUnselectedContainerColor = colors.surfaceHigh,
        timeSelectorUnselectedContentColor = colors.textPrimary,
    )

    SectionCard(title = stringResource(R.string.section_time)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center,
        ) {
            if (useKeypadInput) {
                TimeInput(
                    state = timePickerState,
                    colors = pickerColors,
                )
            } else {
                TimePicker(
                    state = timePickerState,
                    colors = pickerColors,
                )
            }
        }
        TextButton(
            onClick = onToggleInputMode,
            enabled = enabled,
            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            shape = MaterialTheme.shapes.small,
        ) {
            Text(
                text = stringResource(
                    if (useKeypadInput) R.string.action_use_clock else R.string.action_use_keypad,
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
        }
        if (errorMessage != null) {
            ValidationBanner(message = errorMessage)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RepeatSection(
    repeatDaysMask: Int,
    onToggleDay: (Int) -> Unit,
    onSelectMask: (Int) -> Unit,
    enabled: Boolean = true,
) {
    val colors = RiseupThemeTokens.colors
    val dayLabels = listOf(
        R.string.day_mon,
        R.string.day_tue,
        R.string.day_wed,
        R.string.day_thu,
        R.string.day_fri,
        R.string.day_sat,
        R.string.day_sun,
    )
    SectionCard(title = stringResource(R.string.section_repeat)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        ) {
            SelectableChip(
                text = stringResource(R.string.repeat_weekdays),
                selected = repeatDaysMask == WEEKDAYS_MASK,
                onClick = { onSelectMask(WEEKDAYS_MASK) },
                enabled = enabled,
            )
            SelectableChip(
                text = stringResource(R.string.repeat_every_day),
                selected = repeatDaysMask == EVERY_DAY_MASK,
                onClick = { onSelectMask(EVERY_DAY_MASK) },
                enabled = enabled,
            )
            SelectableChip(
                text = stringResource(R.string.repeat_once),
                selected = repeatDaysMask == ONCE_MASK,
                onClick = { onSelectMask(ONCE_MASK) },
                enabled = enabled,
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        ) {
            dayLabels.forEachIndexed { index, labelRes ->
                val selected = (repeatDaysMask and (1 shl index)) != 0
                Surface(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .clickable(enabled = enabled) { onToggleDay(index) },
                    color = if (selected) colors.accent else colors.surfaceHigh,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (selected) colors.accent else colors.outline,
                    ),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = RiseupSpacing.Space8),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) colors.onAccent else colors.textPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SelectableChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, onClick = onClick),
        color = if (selected) colors.accent else colors.surfaceHigh,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) colors.accent else colors.outline,
        ),
    ) {
        Box(
            modifier = Modifier.padding(
                horizontal = RiseupSpacing.Space16,
                vertical = RiseupSpacing.Space12,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.onAccent else colors.textPrimary,
            )
        }
    }
}

@Composable
internal fun LabelSection(
    label: String,
    onLabelChange: (String) -> Unit,
    errorMessage: String?,
    enabled: Boolean = true,
) {
    val colors = RiseupThemeTokens.colors
    SectionCard(title = stringResource(R.string.section_label)) {
        OutlinedTextField(
            value = label,
            onValueChange = onLabelChange,
            enabled = enabled,
            readOnly = !enabled,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            placeholder = {
                Text(
                    text = stringResource(R.string.label_placeholder),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
            },
            supportingText = {
                Text(
                    text = stringResource(R.string.label_counter, label.length, MAX_ALARM_LABEL_LENGTH),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                )
            },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.outline,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary,
                cursorColor = colors.textPrimary,
            ),
        )
        if (errorMessage != null) {
            ValidationBanner(message = errorMessage)
        }
    }
}

@Composable
internal fun MissionsSection(
    missions: List<MissionConfig>,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onAddClick: () -> Unit,
    errorMessage: String?,
    enabled: Boolean = true,
    onTryQr: (MissionConfig.Qr) -> Unit = {},
) {
    val colors = RiseupThemeTokens.colors
    SectionCard(title = stringResource(R.string.section_missions)) {
        if (missions.isEmpty()) {
            Text(
                text = stringResource(R.string.mission_empty_hint),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
            )
        } else {
            missions.forEachIndexed { index, mission ->
                MissionRow(
                    mission = mission,
                    canMoveUp = enabled && index > 0,
                    canMoveDown = enabled && index < missions.lastIndex,
                    canRemove = enabled,
                    onMoveUp = { onMoveUp(index) },
                    onMoveDown = { onMoveDown(index) },
                    onRemove = { onRemove(index) },
                    onTryQr = if (mission is MissionConfig.Qr && mission.codeHash.isNotBlank()) {
                        { onTryQr(mission) }
                    } else {
                        null
                    },
                )
            }
        }

        OutlinedButton(
            onClick = onAddClick,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp),
            shape = CircleShape,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Text(
                text = stringResource(R.string.action_add_mission),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
        }

        if (errorMessage != null) {
            ValidationBanner(message = errorMessage)
        }
    }
}

@Composable
private fun MissionRow(
    mission: MissionConfig,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canRemove: Boolean = true,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onTryQr: (() -> Unit)? = null,
) {
    val colors = RiseupThemeTokens.colors
    val summary = localizedMissionSummary(mission)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceHigh,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(RiseupSpacing.Space12),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
        ) {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        ChevronUpOutlineIcon(
                            tint = if (canMoveUp) colors.textPrimary else colors.textMuted,
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = canMoveDown,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        ChevronDownOutlineIcon(
                            tint = if (canMoveDown) colors.textPrimary else colors.textMuted,
                        )
                    }
                    IconButton(
                        onClick = onRemove,
                        enabled = canRemove,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        TrashOutlineIcon(tint = if (canRemove) colors.textPrimary else colors.textMuted)
                    }
                }
                if (onTryQr != null) {
                    TextButton(
                        onClick = onTryQr,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.qr_try_it),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.accent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun localizedMissionSummary(mission: MissionConfig): String = when (mission) {
    is MissionConfig.Maths -> {
        val diffLabel = stringResource(
            when (mission.difficulty) {
                MathsDifficulty.EASY -> R.string.difficulty_easy
                MathsDifficulty.MEDIUM -> R.string.difficulty_medium
                MathsDifficulty.HARD -> R.string.difficulty_hard
                MathsDifficulty.EXTREME -> R.string.difficulty_extreme
            },
        )
        if (mission.count == 1) {
            stringResource(R.string.summary_maths_one, diffLabel, mission.count)
        } else {
            stringResource(R.string.summary_maths_many, diffLabel, mission.count)
        }
    }
    is MissionConfig.Squats -> stringResource(R.string.summary_squats, mission.reps)
    is MissionConfig.Running -> when (mission.mode) {
        RunningMode.STRAIGHT -> stringResource(R.string.summary_running_straight, mission.targetMeters)
        RunningMode.SPOT -> stringResource(R.string.summary_running_spot, mission.targetSteps)
    }
    is MissionConfig.Qr -> stringResource(
        R.string.summary_qr,
        mission.label.ifBlank { stringResource(R.string.qr_default_label) },
    )
    is MissionConfig.Photo -> stringResource(
        R.string.summary_photo,
        mission.label.ifBlank { stringResource(R.string.photo_default_label) },
    )
}

@Composable
internal fun AfterWakeupSection(
    prepMinutes: Int,
    onPrepMinutesChange: (Int) -> Unit,
    awakeMonitorEnabled: Boolean,
    onAwakeMonitorChange: (Boolean) -> Unit,
    errorMessage: String?,
    timelapseEnabled: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = RiseupThemeTokens.colors
    val minPrep = if (timelapseEnabled) AppConfig.TL_PREP_MIN else 0
    val maxPrep = if (timelapseEnabled) AppConfig.PREP_MAX_MINUTES else NON_TIMELAPSE_PREP_MAX_MINUTES
    val clampedPrep = prepMinutes.coerceIn(minPrep, maxPrep)
    SectionCard(title = stringResource(R.string.section_after_wakeup)) {
        Text(
            text = if (clampedPrep == 0 && !timelapseEnabled) {
                stringResource(R.string.prep_time_none)
            } else {
                stringResource(R.string.prep_time_minutes, clampedPrep)
            },
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
        )
        if (timelapseEnabled) {
            Text(
                text = stringResource(R.string.prep_helper_timelapse),
                style = MaterialTheme.typography.labelMedium,
                color = colors.textMuted,
            )
        }
        Slider(
            value = clampedPrep.toFloat(),
            onValueChange = { onPrepMinutesChange(it.roundToInt()) },
            enabled = enabled,
            valueRange = minPrep.toFloat()..maxPrep.toFloat(),
            steps = (maxPrep - minPrep - 1).coerceAtLeast(0),
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.surfaceHigh,
            ),
        )
        SwitchRow(
            label = stringResource(R.string.awake_monitor_label),
            checked = awakeMonitorEnabled,
            onCheckedChange = onAwakeMonitorChange,
            enabled = enabled,
        )
        if (errorMessage != null) {
            ValidationBanner(message = errorMessage)
        }
    }
}

@Composable
internal fun SoundSection(
    ringtoneTitle: String,
    onPickRingtone: () -> Unit,
    rampVolume: Boolean,
    onRampVolumeChange: (Boolean) -> Unit,
    vibrate: Boolean,
    onVibrateChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val colors = RiseupThemeTokens.colors
    SectionCard(title = stringResource(R.string.section_sound)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = enabled, onClick = onPickRingtone)
                .padding(vertical = RiseupSpacing.Space8),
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
                    text = stringResource(R.string.ringtone_label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = ringtoneTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                )
            }
            ChevronRightOutlineIcon(tint = colors.textMuted)
        }
        HorizontalDivider(thickness = 1.dp, color = colors.outline)
        SwitchRow(
            label = stringResource(R.string.gradual_volume_label),
            checked = rampVolume,
            onCheckedChange = onRampVolumeChange,
            enabled = enabled,
        )
        SwitchRow(
            label = stringResource(R.string.vibrate_label),
            checked = vibrate,
            onCheckedChange = onVibrateChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val colors = RiseupThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier
                .weight(1f)
                .padding(end = RiseupSpacing.Space12),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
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

@Composable
internal fun EditLoadingSkeleton() {
    val colors = RiseupThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(RiseupSpacing.Space24),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
    ) {
        repeat(3) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Column(
                    modifier = Modifier.padding(RiseupSpacing.Space16),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.4f)
                            .height(24.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(colors.surfaceHigh),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.8f)
                            .height(16.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(colors.surfaceHigh),
                    )
                }
            }
        }
    }
}
