package com.riseup.alarm.ui.edit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.data.AUTO_DISMISS_MIN_RANGE
import com.riseup.alarm.data.EXTRA_LOUD_AFTER_SEC_RANGE
import com.riseup.alarm.data.MAX_MUTE_COUNT_RANGE
import com.riseup.alarm.data.MISSION_TIMEOUT_SEC_RANGE
import com.riseup.alarm.data.PRE_RING_LOCK_OPTIONS
import com.riseup.alarm.data.RAMP_SECONDS_RANGE
import com.riseup.alarm.data.SNOOZE_LIMIT_RANGE
import com.riseup.alarm.data.SNOOZE_MINUTES_RANGE
import com.riseup.alarm.data.WAKE_UP_CHECK_WAIT_OPTIONS
import com.riseup.alarm.ui.icons.ChevronRightOutlineIcon
import com.riseup.alarm.ui.icons.MinusOutlineIcon
import com.riseup.alarm.ui.icons.PlusOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens

object AdvancedSheetKeys {
    const val EXTRA_LOUD = "extra_loud"
    const val LABEL_VOICE = "label_voice"
    const val AUTO_DISMISS = "auto_dismiss"
    const val RAMP = "ramp"
    const val MISSION_TIMEOUT = "mission_timeout"
    const val MUTE_MISSION = "mute_mission"
    const val SNOOZE = "snooze"
    const val PRE_RING_LOCK = "pre_ring_lock"
    const val WAKE_UP_CHECK = "wake_up_check"
    const val TIMELAPSE = "timelapse"
}

@Composable
internal fun AdvancedAlarmSection(
    draft: AlarmDraft,
    onOpenSheet: (String) -> Unit,
    errorMessage: String?,
    enabled: Boolean = true,
) {
    val colors = RiseupThemeTokens.colors
    val offText = stringResource(R.string.adv_off)
    val onText = stringResource(R.string.adv_on)
    val unlimitedText = stringResource(R.string.adv_unlimited)

    SectionCard(title = stringResource(R.string.section_advanced)) {
        GroupHeading(text = stringResource(R.string.adv_group_ringing))
        SettingRow(
            title = stringResource(R.string.adv_extra_loud_title),
            value = if (draft.extraLoudEnabled) {
                stringResource(R.string.adv_on_seconds, draft.extraLoudAfterSec)
            } else {
                offText
            },
            onClick = { onOpenSheet(AdvancedSheetKeys.EXTRA_LOUD) },
            enabled = enabled,
        )
        HorizontalDivider(thickness = 1.dp, color = colors.outline)
        SettingRow(
            title = stringResource(R.string.adv_label_voice_title),
            value = if (draft.labelVoiceEnabled) onText else offText,
            onClick = { onOpenSheet(AdvancedSheetKeys.LABEL_VOICE) },
            enabled = enabled,
        )
        HorizontalDivider(thickness = 1.dp, color = colors.outline)
        SettingRow(
            title = stringResource(R.string.adv_auto_dismiss_title),
            value = if (draft.autoDismissMin == 0) {
                offText
            } else {
                stringResource(R.string.adv_minutes_value, draft.autoDismissMin)
            },
            onClick = { onOpenSheet(AdvancedSheetKeys.AUTO_DISMISS) },
            enabled = enabled,
        )
        HorizontalDivider(thickness = 1.dp, color = colors.outline)
        SettingRow(
            title = stringResource(R.string.adv_ramp_title),
            value = if (draft.rampVolume) {
                stringResource(R.string.adv_on_seconds, draft.rampSeconds)
            } else {
                offText
            },
            onClick = { onOpenSheet(AdvancedSheetKeys.RAMP) },
            enabled = enabled,
        )

        GroupHeading(text = stringResource(R.string.adv_group_missions))
        SettingRow(
            title = stringResource(R.string.adv_mission_timeout_title),
            value = stringResource(R.string.adv_seconds_value, draft.missionTimeoutSec),
            onClick = { onOpenSheet(AdvancedSheetKeys.MISSION_TIMEOUT) },
            enabled = enabled,
        )
        HorizontalDivider(thickness = 1.dp, color = colors.outline)
        SettingRow(
            title = stringResource(R.string.adv_mute_mission_title),
            value = if (draft.muteDuringMission) {
                val limitText = if (draft.maxMuteCount == 0) unlimitedText else draft.maxMuteCount.toString()
                stringResource(R.string.adv_on_limit, limitText)
            } else {
                offText
            },
            onClick = { onOpenSheet(AdvancedSheetKeys.MUTE_MISSION) },
            enabled = enabled,
        )

        GroupHeading(text = stringResource(R.string.adv_group_safety))
        SettingRow(
            title = stringResource(R.string.adv_snooze_title),
            value = if (draft.snoozeEnabled) {
                val limitText = if (draft.snoozeLimit == 0) unlimitedText else draft.snoozeLimit.toString()
                stringResource(R.string.adv_on_minutes_limit, draft.snoozeMinutes, limitText)
            } else {
                offText
            },
            onClick = { onOpenSheet(AdvancedSheetKeys.SNOOZE) },
            enabled = enabled,
        )
        HorizontalDivider(thickness = 1.dp, color = colors.outline)
        SettingRow(
            title = stringResource(R.string.adv_lock_title),
            value = formatLockOptionLabel(draft.preRingLockMin),
            onClick = { onOpenSheet(AdvancedSheetKeys.PRE_RING_LOCK) },
            enabled = enabled,
        )

        GroupHeading(text = stringResource(R.string.adv_group_after_wake))
        SettingRow(
            title = stringResource(R.string.adv_wake_check_title),
            value = if (draft.wakeUpCheckEnabled) {
                stringResource(R.string.adv_on_minutes, draft.wakeUpCheckWaitMin)
            } else {
                offText
            },
            onClick = { onOpenSheet(AdvancedSheetKeys.WAKE_UP_CHECK) },
            enabled = enabled,
        )
        HorizontalDivider(thickness = 1.dp, color = colors.outline)
        SettingRow(
            title = stringResource(R.string.adv_timelapse_title),
            value = if (draft.timelapseEnabled) onText else offText,
            onClick = { onOpenSheet(AdvancedSheetKeys.TIMELAPSE) },
            enabled = enabled,
        )

        if (errorMessage != null) {
            ValidationBanner(message = errorMessage)
        }
    }
}

@Composable
private fun GroupHeading(text: String) {
    val colors = RiseupThemeTokens.colors
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = colors.textMuted,
        modifier = Modifier.padding(top = RiseupSpacing.Space8),
    )
}

@Composable
internal fun SettingRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = RiseupThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = RiseupSpacing.Space8),
        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = colors.textMuted,
        )
        ChevronRightOutlineIcon(tint = colors.textMuted)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AdvancedSettingBottomSheet(
    sheetKey: String?,
    draft: AlarmDraft,
    viewModel: EditAlarmViewModel,
    onDismiss: () -> Unit,
) {
    if (sheetKey == null) return
    val colors = RiseupThemeTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        ) {
            when (sheetKey) {
                AdvancedSheetKeys.EXTRA_LOUD -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_extra_loud_title),
                        helper = stringResource(R.string.adv_extra_loud_helper),
                    )
                    SheetSwitchRow(
                        label = stringResource(R.string.adv_extra_loud_title),
                        checked = draft.extraLoudEnabled,
                        onCheckedChange = viewModel::setExtraLoudEnabled,
                    )
                    SheetStepperRow(
                        label = stringResource(R.string.adv_extra_loud_delay_label),
                        valueText = stringResource(R.string.adv_seconds_value, draft.extraLoudAfterSec),
                        canDecrease = draft.extraLoudAfterSec > EXTRA_LOUD_AFTER_SEC_RANGE.first,
                        canIncrease = draft.extraLoudAfterSec < EXTRA_LOUD_AFTER_SEC_RANGE.last,
                        onDecrease = { viewModel.setExtraLoudAfterSec(draft.extraLoudAfterSec - 10) },
                        onIncrease = { viewModel.setExtraLoudAfterSec(draft.extraLoudAfterSec + 10) },
                    )
                }
                AdvancedSheetKeys.LABEL_VOICE -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_label_voice_title),
                        helper = stringResource(R.string.adv_label_voice_helper),
                    )
                    SheetSwitchRow(
                        label = stringResource(R.string.adv_label_voice_title),
                        checked = draft.labelVoiceEnabled,
                        onCheckedChange = viewModel::setLabelVoiceEnabled,
                    )
                }
                AdvancedSheetKeys.AUTO_DISMISS -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_auto_dismiss_title),
                        helper = stringResource(R.string.adv_auto_dismiss_helper),
                    )
                    SheetStepperRow(
                        label = stringResource(R.string.adv_auto_dismiss_label),
                        valueText = if (draft.autoDismissMin == 0) {
                            stringResource(R.string.adv_off)
                        } else {
                            stringResource(R.string.adv_minutes_value, draft.autoDismissMin)
                        },
                        canDecrease = draft.autoDismissMin > AUTO_DISMISS_MIN_RANGE.first,
                        canIncrease = draft.autoDismissMin < AUTO_DISMISS_MIN_RANGE.last,
                        onDecrease = { viewModel.setAutoDismissMin(draft.autoDismissMin - 1) },
                        onIncrease = { viewModel.setAutoDismissMin(draft.autoDismissMin + 1) },
                    )
                }
                AdvancedSheetKeys.RAMP -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_ramp_title),
                        helper = stringResource(R.string.adv_ramp_helper),
                    )
                    SheetSwitchRow(
                        label = stringResource(R.string.gradual_volume_label),
                        checked = draft.rampVolume,
                        onCheckedChange = viewModel::setRampVolume,
                    )
                    SheetStepperRow(
                        label = stringResource(R.string.adv_ramp_seconds_label),
                        valueText = stringResource(R.string.adv_seconds_value, draft.rampSeconds),
                        canDecrease = draft.rampSeconds > RAMP_SECONDS_RANGE.first,
                        canIncrease = draft.rampSeconds < RAMP_SECONDS_RANGE.last,
                        onDecrease = { viewModel.setRampSeconds(draft.rampSeconds - 15) },
                        onIncrease = { viewModel.setRampSeconds(draft.rampSeconds + 15) },
                    )
                }
                AdvancedSheetKeys.MISSION_TIMEOUT -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_mission_timeout_title),
                        helper = stringResource(R.string.adv_mission_timeout_helper),
                    )
                    SheetStepperRow(
                        label = stringResource(R.string.adv_mission_timeout_label),
                        valueText = stringResource(R.string.adv_seconds_value, draft.missionTimeoutSec),
                        canDecrease = draft.missionTimeoutSec > MISSION_TIMEOUT_SEC_RANGE.first,
                        canIncrease = draft.missionTimeoutSec < MISSION_TIMEOUT_SEC_RANGE.last,
                        onDecrease = { viewModel.setMissionTimeoutSec(draft.missionTimeoutSec - 10) },
                        onIncrease = { viewModel.setMissionTimeoutSec(draft.missionTimeoutSec + 10) },
                    )
                }
                AdvancedSheetKeys.MUTE_MISSION -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_mute_mission_title),
                        helper = stringResource(R.string.adv_mute_mission_helper),
                    )
                    SheetSwitchRow(
                        label = stringResource(R.string.adv_mute_mission_title),
                        checked = draft.muteDuringMission,
                        onCheckedChange = viewModel::setMuteDuringMission,
                    )
                    SheetStepperRow(
                        label = stringResource(R.string.adv_max_mutes_label),
                        valueText = if (draft.maxMuteCount == 0) {
                            stringResource(R.string.adv_unlimited)
                        } else {
                            draft.maxMuteCount.toString()
                        },
                        canDecrease = draft.maxMuteCount > MAX_MUTE_COUNT_RANGE.first,
                        canIncrease = draft.maxMuteCount < MAX_MUTE_COUNT_RANGE.last,
                        onDecrease = { viewModel.setMaxMuteCount(draft.maxMuteCount - 1) },
                        onIncrease = { viewModel.setMaxMuteCount(draft.maxMuteCount + 1) },
                    )
                }
                AdvancedSheetKeys.SNOOZE -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_snooze_title),
                        helper = stringResource(R.string.adv_snooze_helper),
                    )
                    SheetSwitchRow(
                        label = stringResource(R.string.adv_snooze_title),
                        checked = draft.snoozeEnabled,
                        onCheckedChange = viewModel::setSnoozeEnabled,
                    )
                    SheetStepperRow(
                        label = stringResource(R.string.adv_snooze_minutes_label),
                        valueText = stringResource(R.string.adv_minutes_value, draft.snoozeMinutes),
                        canDecrease = draft.snoozeMinutes > SNOOZE_MINUTES_RANGE.first,
                        canIncrease = draft.snoozeMinutes < SNOOZE_MINUTES_RANGE.last,
                        onDecrease = { viewModel.setSnoozeMinutes(draft.snoozeMinutes - 1) },
                        onIncrease = { viewModel.setSnoozeMinutes(draft.snoozeMinutes + 1) },
                    )
                    SheetStepperRow(
                        label = stringResource(R.string.adv_snooze_limit_label),
                        valueText = if (draft.snoozeLimit == 0) {
                            stringResource(R.string.adv_unlimited)
                        } else {
                            draft.snoozeLimit.toString()
                        },
                        canDecrease = draft.snoozeLimit > SNOOZE_LIMIT_RANGE.first,
                        canIncrease = draft.snoozeLimit < SNOOZE_LIMIT_RANGE.last,
                        onDecrease = { viewModel.setSnoozeLimit(draft.snoozeLimit - 1) },
                        onIncrease = { viewModel.setSnoozeLimit(draft.snoozeLimit + 1) },
                    )
                }
                AdvancedSheetKeys.PRE_RING_LOCK -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_lock_title),
                        helper = stringResource(R.string.adv_lock_helper),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    ) {
                        PRE_RING_LOCK_OPTIONS.forEach { optionMin ->
                            OptionChip(
                                text = formatLockOptionLabel(optionMin),
                                selected = draft.preRingLockMin == optionMin,
                                onClick = { viewModel.setPreRingLockMin(optionMin) },
                            )
                        }
                    }
                }
                AdvancedSheetKeys.WAKE_UP_CHECK -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_wake_check_title),
                        helper = stringResource(R.string.adv_wake_check_helper),
                    )
                    SheetSwitchRow(
                        label = stringResource(R.string.adv_wake_check_title),
                        checked = draft.wakeUpCheckEnabled,
                        onCheckedChange = viewModel::setWakeUpCheckEnabled,
                    )
                    Text(
                        text = stringResource(R.string.adv_wake_wait_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    ) {
                        WAKE_UP_CHECK_WAIT_OPTIONS.forEach { waitMin ->
                            OptionChip(
                                text = stringResource(R.string.adv_minutes_value, waitMin),
                                selected = draft.wakeUpCheckWaitMin == waitMin,
                                onClick = { viewModel.setWakeUpCheckWaitMin(waitMin) },
                            )
                        }
                    }
                }
                AdvancedSheetKeys.TIMELAPSE -> {
                    SheetHeader(
                        title = stringResource(R.string.adv_timelapse_title),
                        helper = stringResource(R.string.adv_timelapse_helper),
                    )
                    SheetSwitchRow(
                        label = stringResource(R.string.adv_timelapse_title),
                        checked = draft.timelapseEnabled,
                        onCheckedChange = viewModel::setTimelapseEnabled,
                    )
                }
            }

            Button(
                onClick = onDismiss,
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
        }
    }
}

@Composable
private fun formatLockOptionLabel(minutes: Int): String = when (minutes) {
    0 -> stringResource(R.string.adv_off)
    5, 10, 30 -> stringResource(R.string.adv_minutes_value, minutes)
    else -> stringResource(R.string.adv_hours_value, minutes / 60)
}

@Composable
private fun SheetHeader(title: String, helper: String) {
    val colors = RiseupThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
        )
        Text(
            text = helper,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textMuted,
        )
    }
}

@Composable
private fun SheetSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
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
private fun SheetStepperRow(
    label: String,
    valueText: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
        ) {
            IconButton(
                onClick = onDecrease,
                enabled = canDecrease,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                MinusOutlineIcon(tint = if (canDecrease) colors.textPrimary else colors.textMuted)
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            IconButton(
                onClick = onIncrease,
                enabled = canIncrease,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                PlusOutlineIcon(tint = if (canIncrease) colors.textPrimary else colors.textMuted)
            }
        }
    }
}

@Composable
private fun OptionChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = Modifier
            .sizeIn(minWidth = 56.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        color = if (selected) colors.accent else colors.surfaceHigh,
        shape = CircleShape,
        border = BorderStroke(width = 1.dp, color = if (selected) colors.accent else colors.outline),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.onAccent else colors.textPrimary,
            modifier = Modifier.padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space12),
        )
    }
}
