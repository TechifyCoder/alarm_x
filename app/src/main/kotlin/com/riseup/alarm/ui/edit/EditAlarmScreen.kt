package com.riseup.alarm.ui.edit

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.AlarmValidationError
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.formatLockUntilTime
import com.riseup.alarm.data.validateAlarm
import java.time.ZoneId
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.missions.PhotoStorage
import com.riseup.alarm.missions.QrMissionRunner
import com.riseup.alarm.reliability.buildAppDetailsIntent
import com.riseup.alarm.reliability.launchIntentWithAppDetailsFallback
import com.riseup.alarm.ui.icons.ArrowBackOutlineIcon
import com.riseup.alarm.ui.settings.ReliabilityGateDialog
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditAlarmScreen(
    alarmId: Long?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenReliability: () -> Unit = {},
    viewModel: EditAlarmViewModel = viewModel(
        factory = EditAlarmViewModel.factory(
            alarmId = alarmId,
            repository = AppContainer.alarmRepository,
            scheduler = AppContainer.scheduler,
            reliabilityGate = AppContainer.reliabilityGate,
        ),
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }

    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    var showMissionSheet by rememberSaveable { mutableStateOf(false) }
    var useKeypadInput by rememberSaveable { mutableStateOf(false) }
    var showReliabilityGateDialog by rememberSaveable { mutableStateOf(false) }
    var tryQrMission by remember { mutableStateOf<MissionConfig.Qr?>(null) }
    var tryQrMatched by remember { mutableStateOf(false) }
    var tryQrCameraUnavailable by remember { mutableStateOf(false) }

    val attemptSave = {
        val draftSnapshot = uiState.draft
        val validationError = draftSnapshot?.let { validateAlarm(it.toAlarm(createdAtFallback = 0L)) }
        if (validationError != null) {
            viewModel.save()
        } else if (!AppContainer.reliabilityGate.canSave()) {
            showReliabilityGateDialog = true
        } else {
            viewModel.save()
        }
    }

    val hasRunningMission = uiState.draft?.missions?.any { it is MissionConfig.Running } == true
    val runningSaveGate = rememberRunningPermissionSaveState(
        hasRunningMission = hasRunningMission,
        onProceedSave = attemptSave,
    )

    LaunchedEffect(hasRunningMission) {
        if (!hasRunningMission) {
            runningSaveGate.clearBlockedError()
        }
    }

    val handleBack = {
        if (uiState.hasChanges && !uiState.isSaving) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = uiState.hasChanges && !uiState.isSaving) {
        showDiscardDialog = true
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                EditAlarmEvent.Saved -> {
                    val filesDir = context.filesDir
                    CoroutineScope(NonCancellable + Dispatchers.IO).launch {
                        val allAlarms = runCatching { AppContainer.alarmRepository.observeAll().first() }
                            .getOrDefault(emptyList())
                        PhotoStorage.pruneUnreferencedPhotoFolders(
                            filesDir = filesDir,
                            referencedPhotoIds = PhotoStorage.collectReferencedPhotoIds(allAlarms),
                        )
                    }
                    onBack()
                }
            }
        }
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            viewModel.setRingtoneUri(pickedUri?.toString())
        }
    }

    val titleRes = if (uiState.isNewAlarm) R.string.title_new_alarm else R.string.title_edit_alarm

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(color = colors.background) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = RiseupSpacing.Space12,
                            vertical = RiseupSpacing.Space8,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                ) {
                    IconButton(
                        onClick = handleBack,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        ArrowBackOutlineIcon(tint = colors.textPrimary)
                    }
                    Text(
                        text = stringResource(titleRes),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                }
            }
        },
        bottomBar = {
            if (!uiState.isLoading && !uiState.notFound && uiState.draft != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.surface,
                ) {
                    Column(modifier = Modifier.navigationBarsPadding()) {
                        HorizontalDivider(thickness = 1.dp, color = colors.outline)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = RiseupSpacing.Space24,
                                    vertical = RiseupSpacing.Space12,
                                ),
                            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                        ) {
                            if (uiState.saveBlocked) {
                                ValidationBanner(message = stringResource(R.string.error_save_blocked))
                            }
                            if (runningSaveGate.permissionBlockedError) {
                                ValidationBanner(
                                    message = stringResource(R.string.error_running_permission_denied),
                                )
                            }
                            if (uiState.lockError) {
                                LockedBanner(message = stringResource(R.string.error_alarm_locked))
                            }
                            Button(
                                onClick = runningSaveGate.onSaveClick,
                                enabled = !uiState.isSaving && !uiState.isLocked,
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
                                    text = stringResource(R.string.button_save),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        when {
            uiState.isLoading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState()),
                ) {
                    EditLoadingSkeleton()
                }
            }
            uiState.notFound || uiState.draft == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(RiseupSpacing.Space24),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
                ) {
                    ValidationBanner(message = stringResource(R.string.error_alarm_not_found))
                    Button(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minHeight = 56.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.onAccent,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.action_back),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
            else -> {
                val draft = uiState.draft!!
                val timePickerState = rememberTimePickerState(
                    initialHour = draft.hour,
                    initialMinute = draft.minute,
                    is24Hour = is24Hour,
                )

                LaunchedEffect(timePickerState.hour, timePickerState.minute) {
                    if (timePickerState.hour != draft.hour || timePickerState.minute != draft.minute) {
                        viewModel.setTime(timePickerState.hour, timePickerState.minute)
                    }
                }

                val defaultRingtoneTitle = stringResource(R.string.ringtone_default)
                val ringtoneTitle = remember(context, draft.ringtoneUri, defaultRingtoneTitle) {
                    resolveRingtoneTitle(context, draft.ringtoneUri, defaultRingtoneTitle)
                }

                val errorText = uiState.validationError?.let { localizedValidationError(it) }
                val isLocked = uiState.isLocked

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(
                            horizontal = RiseupSpacing.Space24,
                            vertical = RiseupSpacing.Space16,
                        ),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
                ) {
                    if (uiState.lockedUntilMillis != null) {
                        val lockTime = remember(uiState.lockedUntilMillis, is24Hour) {
                            formatLockUntilTime(uiState.lockedUntilMillis!!, ZoneId.systemDefault(), is24Hour)
                        }
                        LockedBanner(message = stringResource(R.string.edit_alarm_locked_banner, lockTime))
                    } else if (uiState.lockError) {
                        LockedBanner(message = stringResource(R.string.error_alarm_locked))
                    }

                    Box(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
                        ) {
                            TimeSection(
                                timePickerState = timePickerState,
                                useKeypadInput = useKeypadInput,
                                onToggleInputMode = { if (!isLocked) useKeypadInput = !useKeypadInput },
                                errorMessage = errorText.takeIf { uiState.validationSection == ValidationSection.TIME },
                                enabled = !isLocked,
                            )
                            RepeatSection(
                                repeatDaysMask = draft.repeatDaysMask,
                                onToggleDay = { if (!isLocked) viewModel.toggleDay(it) },
                                onSelectMask = { if (!isLocked) viewModel.setRepeatMask(it) },
                                enabled = !isLocked,
                            )
                            LabelSection(
                                label = draft.label,
                                onLabelChange = { if (!isLocked) viewModel.setLabel(it) },
                                errorMessage = errorText.takeIf { uiState.validationSection == ValidationSection.LABEL },
                                enabled = !isLocked,
                            )
                            MissionsSection(
                                missions = draft.missions,
                                onMoveUp = { if (!isLocked) viewModel.moveMissionUp(it) },
                                onMoveDown = { if (!isLocked) viewModel.moveMissionDown(it) },
                                onRemove = { if (!isLocked) viewModel.removeMission(it) },
                                onAddClick = {
                                    if (!isLocked) {
                                        if (draft.missions.size >= com.riseup.alarm.AppConfig.MAX_MISSIONS) {
                                            viewModel.addMission(
                                                com.riseup.alarm.data.MissionConfig.Squats(reps = 15),
                                            )
                                        } else {
                                            showMissionSheet = true
                                        }
                                    }
                                },
                                errorMessage = errorText.takeIf { uiState.validationSection == ValidationSection.MISSIONS },
                                enabled = !isLocked,
                                onTryQr = { qr ->
                                    tryQrMatched = false
                                    tryQrCameraUnavailable = false
                                    tryQrMission = qr
                                },
                            )
                            AfterWakeupSection(
                                prepMinutes = draft.prepMinutes,
                                onPrepMinutesChange = { if (!isLocked) viewModel.setPrepMinutes(it) },
                                awakeMonitorEnabled = draft.awakeMonitorEnabled,
                                onAwakeMonitorChange = { if (!isLocked) viewModel.setAwakeMonitorEnabled(it) },
                                errorMessage = errorText.takeIf { uiState.validationSection == ValidationSection.AFTER_WAKEUP },
                                timelapseEnabled = draft.timelapseEnabled,
                                enabled = !isLocked,
                            )
                            SoundSection(
                                ringtoneTitle = ringtoneTitle,
                                onPickRingtone = {
                                    if (!isLocked) {
                                        val existingUri = draft.ringtoneUri?.let { Uri.parse(it) }
                                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                                        }
                                        try {
                                            ringtonePickerLauncher.launch(intent)
                                        } catch (_: ActivityNotFoundException) {
                                            // No ringtone picker installed on this device.
                                        }
                                    }
                                },
                                rampVolume = draft.rampVolume,
                                onRampVolumeChange = { if (!isLocked) viewModel.setRampVolume(it) },
                                vibrate = draft.vibrate,
                                onVibrateChange = { if (!isLocked) viewModel.setVibrate(it) },
                                enabled = !isLocked,
                            )
                            AdvancedAlarmSection(
                                draft = draft,
                                onOpenSheet = { key -> if (!isLocked) viewModel.openAdvancedSheet(key) },
                                errorMessage = errorText.takeIf { uiState.validationSection == ValidationSection.ADVANCED },
                                enabled = !isLocked,
                            )
                        }
                        if (isLocked) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                awaitPointerEvent().changes.forEach { it.consume() }
                                            }
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }
    }

    uiState.draft?.let { draft ->
        AdvancedSettingBottomSheet(
            sheetKey = uiState.activeAdvancedSheet,
            draft = draft,
            viewModel = viewModel,
            onDismiss = { viewModel.openAdvancedSheet(null) },
        )
    }

    if (showMissionSheet) {
        MissionPickerSheet(
            onDismiss = { showMissionSheet = false },
            onAddMission = { mission ->
                showMissionSheet = false
                viewModel.addMission(mission)
            },
        )
    }

    tryQrMission?.let { qrMission ->
        QrTryPreviewDialog(
            mission = qrMission,
            matched = tryQrMatched,
            cameraUnavailable = tryQrCameraUnavailable,
            onMatched = { tryQrMatched = true },
            onCameraUnavailable = { tryQrCameraUnavailable = true },
            onOpenSettings = {
                launchIntentWithAppDetailsFallback(
                    intents = listOf(buildAppDetailsIntent(context.packageName)),
                    packageName = context.packageName,
                    starter = { context.startActivity(it) },
                )
            },
            onDismiss = {
                tryQrMission = null
                tryQrMatched = false
                tryQrCameraUnavailable = false
            },
        )
    }

    ReliabilityGateDialog(
        visible = showReliabilityGateDialog,
        onFixNow = {
            showReliabilityGateDialog = false
            onOpenReliability()
        },
        onSaveAnyway = {
            showReliabilityGateDialog = false
            AppLog.log("E", "ReliabilityGate", "E_GATE_OVERRIDE")
            AppContainer.reliabilityGate.bypassOnce()
            viewModel.save()
        },
        onDismiss = { showReliabilityGateDialog = false },
    )

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = colors.surfaceHigh,
            shape = MaterialTheme.shapes.medium,
            title = {
                Text(
                    text = stringResource(R.string.discard_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        val filesDir = context.filesDir
                        CoroutineScope(NonCancellable + Dispatchers.IO).launch {
                            val allAlarms = runCatching { AppContainer.alarmRepository.observeAll().first() }
                                .getOrDefault(emptyList())
                            PhotoStorage.pruneUnreferencedPhotoFolders(
                                filesDir = filesDir,
                                referencedPhotoIds = PhotoStorage.collectReferencedPhotoIds(allAlarms),
                            )
                        }
                        onBack()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.danger,
                        contentColor = colors.onAccent,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.action_discard),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_keep_editing),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            },
        )
    }
}

@Composable
private fun localizedValidationError(error: AlarmValidationError): String = stringResource(
    when (error) {
        AlarmValidationError.E_TIME_RANGE -> R.string.error_time_range
        AlarmValidationError.E_LABEL_TOO_LONG -> R.string.error_label_too_long
        AlarmValidationError.E_NO_MISSION -> R.string.error_no_mission
        AlarmValidationError.E_TOO_MANY_MISSIONS -> R.string.error_too_many_missions
        AlarmValidationError.E_PREP_RANGE -> R.string.error_prep_range
        AlarmValidationError.E_PREP_RANGE_TL -> R.string.error_prep_range_tl
        AlarmValidationError.E_MISSION_PARAM -> R.string.error_mission_param
        AlarmValidationError.E_EXTRA_LOUD_RANGE -> R.string.error_extra_loud_range
        AlarmValidationError.E_RAMP_RANGE -> R.string.error_ramp_range
        AlarmValidationError.E_MISSION_TIMEOUT_RANGE -> R.string.error_mission_timeout_range
        AlarmValidationError.E_AUTO_DISMISS_RANGE -> R.string.error_auto_dismiss_range
        AlarmValidationError.E_MUTE_LIMIT_RANGE -> R.string.error_mute_limit_range
        AlarmValidationError.E_SNOOZE_RANGE -> R.string.error_snooze_range
        AlarmValidationError.E_SNOOZE_LIMIT_RANGE -> R.string.error_snooze_limit_range
        AlarmValidationError.E_LOCK_VALUE -> R.string.error_lock_value
        AlarmValidationError.E_WAKE_WAIT -> R.string.error_wake_wait
        AlarmValidationError.E_TL_RANGE -> R.string.error_tl_range
        AlarmValidationError.E_QR_MISSING -> R.string.error_qr_missing
        AlarmValidationError.E_QR_LABEL -> R.string.error_qr_label
        AlarmValidationError.E_PHOTO_MISSING -> R.string.error_photo_missing
        AlarmValidationError.E_PHOTO_LABEL -> R.string.error_photo_label
    },
)

@Composable
private fun QrTryPreviewDialog(
    mission: MissionConfig.Qr,
    matched: Boolean,
    cameraUnavailable: Boolean,
    onMatched: () -> Unit,
    onCameraUnavailable: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RiseupSpacing.Space16),
            color = colors.background,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(RiseupSpacing.Space24),
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.qr_try_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_close),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                    }
                }
                when {
                    matched -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.surfaceHigh,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(width = 1.dp, color = colors.success),
                        ) {
                            Text(
                                text = stringResource(R.string.qr_try_matched),
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(RiseupSpacing.Space16),
                            )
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
                                text = stringResource(R.string.action_close),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    cameraUnavailable -> {
                        Text(
                            text = stringResource(R.string.qr_camera_denied),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.danger,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = onOpenSettings,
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
                                text = stringResource(R.string.action_open_settings),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    else -> {
                        QrMissionRunner(
                            config = mission,
                            startProgressJson = "",
                            onProgress = {},
                            onComplete = onMatched,
                            tryMode = true,
                            onTryCameraUnavailable = onCameraUnavailable,
                        )
                    }
                }
            }
        }
    }
}

private fun resolveRingtoneTitle(
    context: Context,
    uriString: String?,
    fallback: String,
): String {
    if (uriString.isNullOrBlank()) return fallback
    return runCatching {
        RingtoneManager.getRingtone(context, Uri.parse(uriString))?.getTitle(context)
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
}
