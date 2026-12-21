package com.riseup.alarm.timelapse

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.view.Surface
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.riseup.alarm.AppContainer
import com.riseup.alarm.MainActivity
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.SessionEvent
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val ENCODE_TAG = "TimelapseEncode"
private const val CODEC_TIMEOUT_US = 10_000L

class TimelapseEncodeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelled = AtomicBoolean(false)
    private var encodeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppContainer.init(applicationContext)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val actionCancel = intent?.getBooleanExtra(EXTRA_CANCEL_ENCODE, false) == true
        if (actionCancel) {
            cancelled.set(true)
            encodeJob?.cancel()
            val sid = TimelapseEncodeRuntime.snapshot.value.sessionId
            clearPendingEncodeMarker(filesDir, expectedSessionId = sid.takeIf { it.isNotBlank() })
            TimelapseEncodeRuntime.markCancelled(sid)
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID)?.takeIf { it.isNotBlank() }
            ?: readPendingEncodeMarker(filesDir)
            ?: scanUnfinishedTimelapses(filesDir).firstOrNull()?.sessionId
        if (sessionId.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        cancelled.set(false)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        val startedOk = runCatching {
            ServiceCompat.startForeground(
                this,
                TIMELAPSE_ENCODE_NOTIFICATION_ID,
                buildProgressNotification(0),
                fgsType,
            )
        }.onFailure { err ->
            AppLog.log("E", ENCODE_TAG, "$LOG_ENCODE_FAILED FGS_${err.javaClass.simpleName}")
        }.isSuccess

        if (!startedOk) {
            TimelapseEncodeRuntime.markFailed(sessionId, "foreground_start_failed")
            postFailureNotification(sessionId)
            stopSelf()
            return START_NOT_STICKY
        }

        if (encodeJob?.isActive == true) {
            return START_STICKY
        }

        isRunning = true
        TimelapseEncodeRuntime.begin(sessionId)
        encodeJob = serviceScope.launch {
            try {
                // Allow TimelapseService onDestroy to flush meta.json if just stopped.
                var waitAttempts = 0
                while (TimelapseService.isRunning && waitAttempts < 20 && !cancelled.get()) {
                    delay(100L)
                    waitAttempts++
                }

                val keepFrames = runCatching {
                    AppContainer.settingsStore.settings.first().keepOriginalFrames
                }.getOrDefault(false)

                var lastNotifiedPct = -1
                val backend = AndroidTimelapseEncodeBackend(applicationContext)
                val outcome = runTimelapseEncodePipeline(
                    filesDir = filesDir,
                    cacheDir = cacheDir,
                    sessionId = sessionId,
                    keepOriginalFrames = keepFrames,
                    backend = backend,
                    isCancelled = { cancelled.get() },
                    onProgress = { pct ->
                        TimelapseEncodeRuntime.updatePercent(pct)
                        if (pct != lastNotifiedPct && (pct % 5 == 0 || pct == 100)) {
                            lastNotifiedPct = pct
                            updateProgressNotification(pct)
                        }
                    },
                    logWarn = { msg -> AppLog.log("W", ENCODE_TAG, msg) },
                    logError = { msg -> AppLog.log("E", ENCODE_TAG, msg) },
                )

                when (outcome) {
                    TimelapseEncodeOutcome.NoFrames -> {
                        TimelapseEncodeRuntime.markNoFrames(sessionId)
                    }
                    TimelapseEncodeOutcome.Cancelled -> {
                        TimelapseEncodeRuntime.markCancelled(sessionId)
                    }
                    is TimelapseEncodeOutcome.Failed -> {
                        TimelapseEncodeRuntime.markFailed(sessionId, outcome.reason)
                        postFailureNotification(sessionId)
                    }
                    is TimelapseEncodeOutcome.Succeeded -> {
                        AppContainer.sessionRepository.apply(
                            SessionEvent.SetTimelapseUri(outcome.uriString),
                        )
                        TimelapseEncodeRuntime.markSucceeded(
                            sessionId = sessionId,
                            uri = outcome.uriString,
                            savedFilePath = outcome.savedFilePath,
                        )
                        NotificationManagerCompat.from(applicationContext)
                            .cancel(TIMELAPSE_FAIL_NOTIFICATION_ID)
                        AppLog.log(
                            "I",
                            ENCODE_TAG,
                            "encoded frames=${outcome.encodedFrames} size=${outcome.width}x${outcome.height}",
                        )
                    }
                }
            } finally {
                stopSelfSafely()
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        encodeJob?.cancel()
        serviceScope.cancel()
        isRunning = false
        super.onDestroy()
    }

    private fun stopSelfSafely() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isRunning = false
        stopSelf()
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            TIMELAPSE_ENCODE_CHANNEL_ID,
            getString(R.string.notification_channel_timelapse_encode),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateProgressNotification(percent: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(TIMELAPSE_ENCODE_NOTIFICATION_ID, buildProgressNotification(percent))
        }
    }

    private fun buildProgressNotification(percent: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN_TIMELAPSE_ENCODE, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            TIMELAPSE_ENCODE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, TIMELAPSE_ENCODE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.timelapse_encode_notif_progress, percent.coerceIn(0, 100)))
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingOpen)
            .build()
    }

    private fun postFailureNotification(sessionId: String) {
        val retryIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN_TIMELAPSE_ENCODE, true)
            putExtra(EXTRA_SESSION_ID, sessionId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingRetry = PendingIntent.getActivity(
            this,
            TIMELAPSE_FAIL_NOTIFICATION_ID,
            retryIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, TIMELAPSE_ENCODE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.timelapse_encode_failed_notif))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pendingRetry)
            .build()
        runCatching {
            NotificationManagerCompat.from(this).notify(TIMELAPSE_FAIL_NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val EXTRA_CANCEL_ENCODE = "cancel_encode"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context, sessionId: String) {
            val appCtx = context.applicationContext
            TimelapseEncodeRuntime.begin(sessionId)
            val intent = Intent(appCtx, TimelapseEncodeService::class.java).apply {
                putExtra(EXTRA_SESSION_ID, sessionId)
            }
            ContextCompat.startForegroundService(appCtx, intent)
        }

        fun cancelEncode(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, TimelapseEncodeService::class.java).apply {
                putExtra(EXTRA_CANCEL_ENCODE, true)
            }
            runCatching { appCtx.startService(intent) }
        }

        fun cleanupOrphanedPendingRows(context: Context) {
            cleanupPendingMediaStoreRows(context.applicationContext)
        }
    }
}

internal fun cleanupPendingMediaStoreRows(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
    runCatching {
        val where = "${MediaStore.MediaColumns.IS_PENDING} = 1 AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?"
        val args = arrayOf(context.packageName)
        context.contentResolver.delete(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, where, args)
    }
}

private class AndroidBitmapHandle(val bitmap: Bitmap) : EncodedBitmapHandle {
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height
    override fun recycle() {
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
    }
}

private class AndroidTimelapseEncodeBackend(
    private val context: Context,
) : TimelapseEncodeBackend {

    override fun probeImageDimensions(file: File): Pair<Int, Int>? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) {
            opts.outWidth to opts.outHeight
        } else {
            null
        }
    }

    override fun decodeFrame(file: File): EncodedBitmapHandle? {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        return AndroidBitmapHandle(bitmap)
    }

    override fun openSession(
        outputFile: File,
        width: Int,
        height: Int,
        bitrateBps: Int,
    ): FrameEncodeSession = AndroidAvcSurfaceEncodeSession(outputFile, width, height, bitrateBps)

    override fun verifyDurationMs(outputFile: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(outputFile.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    override fun publishVideo(
        cacheFile: File,
        displayName: String,
        isCancelled: () -> Boolean,
    ): PublishedVideoResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Riseup")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("MediaStore insert returned null")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(cacheFile).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (isCancelled()) throw IOException("cancelled")
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                        }
                        out.flush()
                    }
                } ?: throw IOException("openOutputStream returned null")

                val publishValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, publishValues, null, null)
                return PublishedVideoResult(uriString = uri.toString(), savedFilePath = "")
            } catch (err: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw err
            }
        } else {
            val moviesDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                ?: File(context.filesDir, Environment.DIRECTORY_MOVIES).apply { mkdirs() }
            if (!moviesDir.exists()) moviesDir.mkdirs()
            val destFile = File(moviesDir, displayName)
            try {
                FileOutputStream(destFile).use { out ->
                    FileInputStream(cacheFile).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (isCancelled()) throw IOException("cancelled")
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                        }
                        out.flush()
                    }
                }
                AppLog.log("I", ENCODE_TAG, "timelapse api28 saved path=${destFile.absolutePath}")
                val shareUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    destFile,
                )
                return PublishedVideoResult(
                    uriString = shareUri.toString(),
                    savedFilePath = destFile.absolutePath,
                )
            } catch (err: Exception) {
                runCatching { if (destFile.exists()) destFile.delete() }
                throw err
            }
        }
    }

    override fun cleanupPendingGalleryRows() {
        cleanupPendingMediaStoreRows(context)
    }
}

private class AndroidAvcSurfaceEncodeSession(
    outputFile: File,
    private val width: Int,
    private val height: Int,
    bitrateBps: Int,
) : FrameEncodeSession {

    private val codec: MediaCodec
    private val inputSurface: Surface
    private val muxer: MediaMuxer
    private val bufferInfo = MediaCodec.BufferInfo()
    private val writeInfo = MediaCodec.BufferInfo()
    private var trackIndex = -1
    private var muxerStarted = false
    private var writtenFrameIndex = 0

    init {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, TIMELAPSE_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, TIMELAPSE_I_FRAME_INTERVAL_SEC)
        }
        val avcEncoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) } }
        if (avcEncoders.isEmpty()) {
            val allCodecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .joinToString(",") { it.name }
            throw IllegalStateException("No AVC encoder available; codecs=$allCodecs")
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        codec.start()
        outputFile.parentFile?.mkdirs()
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    override fun submitFrame(bitmap: EncodedBitmapHandle, presentationTimeUs: Long) {
        val androidBitmap = (bitmap as AndroidBitmapHandle).bitmap
        val canvas = inputSurface.lockHardwareCanvas()
        try {
            canvas.drawBitmap(androidBitmap, null, Rect(0, 0, width, height), null)
        } finally {
            inputSurface.unlockCanvasAndPost(canvas)
        }
        drainEncoder(endOfStream = false)
    }

    override fun finish() {
        codec.signalEndOfInputStream()
        drainEncoder(endOfStream = true)
        releaseResources(stopMuxer = true)
    }

    override fun abort() {
        releaseResources(stopMuxer = false)
    }

    private fun drainEncoder(endOfStream: Boolean) {
        while (true) {
            val status = codec.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (muxerStarted) {
                        throw IllegalStateException("Format changed twice")
                    }
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
                status >= 0 -> {
                    val encodedData = codec.getOutputBuffer(status)
                    try {
                        if (encodedData != null && bufferInfo.size > 0 &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                            muxerStarted
                        ) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            // Stamp exact 30 fps frame timestamps (index * 33_333 us) regardless of draw speed.
                            writeInfo.set(
                                bufferInfo.offset,
                                bufferInfo.size,
                                computeFramePtsUs(writtenFrameIndex),
                                bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv(),
                            )
                            muxer.writeSampleData(trackIndex, encodedData, writeInfo)
                            writtenFrameIndex++
                        }
                    } finally {
                        codec.releaseOutputBuffer(status, false)
                    }
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun releaseResources(stopMuxer: Boolean) {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { inputSurface.release() }
        if (stopMuxer && muxerStarted) {
            runCatching { muxer.stop() }
        }
        runCatching { muxer.release() }
    }
}

fun extractVideoThumbnail(context: Context, uriString: String): Bitmap? {
    if (uriString.isBlank()) return null
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, Uri.parse(uriString))
        retriever.getFrameAtTime(0L)
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}
