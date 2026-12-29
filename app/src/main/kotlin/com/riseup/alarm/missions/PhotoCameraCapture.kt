package com.riseup.alarm.missions

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

private const val PHOTO_CAMERA_LOG_TAG = "PhotoCamera"
private const val PHOTO_CAMERA_MAX_TRIES = 3
private const val PHOTO_CAPTURE_TIMEOUT_MS = 3_000L

@Composable
fun PhotoCameraCapture(
    enabled: Boolean,
    captureTrigger: Int,
    onFrameCaptured: (Bitmap) -> Unit,
    onCaptureFailed: () -> Unit,
    onCameraOpenFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundAnalysis by remember { mutableStateOf<ImageAnalysis?>(null) }
    var cameraReady by remember { mutableStateOf(false) }

    var isVisible by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    val currentEnabled by rememberUpdatedState(enabled)
    val currentIsVisible by rememberUpdatedState(isVisible)
    val currentOnFrameCaptured by rememberUpdatedState(onFrameCaptured)
    val currentOnCaptureFailed by rememberUpdatedState(onCaptureFailed)
    val currentOnCameraOpenFailed by rememberUpdatedState(onCameraOpenFailed)

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val requestedTrigger = remember { AtomicInteger(0) }
    val handledTrigger = remember { AtomicInteger(0) }

    fun releaseCamera() {
        cameraReady = false
        runCatching { boundAnalysis?.clearAnalyzer() }
        runCatching { boundProvider?.unbindAll() }
        boundAnalysis = null
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isVisible = true
                Lifecycle.Event.ON_STOP -> {
                    isVisible = false
                    releaseCamera()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            releaseCamera()
            runCatching { analysisExecutor.shutdownNow() }
        }
    }

    LaunchedEffect(captureTrigger, enabled, isVisible) {
        if (captureTrigger <= 0 || captureTrigger <= requestedTrigger.get()) return@LaunchedEffect
        if (!enabled || !isVisible) {
            currentOnCaptureFailed()
            return@LaunchedEffect
        }
        requestedTrigger.set(captureTrigger)
        delay(PHOTO_CAPTURE_TIMEOUT_MS)
        if (handledTrigger.get() < captureTrigger && currentEnabled && currentIsVisible) {
            handledTrigger.set(captureTrigger)
            currentOnCaptureFailed()
        }
    }

    LaunchedEffect(previewViewRef, enabled, isVisible) {
        val previewView = previewViewRef ?: return@LaunchedEffect
        if (!enabled || !isVisible) {
            releaseCamera()
            return@LaunchedEffect
        }

        val opened = tryOpenCameraWithRetries(PHOTO_CAMERA_MAX_TRIES) { attempt ->
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPermission) {
                AppLog.log("W", PHOTO_CAMERA_LOG_TAG, "camera attempt $attempt missing permission")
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
                                    val target = requestedTrigger.get()
                                    if (!currentEnabled || !currentIsVisible || target <= handledTrigger.get()) {
                                        return@setAnalyzer
                                    }
                                    handledTrigger.set(target)
                                    val upright = imageProxyToUprightBitmap(imageProxy)
                                    if (upright != null) {
                                        ContextCompat.getMainExecutor(context).execute {
                                            if (currentEnabled && currentIsVisible) {
                                                currentOnFrameCaptured(upright)
                                            } else {
                                                upright.recycle()
                                            }
                                        }
                                    } else {
                                        ContextCompat.getMainExecutor(context).execute {
                                            currentOnCaptureFailed()
                                        }
                                    }
                                } catch (_: Exception) {
                                    ContextCompat.getMainExecutor(context).execute {
                                        currentOnCaptureFailed()
                                    }
                                } finally {
                                    imageProxy.close()
                                }
                            }
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                analysis,
                            )
                            boundAnalysis = analysis
                            cameraReady = true
                            if (cont.isActive) cont.resume(true)
                        } catch (err: Exception) {
                            AppLog.log(
                                "W",
                                PHOTO_CAMERA_LOG_TAG,
                                "camera attempt $attempt failed ${err.javaClass.simpleName}",
                            )
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    ContextCompat.getMainExecutor(context),
                )
            }
            if (!success && attempt < PHOTO_CAMERA_MAX_TRIES) {
                delay(250L)
            }
            success
        }

        if (!opened && currentEnabled && isVisible) {
            releaseCamera()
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

private fun imageProxyToUprightBitmap(imageProxy: ImageProxy): Bitmap? {
    val base = runCatching { imageProxy.toBitmap() }.getOrNull() ?: return null
    val rotation = imageProxy.imageInfo.rotationDegrees
    if (rotation == 0) return base
    return try {
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(base, 0, 0, base.width, base.height, matrix, true)
        if (rotated !== base) {
            base.recycle()
        }
        rotated
    } catch (_: Exception) {
        base
    }
}
