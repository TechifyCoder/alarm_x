package com.riseup.alarm.ui.edit

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.riseup.alarm.ui.settings.ActivityPermissionDeniedDialog
import com.riseup.alarm.ui.settings.ActivityPermissionRationaleDialog
import com.riseup.alarm.ui.settings.ActivityPermissionResultAction
import com.riseup.alarm.ui.settings.ActivityPermissionStartAction
import com.riseup.alarm.ui.settings.decideActivityPermissionResult
import com.riseup.alarm.ui.settings.decideActivityPermissionStartAction
import com.riseup.alarm.ui.settings.hasActivityRecognitionPermission
import com.riseup.alarm.ui.settings.openAppDetailsSettings
import com.riseup.alarm.ui.settings.shouldShowActivityRationale

enum class SaveRunningPermissionOutcome {
    PROCEED_SAVE,
    SHOW_RATIONALE,
}

enum class SavePermissionDialogResult {
    PROCEED_SAVE,
    BLOCK_WITH_MESSAGE,
    BLOCK_WITH_SETTINGS_DIALOG,
}

fun decideRunningSavePermissionAction(
    sdkInt: Int,
    hasRunningMission: Boolean,
    hasPermission: Boolean,
): SaveRunningPermissionOutcome {
    if (!hasRunningMission) return SaveRunningPermissionOutcome.PROCEED_SAVE
    return when (decideActivityPermissionStartAction(sdkInt, hasPermission)) {
        ActivityPermissionStartAction.START_SENSORS -> SaveRunningPermissionOutcome.PROCEED_SAVE
        ActivityPermissionStartAction.SHOW_RATIONALE -> SaveRunningPermissionOutcome.SHOW_RATIONALE
    }
}

fun decideRunningSavePermissionResult(
    granted: Boolean,
    shouldShowRationale: Boolean,
): SavePermissionDialogResult = when (decideActivityPermissionResult(granted, shouldShowRationale)) {
    ActivityPermissionResultAction.START_SENSORS -> SavePermissionDialogResult.PROCEED_SAVE
    ActivityPermissionResultAction.SHOW_DENIED_MESSAGE -> SavePermissionDialogResult.BLOCK_WITH_MESSAGE
    ActivityPermissionResultAction.SHOW_PERMANENT_DENIAL_DIALOG ->
        SavePermissionDialogResult.BLOCK_WITH_SETTINGS_DIALOG
}

data class RunningPermissionSaveState(
    val permissionBlockedError: Boolean,
    val onSaveClick: () -> Unit,
    val clearBlockedError: () -> Unit,
)

@Composable
fun rememberRunningPermissionSaveState(
    hasRunningMission: Boolean,
    onProceedSave: () -> Unit,
): RunningPermissionSaveState {
    val context = LocalContext.current
    var showRationale by rememberSaveable { mutableStateOf(false) }
    var showPermanentDenied by rememberSaveable { mutableStateOf(false) }
    var permissionBlockedError by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        when (decideRunningSavePermissionResult(granted, shouldShowActivityRationale(context))) {
            SavePermissionDialogResult.PROCEED_SAVE -> {
                permissionBlockedError = false
                onProceedSave()
            }
            SavePermissionDialogResult.BLOCK_WITH_MESSAGE -> {
                permissionBlockedError = true
            }
            SavePermissionDialogResult.BLOCK_WITH_SETTINGS_DIALOG -> {
                permissionBlockedError = true
                showPermanentDenied = true
            }
        }
    }

    ActivityPermissionRationaleDialog(
        visible = showRationale,
        onContinue = {
            showRationale = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                launcher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            } else {
                permissionBlockedError = false
                onProceedSave()
            }
        },
        onDismiss = {
            showRationale = false
            permissionBlockedError = true
        },
    )

    ActivityPermissionDeniedDialog(
        visible = showPermanentDenied,
        onOpenSettings = {
            showPermanentDenied = false
            openAppDetailsSettings(context)
        },
        onDismiss = { showPermanentDenied = false },
    )

    return RunningPermissionSaveState(
        permissionBlockedError = permissionBlockedError && hasRunningMission,
        clearBlockedError = { permissionBlockedError = false },
        onSaveClick = {
            val outcome = decideRunningSavePermissionAction(
                sdkInt = Build.VERSION.SDK_INT,
                hasRunningMission = hasRunningMission,
                hasPermission = hasActivityRecognitionPermission(context),
            )
            when (outcome) {
                SaveRunningPermissionOutcome.PROCEED_SAVE -> {
                    permissionBlockedError = false
                    onProceedSave()
                }
                SaveRunningPermissionOutcome.SHOW_RATIONALE -> {
                    showRationale = true
                }
            }
        },
    )
}
