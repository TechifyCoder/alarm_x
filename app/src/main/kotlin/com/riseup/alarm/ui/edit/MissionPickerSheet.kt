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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.data.MATHS_COUNT_RANGE
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.RUNNING_TARGET_METERS
import com.riseup.alarm.data.RUNNING_TARGET_STEPS
import com.riseup.alarm.data.RunningMode
import com.riseup.alarm.data.SQUATS_REPS_RANGE
import com.riseup.alarm.ui.icons.MinusOutlineIcon
import com.riseup.alarm.ui.icons.PlusOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens

private enum class MissionPickerType {
    MATHS,
    SQUATS,
    RUNNING,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MissionPickerSheet(
    onDismiss: () -> Unit,
    onAddMission: (MissionConfig) -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    var selectedType by remember { mutableStateOf<MissionPickerType?>(null) }
    var mathsDifficulty by remember { mutableStateOf(MathsDifficulty.MEDIUM) }
    var mathsCount by remember { mutableIntStateOf(3) }
    var squatsReps by remember { mutableIntStateOf(15) }
    var runningMode by remember { mutableStateOf(RunningMode.STRAIGHT) }
    var runningMeters by remember { mutableIntStateOf(50) }
    var runningSteps by remember { mutableIntStateOf(150) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        ) {
            Text(
                text = stringResource(R.string.mission_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )

            when (selectedType) {
                null -> {
                    MissionChoiceCard(
                        title = stringResource(R.string.mission_maths),
                        description = stringResource(R.string.mission_maths_desc),
                        onClick = { selectedType = MissionPickerType.MATHS },
                    )
                    MissionChoiceCard(
                        title = stringResource(R.string.mission_squats),
                        description = stringResource(R.string.mission_squats_desc),
                        onClick = { selectedType = MissionPickerType.SQUATS },
                    )
                    MissionChoiceCard(
                        title = stringResource(R.string.mission_running),
                        description = stringResource(R.string.mission_running_desc),
                        onClick = { selectedType = MissionPickerType.RUNNING },
                    )
                }
                MissionPickerType.MATHS -> {
                    Text(
                        text = stringResource(R.string.difficulty_label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    ) {
                        MathsDifficulty.entries.forEach { diff ->
                            val labelRes = when (diff) {
                                MathsDifficulty.EASY -> R.string.difficulty_easy
                                MathsDifficulty.MEDIUM -> R.string.difficulty_medium
                                MathsDifficulty.HARD -> R.string.difficulty_hard
                                MathsDifficulty.EXTREME -> R.string.difficulty_extreme
                            }
                            SelectableChip(
                                text = stringResource(labelRes),
                                selected = mathsDifficulty == diff,
                                onClick = { mathsDifficulty = diff },
                            )
                        }
                    }
                    StepperRow(
                        label = stringResource(R.string.problems_count_label),
                        value = mathsCount,
                        range = MATHS_COUNT_RANGE,
                        onValueChange = { mathsCount = it },
                    )
                    SheetActions(
                        onBack = { selectedType = null },
                        onConfirm = {
                            onAddMission(MissionConfig.Maths(mathsDifficulty, mathsCount))
                        },
                    )
                }
                MissionPickerType.SQUATS -> {
                    StepperRow(
                        label = stringResource(R.string.reps_count_label),
                        value = squatsReps,
                        range = SQUATS_REPS_RANGE,
                        onValueChange = { squatsReps = it },
                    )
                    SheetActions(
                        onBack = { selectedType = null },
                        onConfirm = {
                            onAddMission(MissionConfig.Squats(squatsReps))
                        },
                    )
                }
                MissionPickerType.RUNNING -> {
                    Text(
                        text = stringResource(R.string.running_mode_label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    ) {
                        SelectableChip(
                            text = stringResource(R.string.running_mode_straight),
                            selected = runningMode == RunningMode.STRAIGHT,
                            onClick = { runningMode = RunningMode.STRAIGHT },
                        )
                        SelectableChip(
                            text = stringResource(R.string.running_mode_spot),
                            selected = runningMode == RunningMode.SPOT,
                            onClick = { runningMode = RunningMode.SPOT },
                        )
                    }
                    if (runningMode == RunningMode.STRAIGHT) {
                        Text(
                            text = stringResource(R.string.running_distance_label),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                        ) {
                            RUNNING_TARGET_METERS.sorted().forEach { meters ->
                                SelectableChip(
                                    text = stringResource(R.string.running_meters_option, meters),
                                    selected = runningMeters == meters,
                                    onClick = { runningMeters = meters },
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.running_steps_label),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                        ) {
                            RUNNING_TARGET_STEPS.sorted().forEach { steps ->
                                SelectableChip(
                                    text = stringResource(R.string.running_steps_option, steps),
                                    selected = runningSteps == steps,
                                    onClick = { runningSteps = steps },
                                )
                            }
                        }
                    }
                    SheetActions(
                        onBack = { selectedType = null },
                        onConfirm = {
                            onAddMission(
                                MissionConfig.Running(
                                    mode = runningMode,
                                    targetMeters = runningMeters,
                                    targetSteps = runningSteps,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MissionChoiceCard(
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
        color = colors.surfaceHigh,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Column(
            modifier = Modifier.padding(RiseupSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.labelMedium,
                color = colors.textMuted,
            )
        }
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { if (value > range.first) onValueChange(value - 1) },
                enabled = value > range.first,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                MinusOutlineIcon(tint = if (value > range.first) colors.textPrimary else colors.textMuted)
            }
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            IconButton(
                onClick = { if (value < range.last) onValueChange(value + 1) },
                enabled = value < range.last,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                PlusOutlineIcon(tint = if (value < range.last) colors.textPrimary else colors.textMuted)
            }
        }
    }
}

@Composable
private fun SheetActions(
    onBack: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = RiseupSpacing.Space8, bottom = RiseupSpacing.Space16),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onBack,
            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
        ) {
            Text(
                text = stringResource(R.string.action_back),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
        }
        Button(
            onClick = onConfirm,
            modifier = Modifier.defaultMinSize(minHeight = 56.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
        ) {
            Text(
                text = stringResource(R.string.action_add_mission),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
