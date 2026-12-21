package com.riseup.alarm.ui.ringing

import android.Manifest
import android.content.pm.PackageManager
import android.os.StatFs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.MonitorMode
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.timelapse.LOG_CAMERA_UNAVAILABLE
import com.riseup.alarm.timelapse.TIMELAPSE_TEST_DURATION_SEC
import com.riseup.alarm.timelapse.TimelapseRuntime
import com.riseup.alarm.timelapse.formatFreeStorageGb
import com.riseup.alarm.timelapse.shouldAllowTimelapseStart
import com.riseup.alarm.ui.edit.SelectableChip
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.launch

@Composable
fun TimelapseSetupScreen(
    isTestMode: Boolean,
    onStartCapture: () -> Unit,
    onFallbackToScreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var useFrontCamera by rememberSaveable { mutableStateOf(true) }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraFailed by remember { mutableStateOf(false) }
    var freeBytes by remember {
        mutableLongStateOf(
            runCatching { StatFs(context.filesDir.absolutePath).availableBytes }.getOrDefault(0L),
        )
    }

    val freeMb = freeBytes / (1024L * 1024L)
    val enoughStorage = shouldAllowTimelapseStart(freeMb)
    val freeGbText = remember(freeBytes) { formatFreeStorageGb(freeBytes) }

    val handleFallback: () -> Unit = {
        AppLog.log("E", "TimelapseSetup", LOG_CAMERA_UNAVAILABLE)
        TimelapseRuntime.markCameraFallbackVisible(true)
        scope.launch {
            AppContainer.sessionRepository.apply(SessionEvent.SetMonitorMode(MonitorMode.SCREEN))
            onFallbackToScreen()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        if (!granted) {
            handleFallback()
        }
    }

    LaunchedEffect(Unit) {
        freeBytes = runCatching { StatFs(context.filesDir.absolutePath).availableBytes }.getOrDefault(0L)
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space24),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.timelapse_setup_title),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectableChip(
                text = stringResource(R.string.timelapse_camera_front),
                selected = useFrontCamera,
                onClick = { useFrontCamera = true },
            )
            SelectableChip(
                text = stringResource(R.string.timelapse_camera_back),
                selected = !useFrontCamera,
                onClick = { useFrontCamera = false },
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f),
            color = colors.surfaceHigh,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            if (hasPermission && !cameraFailed) {
                var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
                var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
                DisposableEffect(Unit) {
                    onDispose {
                        runCatching { boundProvider?.unbindAll() }
                    }
                }
                LaunchedEffect(previewViewRef, useFrontCamera, hasPermission) {
                    val previewView = previewViewRef ?: return@LaunchedEffect
                    val future = ProcessCameraProvider.getInstance(context)
                    future.addListener(
                        {
                            try {
                                val provider = future.get()
                                boundProvider = provider
                                val preferred = if (useFrontCamera) {
                                    CameraSelector.DEFAULT_FRONT_CAMERA
                                } else {
                                    CameraSelector.DEFAULT_BACK_CAMERA
                                }
                                val selector = when {
                                    provider.hasCamera(preferred) -> preferred
                                    provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                                    provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                                    else -> throw IllegalStateException("No camera")
                                }
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                provider.unbindAll()
                                provider.bindToLifecycle(lifecycleOwner, selector, preview)
                            } catch (err: Exception) {
                                AppLog.log("E", "TimelapseSetup", "$LOG_CAMERA_UNAVAILABLE ${err.javaClass.simpleName}")
                                cameraFailed = true
                                handleFallback()
                            }
                        },
                        ContextCompat.getMainExecutor(context),
                    )
                }
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        }.also { previewViewRef = it }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.medium),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(RiseupSpacing.Space16),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.timelapse_camera_permission_needed),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.timelapse_setup_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.timelapse_storage_line, freeGbText),
            style = MaterialTheme.typography.labelMedium,
            color = if (enoughStorage) colors.textMuted else colors.danger,
            textAlign = TextAlign.Center,
        )
        if (!enoughStorage) {
            Text(
                text = stringResource(R.string.timelapse_storage_blocked),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.danger,
                textAlign = TextAlign.Center,
            )
        }
        Button(
            onClick = {
                val duration = if (isTestMode) TIMELAPSE_TEST_DURATION_SEC else 0
                TimelapseRuntime.startRecording(
                    useFrontCamera = useFrontCamera,
                    testDurationSec = duration,
                    nowMillis = System.currentTimeMillis(),
                )
                onStartCapture()
            },
            enabled = hasPermission && !cameraFailed && enoughStorage,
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
                text = stringResource(R.string.timelapse_start_button),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
