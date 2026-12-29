package com.riseup.alarm.ui.edit

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.MATHS_COUNT_RANGE
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.PHOTO_LABEL_MAX_LENGTH
import com.riseup.alarm.data.QR_LABEL_MAX_LENGTH
import com.riseup.alarm.data.RUNNING_TARGET_METERS
import com.riseup.alarm.data.RUNNING_TARGET_STEPS
import com.riseup.alarm.data.RunningMode
import com.riseup.alarm.data.SQUATS_REPS_RANGE
import com.riseup.alarm.missions.PhotoCameraCapture
import com.riseup.alarm.missions.PhotoStorage
import com.riseup.alarm.missions.QrCameraPermissionState
import com.riseup.alarm.missions.QrCameraScanner
import com.riseup.alarm.missions.clampQrLabel
import com.riseup.alarm.missions.decideQrCameraPermissionState
import com.riseup.alarm.missions.sha256Hex
import com.riseup.alarm.missions.shouldShowQrTorchControl
import com.riseup.alarm.reliability.buildAppDetailsIntent
import com.riseup.alarm.reliability.launchIntentWithAppDetailsFallback
import com.riseup.alarm.ui.icons.MinusOutlineIcon
import com.riseup.alarm.ui.icons.PlusOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class MissionPickerType {
    MATHS,
    SQUATS,
    RUNNING,
    QR,
    PHOTO,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MissionPickerSheet(
    onDismiss: () -> Unit,
    onAddMission: (MissionConfig) -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val defaultQrLabel = stringResource(R.string.qr_default_label)
    val defaultPhotoLabel = stringResource(R.string.photo_default_label)

    var selectedType by remember { mutableStateOf<MissionPickerType?>(null) }
    var mathsDifficulty by remember { mutableStateOf(MathsDifficulty.MEDIUM) }
    var mathsCount by remember { mutableIntStateOf(3) }
    var squatsReps by remember { mutableIntStateOf(15) }
    var runningMode by remember { mutableStateOf(RunningMode.STRAIGHT) }
    var runningMeters by remember { mutableIntStateOf(50) }
    var runningSteps by remember { mutableIntStateOf(150) }

    var capturedCodeHash by remember { mutableStateOf<String?>(null) }
    var qrLabel by remember { mutableStateOf(defaultQrLabel) }
    var qrTorchEnabled by remember { mutableStateOf(false) }
    var qrHasFlash by remember { mutableStateOf(false) }
    var qrCameraUnavailable by remember { mutableStateOf(false) }

    var photoActiveSlot by remember { mutableIntStateOf(1) }
    var photoCaptureTrigger by remember { mutableIntStateOf(0) }
    var photoRef1 by remember { mutableStateOf<Bitmap?>(null) }
    var photoRef2 by remember { mutableStateOf<Bitmap?>(null) }
    var photoLabel by remember { mutableStateOf(defaultPhotoLabel) }
    var photoCameraUnavailable by remember { mutableStateOf(false) }
    var photoSaveError by remember { mutableStateOf(false) }
    var savingPlacePhotos by remember { mutableStateOf(false) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraPermissionAsked by remember { mutableStateOf(false) }
    var cameraDeniedThisSession by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        cameraPermissionAsked = true
        cameraDeniedThisSession = !granted
        scope.launch { AppContainer.alarmMetaStore.markQrCameraPermissionAsked() }
    }

    LaunchedEffect(selectedType) {
        if (selectedType == MissionPickerType.QR || selectedType == MissionPickerType.PHOTO) {
            hasCameraPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
            cameraPermissionAsked = AppContainer.alarmMetaStore.hasAskedQrCameraPermission()
            qrCameraUnavailable = false
            photoCameraUnavailable = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val grantedNow = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
                hasCameraPermission = grantedNow
                if (grantedNow) {
                    cameraDeniedThisSession = false
                    qrCameraUnavailable = false
                    photoCameraUnavailable = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
                    MissionChoiceCard(
                        title = stringResource(R.string.mission_qr_picker_title),
                        description = stringResource(R.string.mission_qr_desc),
                        onClick = {
                            capturedCodeHash = null
                            qrLabel = defaultQrLabel
                            qrTorchEnabled = false
                            selectedType = MissionPickerType.QR
                        },
                    )
                    MissionChoiceCard(
                        title = stringResource(R.string.mission_photo_picker_title),
                        description = stringResource(R.string.mission_photo_desc),
                        onClick = {
                            photoActiveSlot = 1
                            photoCaptureTrigger = 0
                            photoRef1 = null
                            photoRef2 = null
                            photoLabel = defaultPhotoLabel
                            photoSaveError = false
                            photoCameraUnavailable = false
                            selectedType = MissionPickerType.PHOTO
                        },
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
                MissionPickerType.QR -> {
                    val shouldShowRationale = context.shouldShowRationaleSafe(Manifest.permission.CAMERA)
                    val permissionState = decideQrCameraPermissionState(
                        hasPermission = hasCameraPermission,
                        permissionAsked = cameraPermissionAsked,
                        shouldShowRationale = shouldShowRationale,
                        deniedThisSession = cameraDeniedThisSession,
                    )
                    when (permissionState) {
                        QrCameraPermissionState.NEEDS_RATIONALE -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.surfaceHigh,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(width = 1.dp, color = colors.outline),
                            ) {
                                Text(
                                    text = stringResource(R.string.qr_camera_rationale),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.textPrimary,
                                    modifier = Modifier.padding(RiseupSpacing.Space16),
                                )
                            }
                            SheetActions(
                                onBack = { selectedType = null },
                                onConfirm = {
                                    scope.launch { AppContainer.alarmMetaStore.markQrCameraPermissionAsked() }
                                    cameraPermissionAsked = true
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                confirmText = stringResource(R.string.qr_camera_allow),
                            )
                        }
                        QrCameraPermissionState.DENIED_OPEN_SETTINGS -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.surfaceHigh,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(width = 1.dp, color = colors.danger),
                            ) {
                                Text(
                                    text = stringResource(R.string.qr_camera_denied),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.danger,
                                    modifier = Modifier.padding(RiseupSpacing.Space16),
                                )
                            }
                            SheetActions(
                                onBack = { selectedType = null },
                                onConfirm = {
                                    launchIntentWithAppDetailsFallback(
                                        intents = listOf(buildAppDetailsIntent(context.packageName)),
                                        packageName = context.packageName,
                                        starter = { context.startActivity(it) },
                                    )
                                },
                                confirmText = stringResource(R.string.action_open_settings),
                            )
                        }
                        QrCameraPermissionState.GRANTED -> {
                            val currentHash = capturedCodeHash
                            if (currentHash == null) {
                                Text(
                                    text = stringResource(R.string.qr_register_prompt),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.textPrimary,
                                )
                                if (qrCameraUnavailable) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = colors.surfaceHigh,
                                        shape = MaterialTheme.shapes.medium,
                                        border = BorderStroke(width = 1.dp, color = colors.danger),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.qr_camera_denied),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = colors.danger,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(RiseupSpacing.Space16),
                                        )
                                    }
                                } else {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(3f / 4f),
                                        color = colors.surfaceHigh,
                                        shape = MaterialTheme.shapes.medium,
                                        border = BorderStroke(width = 1.dp, color = colors.outline),
                                    ) {
                                        QrCameraScanner(
                                            enabled = true,
                                            torchEnabled = qrTorchEnabled && qrHasFlash,
                                            onTorchAvailableChanged = { available ->
                                                qrHasFlash = available
                                                if (!available) qrTorchEnabled = false
                                            },
                                            onCodeDecoded = { rawText ->
                                                capturedCodeHash = sha256Hex(rawText)
                                                qrTorchEnabled = false
                                            },
                                            onCameraOpenFailed = { qrCameraUnavailable = true },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    if (shouldShowQrTorchControl(qrHasFlash)) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 48.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.qr_torch_label),
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = colors.textPrimary,
                                            )
                                            Switch(
                                                checked = qrTorchEnabled,
                                                onCheckedChange = { qrTorchEnabled = it },
                                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                                                colors = SwitchDefaults.colors(
                                                    checkedThumbColor = colors.onAccent,
                                                    checkedTrackColor = colors.accent,
                                                    uncheckedThumbColor = colors.textMuted,
                                                    uncheckedTrackColor = colors.surfaceHigh,
                                                    uncheckedBorderColor = colors.outline,
                                                ),
                                            )
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = RiseupSpacing.Space8, bottom = RiseupSpacing.Space16),
                                    horizontalArrangement = Arrangement.Start,
                                ) {
                                    TextButton(
                                        onClick = {
                                            qrTorchEnabled = false
                                            selectedType = null
                                        },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.action_back),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = colors.textPrimary,
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = colors.surfaceHigh,
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(width = 1.dp, color = colors.success),
                                ) {
                                    Text(
                                        text = stringResource(R.string.qr_code_found),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.textPrimary,
                                        modifier = Modifier.padding(RiseupSpacing.Space16),
                                    )
                                }
                                OutlinedTextField(
                                    value = qrLabel,
                                    onValueChange = { qrLabel = clampQrLabel(it) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    shape = MaterialTheme.shapes.small,
                                    label = {
                                        Text(
                                            text = stringResource(R.string.qr_label_field),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    },
                                    supportingText = {
                                        Text(
                                            text = stringResource(
                                                R.string.label_counter,
                                                qrLabel.length,
                                                QR_LABEL_MAX_LENGTH,
                                            ),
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
                                OutlinedButton(
                                    onClick = { capturedCodeHash = null },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp),
                                    shape = CircleShape,
                                    border = BorderStroke(width = 1.dp, color = colors.outline),
                                ) {
                                    Text(
                                        text = stringResource(R.string.qr_scan_again),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.textPrimary,
                                    )
                                }
                                SheetActions(
                                    onBack = {
                                        capturedCodeHash = null
                                        selectedType = null
                                    },
                                    onConfirm = {
                                        val finalLabel = clampQrLabel(qrLabel.ifBlank { defaultQrLabel })
                                        onAddMission(
                                            MissionConfig.Qr(
                                                label = finalLabel,
                                                codeHash = currentHash,
                                            ),
                                        )
                                    },
                                    confirmText = stringResource(R.string.qr_save_code),
                                )
                            }
                        }
                    }
                }
                MissionPickerType.PHOTO -> {
                    val shouldShowRationale = context.shouldShowRationaleSafe(Manifest.permission.CAMERA)
                    val permissionState = decideQrCameraPermissionState(
                        hasPermission = hasCameraPermission,
                        permissionAsked = cameraPermissionAsked,
                        shouldShowRationale = shouldShowRationale,
                        deniedThisSession = cameraDeniedThisSession,
                    )
                    when (permissionState) {
                        QrCameraPermissionState.NEEDS_RATIONALE -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.surfaceHigh,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(width = 1.dp, color = colors.outline),
                            ) {
                                Text(
                                    text = stringResource(R.string.photo_camera_rationale),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.textPrimary,
                                    modifier = Modifier.padding(RiseupSpacing.Space16),
                                )
                            }
                            SheetActions(
                                onBack = { selectedType = null },
                                onConfirm = {
                                    scope.launch { AppContainer.alarmMetaStore.markQrCameraPermissionAsked() }
                                    cameraPermissionAsked = true
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                confirmText = stringResource(R.string.qr_camera_allow),
                            )
                        }
                        QrCameraPermissionState.DENIED_OPEN_SETTINGS -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.surfaceHigh,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(width = 1.dp, color = colors.danger),
                            ) {
                                Text(
                                    text = stringResource(R.string.photo_camera_denied),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.danger,
                                    modifier = Modifier.padding(RiseupSpacing.Space16),
                                )
                            }
                            SheetActions(
                                onBack = { selectedType = null },
                                onConfirm = {
                                    launchIntentWithAppDetailsFallback(
                                        intents = listOf(buildAppDetailsIntent(context.packageName)),
                                        packageName = context.packageName,
                                        starter = { context.startActivity(it) },
                                    )
                                },
                                confirmText = stringResource(R.string.action_open_settings),
                            )
                        }
                        QrCameraPermissionState.GRANTED -> {
                            val ref1 = photoRef1
                            val ref2 = photoRef2
                            if (photoActiveSlot == 1 || photoActiveSlot == 2 || ref1 == null || ref2 == null) {
                                Text(
                                    text = stringResource(
                                        if (photoActiveSlot == 2) {
                                            R.string.photo_register_step_2
                                        } else {
                                            R.string.photo_register_step_1
                                        },
                                    ),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = stringResource(R.string.photo_register_hint),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.textMuted,
                                )
                                if (photoCameraUnavailable) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = colors.surfaceHigh,
                                        shape = MaterialTheme.shapes.medium,
                                        border = BorderStroke(width = 1.dp, color = colors.danger),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.photo_camera_denied),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = colors.danger,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(RiseupSpacing.Space16),
                                        )
                                    }
                                } else {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(4f / 3f),
                                        color = colors.surfaceHigh,
                                        shape = MaterialTheme.shapes.medium,
                                        border = BorderStroke(width = 1.dp, color = colors.outline),
                                    ) {
                                        PhotoCameraCapture(
                                            enabled = true,
                                            captureTrigger = photoCaptureTrigger,
                                            onFrameCaptured = { captured ->
                                                val scaled = PhotoStorage.scaleLongSide(captured)
                                                if (scaled !== captured && !captured.isRecycled) {
                                                    captured.recycle()
                                                }
                                                if (photoActiveSlot == 2) {
                                                    photoRef2 = scaled
                                                    photoActiveSlot = 0
                                                } else {
                                                    photoRef1 = scaled
                                                    photoActiveSlot = if (photoRef2 == null) 2 else 0
                                                }
                                            },
                                            onCaptureFailed = {},
                                            onCameraOpenFailed = { photoCameraUnavailable = true },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                                SheetActions(
                                    onBack = {
                                        if (ref1 != null && ref2 != null) {
                                            photoActiveSlot = 0
                                        } else {
                                            photoRef1 = null
                                            photoRef2 = null
                                            selectedType = null
                                        }
                                    },
                                    onConfirm = { photoCaptureTrigger += 1 },
                                    confirmText = stringResource(R.string.photo_take_button),
                                    confirmEnabled = !photoCameraUnavailable,
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
                                ) {
                                    PhotoPreviewTile(
                                        bitmap = ref1,
                                        title = stringResource(R.string.photo_ref_label_1),
                                        onRetake = { photoActiveSlot = 1 },
                                        modifier = Modifier.weight(1f),
                                    )
                                    PhotoPreviewTile(
                                        bitmap = ref2,
                                        title = stringResource(R.string.photo_ref_label_2),
                                        onRetake = { photoActiveSlot = 2 },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                OutlinedTextField(
                                    value = photoLabel,
                                    onValueChange = { photoLabel = it.take(PHOTO_LABEL_MAX_LENGTH) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    shape = MaterialTheme.shapes.small,
                                    label = {
                                        Text(
                                            text = stringResource(R.string.photo_label_field),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    },
                                    supportingText = {
                                        Text(
                                            text = stringResource(
                                                R.string.label_counter,
                                                photoLabel.length,
                                                PHOTO_LABEL_MAX_LENGTH,
                                            ),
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
                                if (photoSaveError) {
                                    Text(
                                        text = stringResource(R.string.photo_save_failed),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.danger,
                                    )
                                }
                                SheetActions(
                                    onBack = {
                                        photoRef1 = null
                                        photoRef2 = null
                                        selectedType = null
                                    },
                                    onConfirm = {
                                        if (savingPlacePhotos) return@SheetActions
                                        savingPlacePhotos = true
                                        photoSaveError = false
                                        val finalLabel = photoLabel.ifBlank { defaultPhotoLabel }.take(PHOTO_LABEL_MAX_LENGTH)
                                        val photoId = PhotoStorage.newPhotoId()
                                        scope.launch {
                                            val saved = withContext(Dispatchers.IO) {
                                                PhotoStorage.saveReferencePhotos(
                                                    filesDir = context.filesDir,
                                                    photoId = photoId,
                                                    ref1 = ref1,
                                                    ref2 = ref2,
                                                )
                                            }
                                            savingPlacePhotos = false
                                            if (saved) {
                                                photoRef1 = null
                                                photoRef2 = null
                                                onAddMission(
                                                    MissionConfig.Photo(
                                                        label = finalLabel,
                                                        photoId = photoId,
                                                    ),
                                                )
                                            } else {
                                                photoSaveError = true
                                            }
                                        }
                                    },
                                    confirmText = stringResource(R.string.photo_save_place),
                                    confirmEnabled = !savingPlacePhotos,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoPreviewTile(
    bitmap: Bitmap,
    title: String,
    onRetake: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = colors.textMuted,
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f),
            color = colors.surfaceHigh,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        OutlinedButton(
            onClick = onRetake,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            shape = CircleShape,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Text(
                text = stringResource(R.string.photo_retake),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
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
    confirmText: String = stringResource(R.string.action_add_mission),
    confirmEnabled: Boolean = true,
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
            enabled = confirmEnabled,
            modifier = Modifier.defaultMinSize(minHeight = 56.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
        ) {
            Text(
                text = confirmText,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

private fun Context.shouldShowRationaleSafe(permission: String): Boolean {
    val activity = findActivitySafe() ?: return true
    return ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
}

private tailrec fun Context.findActivitySafe(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivitySafe()
    else -> null
}
