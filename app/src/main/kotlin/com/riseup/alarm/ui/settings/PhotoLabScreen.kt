package com.riseup.alarm.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.PHOTO_DEFAULT_LABEL
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.missions.PhotoCameraCapture
import com.riseup.alarm.missions.PhotoMatchResult
import com.riseup.alarm.missions.PhotoMatcher
import com.riseup.alarm.missions.PhotoStorage
import com.riseup.alarm.missions.QrCameraPermissionState
import com.riseup.alarm.missions.computeRequiredPercent
import com.riseup.alarm.missions.decideQrCameraPermissionState
import com.riseup.alarm.reliability.buildAppDetailsIntent
import com.riseup.alarm.reliability.launchIntentWithAppDetailsFallback
import com.riseup.alarm.ui.edit.SelectableChip
import com.riseup.alarm.ui.home.formatAlarmTime
import com.riseup.alarm.ui.icons.ArrowBackOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PhotoLabMissionOption(
    val key: String,
    val title: String,
    val mission: MissionConfig.Photo,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoLabScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }

    val alarms by AppContainer.alarmRepository.observeAll().collectAsStateWithLifecycle(
        initialValue = emptyList(),
    )
    val devConfig by AppContainer.devConfigStore.config.collectAsStateWithLifecycle(
        initialValue = DevConfig(),
    )

    val options = remember(alarms, is24Hour) {
        buildList {
            for (alarm in alarms) {
                val timeText = formatAlarmTime(alarm.hour, alarm.minute, is24Hour)
                decodeMissions(alarm.missionsJson)
                    .filterIsInstance<MissionConfig.Photo>()
                    .forEachIndexed { idx, photo ->
                        val label = photo.label.ifBlank { PHOTO_DEFAULT_LABEL }
                        add(
                            PhotoLabMissionOption(
                                key = "${alarm.id}_${idx}_${photo.photoId}",
                                title = "$timeText - $label",
                                mission = photo,
                            ),
                        )
                    }
            }
        }
    }

    var selectedKey by remember { mutableStateOf<String?>(null) }
    val selectedOption = remember(options, selectedKey) {
        options.firstOrNull { it.key == selectedKey } ?: options.firstOrNull()
    }

    var captureTrigger by remember { mutableIntStateOf(0) }
    var evaluating by remember { mutableStateOf(false) }
    var missingRefs by remember { mutableStateOf(false) }
    var cameraUnavailable by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<PhotoMatchResult?>(null) }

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

    LaunchedEffect(Unit) {
        hasCameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        cameraPermissionAsked = AppContainer.alarmMetaStore.hasAskedQrCameraPermission()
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
                    cameraUnavailable = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(selectedOption?.mission?.photoId) {
        lastResult = null
        missingRefs = false
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RiseupSpacing.Space12, vertical = RiseupSpacing.Space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    ArrowBackOutlineIcon(tint = colors.textPrimary)
                }
                Text(
                    text = stringResource(R.string.title_photo_lab),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        ) {
            if (selectedOption == null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.photo_lab_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textMuted,
                        modifier = Modifier.padding(RiseupSpacing.Space16),
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.photo_lab_select_mission),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                ) {
                    options.forEach { option ->
                        SelectableChip(
                            text = option.title,
                            selected = option.key == selectedOption.key,
                            onClick = { selectedKey = option.key },
                        )
                    }
                }

                val permissionState = decideQrCameraPermissionState(
                    hasPermission = hasCameraPermission,
                    permissionAsked = cameraPermissionAsked,
                    shouldShowRationale = context.shouldShowPhotoRationaleSafe(),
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
                        Button(
                            onClick = {
                                scope.launch { AppContainer.alarmMetaStore.markQrCameraPermissionAsked() }
                                cameraPermissionAsked = true
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            },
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
                                text = stringResource(R.string.qr_camera_allow),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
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
                        Button(
                            onClick = {
                                launchIntentWithAppDetailsFallback(
                                    intents = listOf(buildAppDetailsIntent(context.packageName)),
                                    packageName = context.packageName,
                                    starter = { context.startActivity(it) },
                                )
                            },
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
                    QrCameraPermissionState.GRANTED -> {
                        if (cameraUnavailable) {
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
                                    captureTrigger = captureTrigger,
                                    onFrameCaptured = { capturedBitmap ->
                                        val activeMission = selectedOption.mission
                                        val cfg = devConfig.clamped()
                                        scope.launch {
                                            try {
                                                val evaluated = withContext(Dispatchers.Default) {
                                                    val refs = PhotoStorage.loadReferencePhotos(
                                                        context.filesDir,
                                                        activeMission.photoId,
                                                    )
                                                    if (refs.isEmpty()) {
                                                        null
                                                    } else {
                                                        try {
                                                            PhotoMatcher.match(
                                                                captured = capturedBitmap,
                                                                references = refs,
                                                                hammingMax = cfg.photoHammingMax,
                                                                corrMin = cfg.photoCorrMin,
                                                            )
                                                        } finally {
                                                            refs.forEach { if (!it.isRecycled) it.recycle() }
                                                        }
                                                    }
                                                }
                                                if (evaluated == null) {
                                                    missingRefs = true
                                                    lastResult = null
                                                } else {
                                                    missingRefs = false
                                                    lastResult = evaluated
                                                }
                                            } finally {
                                                if (!capturedBitmap.isRecycled) {
                                                    capturedBitmap.recycle()
                                                }
                                                evaluating = false
                                            }
                                        }
                                    },
                                    onCaptureFailed = { evaluating = false },
                                    onCameraOpenFailed = {
                                        evaluating = false
                                        cameraUnavailable = true
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            Button(
                                onClick = {
                                    if (!evaluating) {
                                        evaluating = true
                                        captureTrigger += 1
                                    }
                                },
                                enabled = !evaluating,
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
                                    text = stringResource(
                                        if (evaluating) R.string.photo_checking else R.string.photo_take_button,
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }

                        if (missingRefs) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.surfaceHigh,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(width = 1.dp, color = colors.danger),
                            ) {
                                Text(
                                    text = stringResource(R.string.photo_lab_missing_refs),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.danger,
                                    modifier = Modifier.padding(RiseupSpacing.Space16),
                                )
                            }
                        }

                        lastResult?.let { result ->
                            val borderColor = if (result.passed) colors.success else colors.danger
                            val statusText = stringResource(
                                if (result.passed) R.string.photo_lab_pass else R.string.photo_lab_fail,
                            )
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.surface,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(width = 1.dp, color = borderColor),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(RiseupSpacing.Space16),
                                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                                ) {
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = if (result.passed) colors.success else colors.danger,
                                    )
                                    if (result.rejectedDarkOrBlank) {
                                        Text(
                                            text = stringResource(R.string.photo_dark_or_blank),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = colors.danger,
                                        )
                                    } else {
                                        val cfg = devConfig.clamped()
                                        val requiredPct = computeRequiredPercent(cfg.photoCorrMin)
                                        Text(
                                            text = "${stringResource(R.string.photo_score_match, result.matchPercent)} · ${stringResource(R.string.photo_score_needs, requiredPct)}",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = colors.textPrimary,
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.photo_lab_hamming,
                                                result.hammingDistance,
                                                cfg.photoHammingMax,
                                            ),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = colors.textMuted,
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.photo_lab_correlation,
                                                String.format(Locale.US, "%.2f", result.correlation),
                                                String.format(Locale.US, "%.2f", cfg.photoCorrMin),
                                            ),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = colors.textMuted,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            PhotoThresholdsCard(
                config = devConfig,
                onChange = { next ->
                    scope.launch { AppContainer.devConfigStore.setConfig(next) }
                },
                onReset = {
                    scope.launch {
                        val current = AppContainer.devConfigStore.current()
                        AppContainer.devConfigStore.setConfig(
                            current.copy(
                                photoHammingMax = DevConfig.DEFAULT_PHOTO_HAMMING_MAX,
                                photoCorrMin = DevConfig.DEFAULT_PHOTO_CORR_MIN,
                            ),
                        )
                    }
                },
            )
        }
    }
}

private fun Context.shouldShowPhotoRationaleSafe(): Boolean {
    val activity = findPhotoLabActivitySafe() ?: return true
    return ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
}

private tailrec fun Context.findPhotoLabActivitySafe(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findPhotoLabActivitySafe()
    else -> null
}
