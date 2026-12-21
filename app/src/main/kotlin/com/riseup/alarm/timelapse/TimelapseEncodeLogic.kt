package com.riseup.alarm.timelapse

import android.content.Intent
import android.net.Uri
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val TIMELAPSE_FPS = 30
const val TIMELAPSE_I_FRAME_INTERVAL_SEC = 1
const val TIMELAPSE_FRAME_PTS_US = 33_333L
const val TIMELAPSE_BITRATE_MIN_BPS = 1_000_000L
const val TIMELAPSE_BITRATE_MAX_BPS = 8_000_000L

const val TIMELAPSE_ENCODE_CHANNEL_ID = "timelapse_encode"
const val TIMELAPSE_ENCODE_NOTIFICATION_ID = 1009
const val TIMELAPSE_FAIL_NOTIFICATION_ID = 1010

const val LOG_FRAME_SKIPPED = "E_FRAME_SKIPPED"
const val LOG_ENCODE_FAILED = "E_ENCODE_FAILED"
const val EXTRA_OPEN_TIMELAPSE_ENCODE = "open_timelapse_encode"

private const val ENCODING_MARKER_FILE = ".encoding_session"
private val FRAME_FILE_REGEX = Regex("""frame_(\d+)\.jpg""")
private val DISPLAY_NAME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd_HHmm", Locale.US)

enum class TimelapseEncodeStatus {
    IDLE,
    ENCODING,
    NO_FRAMES,
    CANCELLED,
    FAILED,
    SUCCEEDED,
}

data class TimelapseEncodeUiSnapshot(
    val status: TimelapseEncodeStatus = TimelapseEncodeStatus.IDLE,
    val sessionId: String = "",
    val percent: Int = 0,
    val encodedUri: String = "",
    val savedFilePath: String = "",
    val failureReason: String = "",
)

object TimelapseEncodeRuntime {
    private val _snapshot = MutableStateFlow(TimelapseEncodeUiSnapshot())
    val snapshot: StateFlow<TimelapseEncodeUiSnapshot> = _snapshot.asStateFlow()

    fun begin(sessionId: String) {
        _snapshot.value = TimelapseEncodeUiSnapshot(
            status = TimelapseEncodeStatus.ENCODING,
            sessionId = sessionId,
            percent = 0,
        )
    }

    fun updatePercent(percent: Int) {
        val current = _snapshot.value
        if (current.status == TimelapseEncodeStatus.ENCODING) {
            _snapshot.value = current.copy(percent = percent.coerceIn(0, 100))
        }
    }

    fun markNoFrames(sessionId: String) {
        _snapshot.value = TimelapseEncodeUiSnapshot(
            status = TimelapseEncodeStatus.NO_FRAMES,
            sessionId = sessionId,
            percent = 0,
        )
    }

    fun markCancelled(sessionId: String) {
        _snapshot.value = TimelapseEncodeUiSnapshot(
            status = TimelapseEncodeStatus.CANCELLED,
            sessionId = sessionId,
            percent = 0,
        )
    }

    fun markFailed(sessionId: String, reason: String) {
        _snapshot.value = TimelapseEncodeUiSnapshot(
            status = TimelapseEncodeStatus.FAILED,
            sessionId = sessionId,
            failureReason = reason,
        )
    }

    fun markSucceeded(sessionId: String, uri: String, savedFilePath: String = "") {
        _snapshot.value = TimelapseEncodeUiSnapshot(
            status = TimelapseEncodeStatus.SUCCEEDED,
            sessionId = sessionId,
            percent = 100,
            encodedUri = uri,
            savedFilePath = savedFilePath,
        )
    }

    fun reset() {
        _snapshot.value = TimelapseEncodeUiSnapshot()
    }
}

data class UnfinishedTimelapseInfo(
    val sessionId: String,
    val frameCount: Int,
    val startedAt: Long,
)

fun computeEncodeBitrate(width: Int, height: Int): Int {
    val safeW = roundDownEven(width).toLong()
    val safeH = roundDownEven(height).toLong()
    return (safeW * safeH * 4L)
        .coerceIn(TIMELAPSE_BITRATE_MIN_BPS, TIMELAPSE_BITRATE_MAX_BPS)
        .toInt()
}

fun computeFramePtsUs(frameIndex: Int): Long =
    frameIndex.coerceAtLeast(0).toLong() * TIMELAPSE_FRAME_PTS_US

fun resolveEncodeSize(
    meta: TimelapseMeta?,
    firstFrameDimensions: Pair<Int, Int>?,
): Pair<Int, Int>? {
    val candidate = when {
        meta != null && meta.width > 0 && meta.height > 0 -> meta.width to meta.height
        firstFrameDimensions != null && firstFrameDimensions.first > 0 && firstFrameDimensions.second > 0 ->
            firstFrameDimensions
        else -> return null
    }
    return roundDownEven(candidate.first) to roundDownEven(candidate.second)
}

fun isEncodedDurationValid(
    durationMs: Long,
    frameCount: Int,
): Boolean {
    if (frameCount <= 0 || durationMs <= 0L) return false
    val expectedMs = (frameCount.toDouble() / TIMELAPSE_FPS.toDouble()) * 1_000.0
    val toleranceMs = max(expectedMs * 0.10, 50.0)
    return abs(durationMs.toDouble() - expectedMs) <= toleranceMs
}

fun formatEncodeDisplayName(
    nowMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val stamp = Instant.ofEpochMilli(nowMillis).atZone(zoneId).format(DISPLAY_NAME_FORMATTER)
    return "Riseup_$stamp.mp4"
}

fun buildPlayVideoIntent(uri: Uri): Intent =
    Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "video/mp4")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

fun buildShareVideoIntent(uri: Uri): Intent =
    Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

fun scanFrameFiles(sessionDir: File): List<File> {
    if (!sessionDir.isDirectory) return emptyList()
    return sessionDir.listFiles()
        ?.mapNotNull { file ->
            val match = FRAME_FILE_REGEX.matchEntire(file.name) ?: return@mapNotNull null
            val num = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            num to file
        }
        ?.sortedBy { it.first }
        ?.map { it.second }
        ?: emptyList()
}

fun scanUnfinishedTimelapses(filesDir: File): List<UnfinishedTimelapseInfo> {
    val root = File(filesDir, "timelapse")
    if (!root.isDirectory) return emptyList()
    return root.listFiles()
        ?.mapNotNull { dir ->
            if (!dir.isDirectory || dir.name.startsWith(".")) return@mapNotNull null
            val metaFile = File(dir, "meta.json")
            val meta = decodeTimelapseMeta(runCatching { metaFile.readText() }.getOrNull())
            if (meta?.finished == true) return@mapNotNull null
            val frames = scanFrameFiles(dir)
            if (frames.isEmpty()) return@mapNotNull null
            UnfinishedTimelapseInfo(
                sessionId = dir.name,
                frameCount = frames.size,
                startedAt = meta?.startedAt ?: dir.lastModified(),
            )
        }
        ?.sortedByDescending { it.startedAt }
        ?: emptyList()
}

fun deleteUnfinishedTimelapse(filesDir: File, sessionId: String): Boolean {
    val dir = File(filesDir, "timelapse/$sessionId")
    clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
    return if (dir.exists()) dir.deleteRecursively() else true
}

fun writePendingEncodeMarker(filesDir: File, sessionId: String) {
    val root = File(filesDir, "timelapse").apply { mkdirs() }
    runCatching { File(root, ENCODING_MARKER_FILE).writeText(sessionId) }
}

fun readPendingEncodeMarker(filesDir: File): String? {
    val marker = File(filesDir, "timelapse/$ENCODING_MARKER_FILE")
    if (!marker.isFile) return null
    return runCatching { marker.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
}

fun clearPendingEncodeMarker(filesDir: File, expectedSessionId: String? = null) {
    val marker = File(filesDir, "timelapse/$ENCODING_MARKER_FILE")
    if (!marker.exists()) return
    if (expectedSessionId != null) {
        val current = runCatching { marker.readText().trim() }.getOrNull()
        if (current != null && current != expectedSessionId) return
    }
    runCatching { marker.delete() }
}

interface EncodedBitmapHandle {
    val width: Int
    val height: Int
    fun recycle()
}

interface FrameEncodeSession {
    fun submitFrame(bitmap: EncodedBitmapHandle, presentationTimeUs: Long)
    fun finish()
    fun abort()
}

interface TimelapseEncodeBackend {
    fun probeImageDimensions(file: File): Pair<Int, Int>?
    fun decodeFrame(file: File): EncodedBitmapHandle?
    fun openSession(outputFile: File, width: Int, height: Int, bitrateBps: Int): FrameEncodeSession
    fun verifyDurationMs(outputFile: File): Long
    fun publishVideo(cacheFile: File, displayName: String, isCancelled: () -> Boolean): PublishedVideoResult
    fun cleanupPendingGalleryRows()
}

data class PublishedVideoResult(
    val uriString: String,
    val savedFilePath: String = "",
)

sealed interface TimelapseEncodeOutcome {
    data object NoFrames : TimelapseEncodeOutcome
    data object Cancelled : TimelapseEncodeOutcome
    data class Failed(val reason: String) : TimelapseEncodeOutcome
    data class Succeeded(
        val uriString: String,
        val savedFilePath: String,
        val encodedFrames: Int,
        val width: Int,
        val height: Int,
    ) : TimelapseEncodeOutcome
}

fun runTimelapseEncodePipeline(
    filesDir: File,
    cacheDir: File,
    sessionId: String,
    keepOriginalFrames: Boolean,
    backend: TimelapseEncodeBackend,
    nowMillis: () -> Long = System::currentTimeMillis,
    isCancelled: () -> Boolean = { false },
    onProgress: (Int) -> Unit = {},
    logWarn: (String) -> Unit = {},
    logError: (String) -> Unit = {},
): TimelapseEncodeOutcome {
    val sessionDir = File(filesDir, "timelapse/$sessionId")
    val frames = scanFrameFiles(sessionDir)
    if (frames.isEmpty()) {
        if (sessionDir.isDirectory) {
            markMetaFinished(sessionDir, width = 0, height = 0, frameCount = 0)
        }
        clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
        return TimelapseEncodeOutcome.NoFrames
    }

    backend.cleanupPendingGalleryRows()
    writePendingEncodeMarker(filesDir, sessionId)

    val metaFile = File(sessionDir, "meta.json")
    val meta = decodeTimelapseMeta(runCatching { metaFile.readText() }.getOrNull())
    val firstDims = frames.firstNotNullOfOrNull { backend.probeImageDimensions(it) }
    val size = resolveEncodeSize(meta, firstDims)
    if (size == null) {
        clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
        val reason = "no_decodable_frames"
        logError("$LOG_ENCODE_FAILED $reason")
        return TimelapseEncodeOutcome.Failed(reason)
    }

    val (encodeWidth, encodeHeight) = size
    val bitrate = computeEncodeBitrate(encodeWidth, encodeHeight)
    val tempMp4 = File(cacheDir, "timelapse_${sessionId}.mp4")
    if (tempMp4.exists()) {
        tempMp4.delete()
    }

    var encodeSession: FrameEncodeSession? = null
    var encodedCount = 0
    try {
        encodeSession = backend.openSession(tempMp4, encodeWidth, encodeHeight, bitrate)
        val total = frames.size
        for (i in frames.indices) {
            if (isCancelled()) {
                runCatching { encodeSession.abort() }
                tempMp4.delete()
                clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
                return TimelapseEncodeOutcome.Cancelled
            }
            val frameFile = frames[i]
            val bitmap = backend.decodeFrame(frameFile)
            if (bitmap == null) {
                logWarn("$LOG_FRAME_SKIPPED ${frameFile.name}")
                continue
            }
            try {
                val ptsUs = computeFramePtsUs(encodedCount)
                encodeSession.submitFrame(bitmap, ptsUs)
                encodedCount++
            } finally {
                bitmap.recycle()
            }
            val pct = (((i + 1) * 90) / total).coerceIn(1, 90)
            onProgress(pct)
        }

        if (isCancelled()) {
            runCatching { encodeSession.abort() }
            tempMp4.delete()
            clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
            return TimelapseEncodeOutcome.Cancelled
        }

        if (encodedCount == 0) {
            runCatching { encodeSession.abort() }
            tempMp4.delete()
            clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
            val reason = "all_frames_corrupt"
            logError("$LOG_ENCODE_FAILED $reason")
            return TimelapseEncodeOutcome.Failed(reason)
        }

        encodeSession.finish()
        onProgress(95)

        if (isCancelled()) {
            tempMp4.delete()
            clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
            return TimelapseEncodeOutcome.Cancelled
        }

        val durationMs = backend.verifyDurationMs(tempMp4)
        if (!isEncodedDurationValid(durationMs, encodedCount)) {
            tempMp4.delete()
            clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
            val reason = "invalid_duration_ms=$durationMs frames=$encodedCount"
            logError("$LOG_ENCODE_FAILED $reason")
            return TimelapseEncodeOutcome.Failed(reason)
        }

        val displayName = formatEncodeDisplayName(nowMillis())
        val published = backend.publishVideo(tempMp4, displayName, isCancelled)
        if (isCancelled()) {
            clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
            return TimelapseEncodeOutcome.Cancelled
        }

        markMetaFinished(
            sessionDir = sessionDir,
            width = encodeWidth,
            height = encodeHeight,
            frameCount = encodedCount,
            existingMeta = meta,
        )
        if (!keepOriginalFrames) {
            sessionDir.deleteRecursively()
        }
        clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
        onProgress(100)
        return TimelapseEncodeOutcome.Succeeded(
            uriString = published.uriString,
            savedFilePath = published.savedFilePath,
            encodedFrames = encodedCount,
            width = encodeWidth,
            height = encodeHeight,
        )
    } catch (err: Exception) {
        runCatching { encodeSession?.abort() }
        backend.cleanupPendingGalleryRows()
        if (isCancelled()) {
            clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
            return TimelapseEncodeOutcome.Cancelled
        }
        clearPendingEncodeMarker(filesDir, expectedSessionId = sessionId)
        val reason = "${err.javaClass.simpleName}: ${err.message ?: "unknown"}"
        logError("$LOG_ENCODE_FAILED $reason")
        return TimelapseEncodeOutcome.Failed(reason)
    } finally {
        runCatching { if (tempMp4.exists()) tempMp4.delete() }
    }
}

private fun markMetaFinished(
    sessionDir: File,
    width: Int,
    height: Int,
    frameCount: Int,
    existingMeta: TimelapseMeta? = null,
) {
    val updated = TimelapseMeta(
        startedAt = existingMeta?.startedAt ?: System.currentTimeMillis(),
        intervalSec = existingMeta?.intervalSec ?: 2,
        width = width,
        height = height,
        frameCount = frameCount,
        finished = true,
    )
    runCatching {
        File(sessionDir, "meta.json").writeText(encodeTimelapseMeta(updated))
    }
}
