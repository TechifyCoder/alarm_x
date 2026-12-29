package com.riseup.alarm.missions

import android.Manifest
import android.content.pm.PackageManager
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.engine.tryOpenCameraWithRetries
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

private const val QR_CAMERA_LOG_TAG = "QrCamera"

@Composable
fun QrCameraScanner(
    enabled: Boolean,
    torchEnabled: Boolean,
    onTorchAvailableChanged: (Boolean) -> Unit,
    onCodeDecoded: (String) -> Unit,
    onCameraOpenFailed: () -> Unit,
    modifier: Modifier = Modifier,
    clockMillis: () -> Long = System::currentTimeMillis,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var boundAnalysis by remember { mutableStateOf<ImageAnalysis?>(null) }
    var hasFlashUnit by remember { mutableStateOf(false) }

    var isVisible by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    val currentEnabled by rememberUpdatedState(enabled)
    val currentIsVisible by rememberUpdatedState(isVisible)
    val currentTorchEnabled by rememberUpdatedState(torchEnabled)
    val currentOnTorchAvailable by rememberUpdatedState(onTorchAvailableChanged)
    val currentOnCodeDecoded by rememberUpdatedState(onCodeDecoded)
    val currentOnCameraOpenFailed by rememberUpdatedState(onCameraOpenFailed)

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val throttle = remember { QrDecodeThrottle(QR_MIN_FRAME_INTERVAL_MS) }
    val reader = remember { createQrMultiFormatReader() }

    fun releaseCamera(notifyState: Boolean) {
        runCatching {
            if (hasFlashUnit) {
                boundCamera?.cameraControl?.enableTorch(false)
            }
        }
        runCatching { boundAnalysis?.clearAnalyzer() }
        runCatching { boundProvider?.unbindAll() }
        boundCamera = null
        boundAnalysis = null
        if (notifyState && hasFlashUnit) {
            hasFlashUnit = false
            currentOnTorchAvailable(false)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isVisible = true
                Lifecycle.Event.ON_STOP -> {
                    isVisible = false
                    releaseCamera(notifyState = true)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            releaseCamera(notifyState = false)
            runCatching { analysisExecutor.shutdownNow() }
        }
    }

    LaunchedEffect(boundCamera, hasFlashUnit, torchEnabled, enabled, isVisible) {
        val camera = boundCamera ?: return@LaunchedEffect
        if (hasFlashUnit) {
            runCatching { camera.cameraControl.enableTorch(torchEnabled && enabled && isVisible) }
        }
    }

    LaunchedEffect(previewViewRef, enabled, isVisible) {
        val previewView = previewViewRef ?: return@LaunchedEffect
        if (!enabled || !isVisible) {
            releaseCamera(notifyState = true)
            return@LaunchedEffect
        }

        throttle.reset()
        val opened = tryOpenCameraWithRetries(QR_CAMERA_MAX_TRIES) { attempt ->
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPermission) {
                AppLog.log("W", QR_CAMERA_LOG_TAG, "camera attempt $attempt missing permission")
                return@tryOpenCameraWithRetries false
            }

            val success = suspendCancellableCoroutine<Boolean> { cont ->
                val future = ProcessCameraProvider.getInstance(context)
                future.addListener(
                    {
                        try {
                            val provider = future.get()
                            boundProvider = provider
                            val selector = when {
                                provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) ->
                                    CameraSelector.DEFAULT_BACK_CAMERA
                                provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) ->
                                    CameraSelector.DEFAULT_FRONT_CAMERA
                                else -> throw IllegalStateException("No camera")
                            }
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                try {
                                    if (!currentEnabled || !currentIsVisible) return@setAnalyzer
                                    val nowMs = clockMillis()
                                    if (!throttle.shouldDecode(nowMs)) return@setAnalyzer
                                    val planes = imageProxy.planes
                                    if (planes.isEmpty()) return@setAnalyzer
                                    val yPlane = planes[0]
                                    val yBytes = extractLuminancePlane(
                                        planeBuffer = yPlane.buffer,
                                        rowStride = yPlane.rowStride,
                                        pixelStride = yPlane.pixelStride,
                                        width = imageProxy.width,
                                        height = imageProxy.height,
                                    )
                                    val decoded = decodeLuminanceWithZxing(
                                        luminance = yBytes,
                                        width = imageProxy.width,
                                        height = imageProxy.height,
                                        rotationDegrees = imageProxy.imageInfo.rotationDegrees,
                                        reader = reader,
                                    )
                                    if (!decoded.isNullOrEmpty()) {
                                        ContextCompat.getMainExecutor(context).execute {
                                            if (currentEnabled && currentIsVisible) {
                                                currentOnCodeDecoded(decoded)
                                            }
                                        }
                                    }
                                } catch (_: Exception) {
                                    // Ignore transient frame decode failure.
                                } finally {
                                    imageProxy.close()
                                }
                            }
                            provider.unbindAll()
                            val camera = provider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                analysis,
                            )
                            boundCamera = camera
                            boundAnalysis = analysis
                            val flashAvailable = runCatching { camera.cameraInfo.hasFlashUnit() }.getOrDefault(false)
                            hasFlashUnit = flashAvailable
                            currentOnTorchAvailable(flashAvailable)
                            if (flashAvailable && currentTorchEnabled && currentEnabled && currentIsVisible) {
                                runCatching { camera.cameraControl.enableTorch(true) }
                            }
                            if (cont.isActive) cont.resume(true)
                        } catch (err: Exception) {
                            AppLog.log(
                                "W",
                                QR_CAMERA_LOG_TAG,
                                "camera attempt $attempt failed ${err.javaClass.simpleName}",
                            )
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    ContextCompat.getMainExecutor(context),
                )
            }
            if (!success && attempt < QR_CAMERA_MAX_TRIES) {
                delay(250L)
            }
            success
        }

        if (!opened && currentEnabled && isVisible) {
            releaseCamera(notifyState = true)
            currentOnCameraOpenFailed()
        }
    }

    AndroidView(
        factory = { ctx ->
            PreviewView(ctx).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }.also { previewViewRef = it }
        },
        modifier = modifier
            .fillMaxSize()
            .clip(MaterialTheme.shapes.medium),
    )
}
