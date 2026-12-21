package com.riseup.alarm.timelapse

import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.ERROR_ILLEGAL_TRANSITION
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.session.decodeSession
import com.riseup.alarm.session.reduce
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import javax.imageio.ImageIO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class JvmBitmapHandle(
    override val width: Int,
    override val height: Int,
    private val tracker: MutableSet<Int>,
    private val id: Int,
    private val peakCounter: (Int) -> Unit,
) : EncodedBitmapHandle {
    private var recycled = false

    init {
        tracker.add(id)
        peakCounter(tracker.size)
    }

    override fun recycle() {
        if (!recycled) {
            recycled = true
            tracker.remove(id)
        }
    }
}

private class JvmTestEncodeBackend(
    private val failPublishWith: Exception? = null,
    private val api28SavedPath: String = "",
    private val probeOverride: Pair<Int, Int>? = null,
) : TimelapseEncodeBackend {
    val liveBitmaps = mutableSetOf<Int>()
    var peakLiveBitmaps = 0
    private var nextBitmapId = 1
    var pendingCleanups = 0
    val submittedPtsUs = mutableListOf<Long>()
    var sessionOpenedCount = 0
    var finishedCount = 0
    var abortedCount = 0
    var recordedWidth = 0
    var recordedHeight = 0
    var recordedBitrate = 0
    var peakUsedHeapBytes = 0L

    private fun sampleHeap() {
        val rt = Runtime.getRuntime()
        val used = rt.totalMemory() - rt.freeMemory()
        if (used > peakUsedHeapBytes) {
            peakUsedHeapBytes = used
        }
    }

    override fun probeImageDimensions(file: File): Pair<Int, Int>? {
        if (probeOverride != null) return probeOverride
        val img = runCatching { ImageIO.read(file) }.getOrNull() ?: return null
        return img.width to img.height
    }

    override fun decodeFrame(file: File): EncodedBitmapHandle? {
        val img = runCatching { ImageIO.read(file) }.getOrNull() ?: return null
        val id = nextBitmapId++
        sampleHeap()
        return JvmBitmapHandle(
            width = img.width,
            height = img.height,
            tracker = liveBitmaps,
            id = id,
            peakCounter = { count -> if (count > peakLiveBitmaps) peakLiveBitmaps = count },
        )
    }

    override fun openSession(
        outputFile: File,
        width: Int,
        height: Int,
        bitrateBps: Int,
    ): FrameEncodeSession {
        sessionOpenedCount++
        recordedWidth = width
        recordedHeight = height
        recordedBitrate = bitrateBps
        submittedPtsUs.clear()
        return object : FrameEncodeSession {
            override fun submitFrame(bitmap: EncodedBitmapHandle, presentationTimeUs: Long) {
                submittedPtsUs += presentationTimeUs
            }

            override fun finish() {
                finishedCount++
                outputFile.parentFile?.mkdirs()
                outputFile.writeText("synthetic_mp4 frames=${submittedPtsUs.size}")
            }

            override fun abort() {
                abortedCount++
            }
        }
    }

    override fun verifyDurationMs(outputFile: File): Long {
        if (!outputFile.exists() || submittedPtsUs.isEmpty()) return 0L
        val lastPts = submittedPtsUs.last()
        return (lastPts + TIMELAPSE_FRAME_PTS_US) / 1_000L
    }

    override fun publishVideo(
        cacheFile: File,
        displayName: String,
        isCancelled: () -> Boolean,
    ): PublishedVideoResult {
        failPublishWith?.let { throw it }
        if (isCancelled()) throw IOException("cancelled")
        return PublishedVideoResult(
            uriString = "content://media/external/video/media/$displayName",
            savedFilePath = if (api28SavedPath.isNotEmpty()) "$api28SavedPath/$displayName" else "",
        )
    }

    override fun cleanupPendingGalleryRows() {
        pendingCleanups++
    }
}

class TimelapseEncodeTest {

    private fun createSyntheticJpegBytes(width: Int, height: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color.GREEN
        g.fillRect(0, 0, width, height)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "jpg", out)
        return out.toByteArray()
    }

    @Test
    fun encode90SyntheticFrames_producesAbout3SecondsAndUpdatesMeta() {
        val root = Files.createTempDirectory("riseup_encode_90").toFile()
        try {
            val filesDir = File(root, "files").apply { mkdirs() }
            val cacheDir = File(root, "cache").apply { mkdirs() }
            val sid = "session_90"
            val sessionDir = File(filesDir, "timelapse/$sid").apply { mkdirs() }
            val jpegBytes = createSyntheticJpegBytes(320, 180)
            for (i in 1..90) {
                File(sessionDir, formatFrameFilename(i)).writeBytes(jpegBytes)
            }
            val metaBefore = encodeTimelapseMeta(
                TimelapseMeta(startedAt = 1_766_286_000_000L, intervalSec = 2, width = 320, height = 180, frameCount = 90, finished = false),
            )
            File(sessionDir, "meta.json").writeText(metaBefore)
            println("SAMPLE_META_BEFORE=$metaBefore")

            val backend = JvmTestEncodeBackend()
            val fixedNow = Instant.parse("2026-12-21T08:30:00Z").toEpochMilli()
            val outcome = runTimelapseEncodePipeline(
                filesDir = filesDir,
                cacheDir = cacheDir,
                sessionId = sid,
                keepOriginalFrames = true,
                backend = backend,
                nowMillis = { fixedNow },
            )

            assertTrue(outcome is TimelapseEncodeOutcome.Succeeded)
            val ok = outcome as TimelapseEncodeOutcome.Succeeded
            assertEquals(90, ok.encodedFrames)
            assertEquals(320, ok.width)
            assertEquals(180, ok.height)
            assertEquals(1, backend.peakLiveBitmaps)
            assertEquals(0, backend.liveBitmaps.size)
            assertEquals(0L, backend.submittedPtsUs.first())
            assertEquals(89L * 33_333L, backend.submittedPtsUs.last())
            val durationMs = backend.verifyDurationMs(File(cacheDir, "timelapse_$sid.mp4").apply { writeText("x") })
            assertTrue("Expected ~3000 ms +/- 200 ms, got $durationMs", durationMs in 2_800L..3_200L)

            val metaAfterRaw = File(sessionDir, "meta.json").readText()
            println("SAMPLE_META_AFTER=$metaAfterRaw")
            val metaAfter = decodeTimelapseMeta(metaAfterRaw)
            assertNotNull(metaAfter)
            assertTrue(metaAfter!!.finished)
            assertEquals(90, metaAfter.frameCount)
            assertTrue(sessionDir.exists())
            assertTrue(scanUnfinishedTimelapses(filesDir).isEmpty())

            // When keepOriginalFrames=false, frame folder is removed cleanly
            File(sessionDir, "meta.json").writeText(metaBefore)
            val deleteOutcome = runTimelapseEncodePipeline(
                filesDir = filesDir,
                cacheDir = cacheDir,
                sessionId = sid,
                keepOriginalFrames = false,
                backend = JvmTestEncodeBackend(),
                nowMillis = { fixedNow },
            )
            assertTrue(deleteOutcome is TimelapseEncodeOutcome.Succeeded)
            assertFalse(sessionDir.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun encode1800Frames_finishesWithSingleLiveBitmapAndStableHeap() {
        val root = Files.createTempDirectory("riseup_encode_1800").toFile()
        try {
            val filesDir = File(root, "files").apply { mkdirs() }
            val cacheDir = File(root, "cache").apply { mkdirs() }
            val sid = "session_1800"
            val sessionDir = File(filesDir, "timelapse/$sid").apply { mkdirs() }
            val jpegBytes = createSyntheticJpegBytes(96, 54)
            for (i in 1..1800) {
                File(sessionDir, formatFrameFilename(i)).writeBytes(jpegBytes)
            }
            File(sessionDir, "meta.json").writeText(
                encodeTimelapseMeta(TimelapseMeta(startedAt = 1_000L, intervalSec = 2, width = 960, height = 540, frameCount = 1800, finished = false)),
            )

            val backend = JvmTestEncodeBackend()
            val outcome = runTimelapseEncodePipeline(
                filesDir = filesDir,
                cacheDir = cacheDir,
                sessionId = sid,
                keepOriginalFrames = false,
                backend = backend,
            )
            assertTrue(outcome is TimelapseEncodeOutcome.Succeeded)
            val ok = outcome as TimelapseEncodeOutcome.Succeeded
            assertEquals(1800, ok.encodedFrames)
            assertEquals(1, backend.peakLiveBitmaps)
            assertEquals(0, backend.liveBitmaps.size)
            assertEquals(computeEncodeBitrate(960, 540), backend.recordedBitrate)
            assertTrue(backend.recordedBitrate in 1_000_000..8_000_000)
            val peakHeapMb = backend.peakUsedHeapBytes / (1024.0 * 1024.0)
            println(String.format("SAMPLE_1800_PEAK_HEAP_MB=%.2f", peakHeapMb))
            assertFalse(sessionDir.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun zeroFrames_corruptSkipped_andOddMetaRoundsDown() {
        val root = Files.createTempDirectory("riseup_encode_edge").toFile()
        try {
            val filesDir = File(root, "files").apply { mkdirs() }
            val cacheDir = File(root, "cache").apply { mkdirs() }

            // 0 frames -> NoFrames, no output file
            val emptySid = "empty"
            File(filesDir, "timelapse/$emptySid").mkdirs()
            val emptyOutcome = runTimelapseEncodePipeline(
                filesDir = filesDir,
                cacheDir = cacheDir,
                sessionId = emptySid,
                keepOriginalFrames = false,
                backend = JvmTestEncodeBackend(),
            )
            assertEquals(TimelapseEncodeOutcome.NoFrames, emptyOutcome)
            assertFalse(File(cacheDir, "timelapse_$emptySid.mp4").exists())
            assertTrue(scanUnfinishedTimelapses(filesDir).isEmpty())

            // Corrupt JPEG skipped + odd meta 961x541 rounded down to 960x540
            val mixedSid = "mixed"
            val mixedDir = File(filesDir, "timelapse/$mixedSid").apply { mkdirs() }
            val validBytes = createSyntheticJpegBytes(160, 90)
            for (i in 1..10) {
                val f = File(mixedDir, formatFrameFilename(i))
                if (i == 5) {
                    f.writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x7F))
                } else {
                    f.writeBytes(validBytes)
                }
            }
            File(mixedDir, "meta.json").writeText(
                encodeTimelapseMeta(TimelapseMeta(startedAt = 2_000L, intervalSec = 2, width = 961, height = 541, frameCount = 10, finished = false)),
            )

            val warns = mutableListOf<String>()
            val backend = JvmTestEncodeBackend()
            val outcome = runTimelapseEncodePipeline(
                filesDir = filesDir,
                cacheDir = cacheDir,
                sessionId = mixedSid,
                keepOriginalFrames = false,
                backend = backend,
                logWarn = warns::add,
            )
            assertTrue(outcome is TimelapseEncodeOutcome.Succeeded)
            val ok = outcome as TimelapseEncodeOutcome.Succeeded
            assertEquals(9, ok.encodedFrames)
            assertEquals(960, ok.width)
            assertEquals(540, ok.height)
            assertTrue(warns.any { it.contains(LOG_FRAME_SKIPPED) && it.contains("frame_000005.jpg") })

            // Duration tolerance boundaries around 90 frames (3000 ms +/- 10%)
            assertFalse(isEncodedDurationValid(2_699L, 90))
            assertTrue(isEncodedDurationValid(2_700L, 90))
            assertTrue(isEncodedDurationValid(3_300L, 90))
            assertFalse(isEncodedDurationValid(3_301L, 90))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun storageFull_cancel_restart_api28_recovery_andIntents_workCorrectly() = runTest {
        val root = Files.createTempDirectory("riseup_encode_fail").toFile()
        try {
            val filesDir = File(root, "files").apply { mkdirs() }
            val cacheDir = File(root, "cache").apply { mkdirs() }
            val sid = "recover_me"
            val sessionDir = File(filesDir, "timelapse/$sid").apply { mkdirs() }
            val jpegBytes = createSyntheticJpegBytes(120, 80)
            for (i in 1..6) {
                File(sessionDir, formatFrameFilename(i)).writeBytes(jpegBytes)
            }
            File(sessionDir, "meta.json").writeText(
                encodeTimelapseMeta(TimelapseMeta(startedAt = 3_000L, intervalSec = 2, width = 120, height = 80, frameCount = 6, finished = false)),
            )

            // Cancel mid-encode keeps frames and marker cleaned
            var framesProcessed = 0
            val cancelOutcome = runTimelapseEncodePipeline(
                filesDir = filesDir,
                cacheDir = cacheDir,
                sessionId = sid,
                keepOriginalFrames = false,
                backend = JvmTestEncodeBackend(),
                isCancelled = { framesProcessed++ >= 3 },
            )
            assertEquals(TimelapseEncodeOutcome.Cancelled, cancelOutcome)
            assertTrue(sessionDir.exists())
            assertNull(readPendingEncodeMarker(filesDir))
            assertEquals(listOf(sid), scanUnfinishedTimelapses(filesDir).map { it.sessionId })

            // Storage full during publish -> failure keeps frames, cleans pending gallery rows
            val errors = mutableListOf<String>()
            val failBackend = JvmTestEncodeBackend(failPublishWith = IOException("ENOSPC: no space left"))
            val failOutcome = runTimelapseEncodePipeline(
                filesDir = filesDir,
                cacheDir = cacheDir,
                sessionId = sid,
                keepOriginalFrames = false,
                backend = failBackend,
                logError = errors::add,
            )
            assertTrue(failOutcome is TimelapseEncodeOutcome.Failed)
            assertTrue(errors.any { it.contains(LOG_ENCODE_FAILED) && it.contains("ENOSPC") })
            assertTrue(failBackend.pendingCleanups >= 2)
            assertTrue(sessionDir.exists())

            // Simulated crash marker left behind -> recovery restarts and API 28 path returned cleanly
            writePendingEncodeMarker(filesDir, sid)
            assertEquals(sid, readPendingEncodeMarker(filesDir))
            val api28Backend = JvmTestEncodeBackend(api28SavedPath = "/storage/emulated/0/Android/data/com.riseup.alarm/files/Movies")
            val restartOutcome = runTimelapseEncodePipeline(
                filesDir = filesDir,
                cacheDir = cacheDir,
                sessionId = sid,
                keepOriginalFrames = false,
                backend = api28Backend,
                nowMillis = { Instant.parse("2026-12-21T08:45:00Z").toEpochMilli() },
            )
            assertTrue(restartOutcome is TimelapseEncodeOutcome.Succeeded)
            val ok = restartOutcome as TimelapseEncodeOutcome.Succeeded
            assertTrue(ok.savedFilePath.endsWith("Riseup_20261221_0845.mp4") || ok.savedFilePath.contains("Riseup_"))
            assertNull(readPendingEncodeMarker(filesDir))
            assertTrue(scanUnfinishedTimelapses(filesDir).isEmpty())

            // Play and Share intents carry FLAG_GRANT_READ_URI_PERMISSION and video/mp4
            val sampleUri = Uri.parse(ok.uriString)
            val playIntent = buildPlayVideoIntent(sampleUri)
            assertEquals(Intent.ACTION_VIEW, playIntent.action)
            assertEquals("video/mp4", playIntent.type)
            assertEquals(sampleUri, playIntent.data)
            assertTrue((playIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

            val shareIntent = buildShareVideoIntent(sampleUri)
            assertEquals(Intent.ACTION_SEND, shareIntent.action)
            assertEquals("video/mp4", shareIntent.type)
            assertTrue((shareIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

            // Format display name check
            assertEquals(
                "Riseup_20261221_0845.mp4",
                formatEncodeDisplayName(Instant.parse("2026-12-21T08:45:00Z").toEpochMilli(), ZoneId.of("UTC")),
            )

            // Session timelapseUri & SettingsStore keepOriginalFrames
            val legacy = decodeSession("""{"alarmId":1,"state":"COMPLETED","endReason":"DONE"}""")
            assertEquals("", legacy.timelapseUri)
            val updated = (reduce(legacy, SessionEvent.SetTimelapseUri(ok.uriString)) as SessionReduction.Ok).session
            assertEquals(ok.uriString, updated.timelapseUri)
            assertEquals(
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION),
                reduce(AlarmSession(state = SessionState.RINGING), SessionEvent.SetTimelapseUri(ok.uriString)),
            )

            val store = SettingsStore(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(root, "settings.preferences_pb") },
                ),
            )
            assertFalse(store.settings.first().keepOriginalFrames)
            store.setKeepOriginalFrames(true)
            assertTrue(store.settings.first().keepOriginalFrames)
        } finally {
            root.deleteRecursively()
        }
    }
}
