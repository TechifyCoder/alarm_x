package com.riseup.alarm.missions

import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmValidationError
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.PHOTO_DEFAULT_LABEL
import com.riseup.alarm.data.PHOTO_LABEL_MAX_LENGTH
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.data.validateAlarm
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.engine.MissionSoundTimerEngine
import com.riseup.alarm.ui.edit.formatMissionSummary
import java.io.File
import java.nio.file.Files
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoMissionTest {

    @Test
    fun syntheticBitmaps_identicalBrightnessBlurPass_randomRotatedDarkBlankFail() {
        val scene = createSyntheticPlaceScene(width = 320, height = 240)

        val identical = PhotoMatcher.matchRaw(captured = scene, reference = scene)
        assertTrue(identical.passed)
        assertEquals(0, identical.hammingDistance)
        assertTrue(identical.correlation > 0.99f)
        assertEquals(100, identical.matchPercent)

        val brighter = adjustBrightness(scene, factor = 1.30f)
        val brightResult = PhotoMatcher.matchRaw(captured = brighter, reference = scene)
        assertTrue("Expected +30% brightness to pass: $brightResult", brightResult.passed)
        assertTrue(brightResult.matchPercent >= 70)

        val heavyBlur = boxBlur(scene, radius = 5)
        val blurResult = PhotoMatcher.matchRaw(captured = heavyBlur, reference = scene)
        assertTrue("Expected heavy blur to pass: $blurResult", blurResult.passed)

        val randomPattern = createRandomNoiseScene(width = 320, height = 240, seed = 42)
        val randomResult = PhotoMatcher.matchRaw(captured = randomPattern, reference = scene)
        assertFalse("Expected random pattern to fail: $randomResult", randomResult.passed)

        val rotated90 = rotate90Clockwise(scene)
        val rotatedResult = PhotoMatcher.matchRaw(captured = rotated90, reference = scene)
        assertFalse("Expected 90-degree rotated image to fail: $rotatedResult", rotatedResult.passed)

        // Blank image (flat grey: stdDev = 0 < 15)
        val blank = createSolidScene(width = 320, height = 240, r = 160, g = 160, b = 160)
        val blankResult = PhotoMatcher.matchRaw(captured = blank, reference = scene)
        assertFalse(blankResult.passed)
        assertTrue(blankResult.rejectedDarkOrBlank)

        // Low-contrast near-blank image (stdDev ~ 4 < 15, even though bright)
        val lowContrast = createLowContrastScene(width = 320, height = 240)
        val lowContrastResult = PhotoMatcher.matchRaw(captured = lowContrast, reference = scene)
        assertFalse(lowContrastResult.passed)
        assertTrue(lowContrastResult.rejectedDarkOrBlank)

        // Dark high-contrast image (mean < 25)
        val darkImage = createDarkPatternScene(width = 320, height = 240)
        val darkResult = PhotoMatcher.matchRaw(captured = darkImage, reference = scene)
        assertFalse(darkResult.passed)
        assertTrue(darkResult.rejectedDarkOrBlank)
    }

    @Test
    fun thresholdBoundaries_hamming18And19_corr070And0699_andAnyReferencePass() {
        assertTrue(evaluateMatchDecision(hamming = 18, correlation = 0.85f).passed)
        assertFalse(evaluateMatchDecision(hamming = 19, correlation = 0.85f).passed)

        val corrPass = evaluateMatchDecision(hamming = 5, correlation = 0.70f)
        assertTrue(corrPass.passed)
        assertEquals(70, corrPass.matchPercent)

        val corrFail = evaluateMatchDecision(hamming = 5, correlation = 0.699f)
        assertFalse(corrFail.passed)

        // Passes when ANY reference matches
        val scene = createSyntheticPlaceScene(width = 320, height = 240)
        val otherScene = createRandomNoiseScene(width = 320, height = 240, seed = 99)
        val multiRef = PhotoMatcher.matchRaw(
            captured = scene,
            references = listOf(otherScene, scene),
        )
        assertTrue(multiRef.passed)
        assertEquals(1, multiRef.matchedReferenceIndex)
    }

    @Test
    fun devConfig_photoThresholdsClampAndFormat() {
        val defaults = DevConfig()
        assertEquals(18, defaults.photoHammingMax)
        assertEquals(0.70f, defaults.photoCorrMin, 0.0001f)

        val tooLow = DevConfig(photoHammingMax = 1, photoCorrMin = 0.10f).clamped()
        assertEquals(4, tooLow.photoHammingMax)
        assertEquals(0.40f, tooLow.photoCorrMin, 0.0001f)

        val tooHigh = DevConfig(photoHammingMax = 64, photoCorrMin = 0.99f).clamped()
        assertEquals(32, tooHigh.photoHammingMax)
        assertEquals(0.95f, tooHigh.photoCorrMin, 0.0001f)
    }

    @Test
    fun validation_label30And31_missingPhotoId_serialization_andSummary() {
        val valid30 = "a".repeat(PHOTO_LABEL_MAX_LENGTH)
        val alarmValid = sampleAlarm(listOf(MissionConfig.Photo(label = valid30, photoId = "abc123")))
        assertNull(validateAlarm(alarmValid))

        val tooLong31 = "a".repeat(PHOTO_LABEL_MAX_LENGTH + 1)
        val alarmTooLong = sampleAlarm(listOf(MissionConfig.Photo(label = tooLong31, photoId = "abc123")))
        assertEquals(AlarmValidationError.E_PHOTO_LABEL, validateAlarm(alarmTooLong))

        val missingId = sampleAlarm(listOf(MissionConfig.Photo(label = PHOTO_DEFAULT_LABEL, photoId = "")))
        assertEquals(AlarmValidationError.E_PHOTO_MISSING, validateAlarm(missingId))

        val photoMission = MissionConfig.Photo(label = "Bathroom shelf", photoId = "id01")
        assertEquals("Photo, Bathroom shelf", formatMissionSummary(photoMission))

        val encoded = encodeMissions(listOf(photoMission))
        val decoded = decodeMissions(encoded)
        assertEquals(listOf(photoMission), decoded)

        // Legacy saved missions remain decodable
        val legacyJson = """[{"type":"maths","difficulty":"MEDIUM","count":3},{"type":"qr","label":"Shelf","codeHash":"abcd"}]"""
        val legacy = decodeMissions(legacyJson)
        assertEquals(2, legacy.size)
        assertTrue(legacy[0] is MissionConfig.Maths)
        assertTrue(legacy[1] is MissionConfig.Qr)
    }

    @Test
    fun deletingMissionOrAlarm_removesPhotoFolderAndKeepsReferencedOnes() {
        val tempFilesDir = Files.createTempDirectory("riseup_photo_storage").toFile()
        try {
            val dirA = PhotoStorage.photoFolder(tempFilesDir, "alpha111").apply { mkdirs() }
            PhotoStorage.ref1File(tempFilesDir, "alpha111").writeBytes(byteArrayOf(1, 2, 3))
            PhotoStorage.ref2File(tempFilesDir, "alpha111").writeBytes(byteArrayOf(4, 5, 6))

            val dirB = PhotoStorage.photoFolder(tempFilesDir, "beta222").apply { mkdirs() }
            PhotoStorage.ref1File(tempFilesDir, "beta222").writeBytes(byteArrayOf(7, 8, 9))
            PhotoStorage.ref2File(tempFilesDir, "beta222").writeBytes(byteArrayOf(10, 11, 12))

            assertTrue(PhotoStorage.deletePhotoFolder(tempFilesDir, "alpha111"))
            assertFalse(dirA.exists())
            assertTrue(dirB.exists())

            val activeAlarms = listOf(
                sampleAlarm(listOf(MissionConfig.Photo(label = "Shelf", photoId = "beta222"))),
            )
            val referenced = PhotoStorage.collectReferencedPhotoIds(activeAlarms)
            assertEquals(setOf("beta222"), referenced)

            val dirOrphan = PhotoStorage.photoFolder(tempFilesDir, "orphan333").apply { mkdirs() }
            PhotoStorage.ref1File(tempFilesDir, "orphan333").writeBytes(byteArrayOf(1))
            val pruned = PhotoStorage.pruneUnreferencedPhotoFolders(tempFilesDir, referenced)
            assertEquals(1, pruned)
            assertFalse(dirOrphan.exists())
            assertTrue(dirB.exists())
        } finally {
            tempFilesDir.deleteRecursively()
        }
    }

    @Test
    fun cameraPermissionDeniedPath_blocksAddingMission() {
        assertEquals(
            QrCameraPermissionState.NEEDS_RATIONALE,
            decideQrCameraPermissionState(hasPermission = false, permissionAsked = false, shouldShowRationale = false),
        )
        assertEquals(
            QrCameraPermissionState.DENIED_OPEN_SETTINGS,
            decideQrCameraPermissionState(
                hasPermission = false,
                permissionAsked = true,
                shouldShowRationale = true,
                deniedThisSession = true,
            ),
        )
        assertEquals(
            QrCameraPermissionState.DENIED_OPEN_SETTINGS,
            decideQrCameraPermissionState(hasPermission = false, permissionAsked = true, shouldShowRationale = false),
        )
        assertEquals(
            QrCameraPermissionState.GRANTED,
            decideQrCameraPermissionState(hasPermission = true, permissionAsked = true, shouldShowRationale = false),
        )
    }

    @Test
    fun controller_unlimitedRetries_fortySecondRule_fallbackAndProcessKillRecovery() {
        var nowMs = 1_000_000L
        var persistedTouch = 0L
        var latestTouch = 0L
        var timeoutEvents = 0
        var failFeedbacks = 0
        var successFeedbacks = 0
        var completed = 0
        var savedProgress = ""

        val timerEngine = MissionSoundTimerEngine(
            timeoutSec = 40,
            onMuteChange = {},
            onVibrateTimeout = { timeoutEvents++ },
            onScheduleBackupAlarm = {},
            onCancelBackupAlarm = {},
            onPersistTouch = { persistedTouch = it },
            onUpdateUi = { _, _, _, _ -> },
            onLog = { _, _ -> },
        )
        timerEngine.startOnMissionEnter(nowMs = nowMs, persistedLastProgressAt = 0L, lastTouchMillis = 0L)

        val config = MissionConfig.Photo(label = "Bathroom shelf", photoId = "p01")
        val controller1 = PhotoMissionController(
            config = config,
            startProgressJson = "",
            onProgress = { savedProgress = it },
            onComplete = { completed++ },
            touchClock = { t ->
                latestTouch = t
                timerEngine.onTouch(touchNowMs = t, persistedLastProgressAt = persistedTouch)
            },
            onFailFeedback = { failFeedbacks++ },
            onSuccessFeedback = { successFeedbacks++ },
            clockMillis = { nowMs },
        )

        // Tap "Take photo" at 35 s -> resets 40 s timer to 75 s
        nowMs = 1_035_000L
        controller1.onTakePhotoPressed()
        assertEquals(1_075_000L, timerEngine.currentDeadlineMs)
        assertFalse(controller1.onMatchEvaluated(evaluateMatchDecision(hamming = 28, correlation = 0.22f)))
        assertTrue(controller1.state.value.failedMatch)
        assertEquals(22, controller1.state.value.lastMatchPercent)
        assertEquals(1, failFeedbacks)

        nowMs = 1_045_000L
        assertFalse(timerEngine.evaluateTick(nowMs, persistedTouch, latestTouch))
        assertTrue(timerEngine.currentMuted)

        nowMs = 1_075_001L
        assertTrue(timerEngine.evaluateTick(nowMs, persistedTouch, latestTouch))
        assertFalse(timerEngine.currentMuted)
        assertEquals(1, timeoutEvents)

        // Next tap after timeout re-pauses alarm and allows retry + pass
        nowMs = 1_076_000L
        controller1.onTakePhotoPressed()
        assertTrue(timerEngine.currentMuted)
        assertNotEquals(1_075_000L, timerEngine.currentDeadlineMs)
        assertTrue(controller1.onMatchEvaluated(evaluateMatchDecision(hamming = 6, correlation = 0.88f)))
        assertTrue(controller1.state.value.completed)
        assertEquals(1, successFeedbacks)
        assertEquals(1, completed)

        // Verify camera failure 3-try fallback & mid-fallback process kill recovery
        val logs = mutableListOf<String>()
        var fallbackProgress = ""
        val fallbackController = PhotoMissionController(
            config = config,
            startProgressJson = savedProgress,
            onProgress = { fallbackProgress = it },
            onComplete = {},
            touchClock = {},
            onFallbackLog = { logs.add(it) },
        )
        fallbackController.onCameraOpenFailedAfterRetries()
        assertEquals(listOf(ERROR_MISSION_FALLBACK), logs)
        assertTrue(fallbackController.state.value.fallbackActive)
        assertEquals(MathsDifficulty.MEDIUM, PHOTO_FALLBACK_MATHS_CONFIG.difficulty)
        assertEquals(3, PHOTO_FALLBACK_MATHS_CONFIG.count)

        val resolvedFromRegistry = resolveMissionConfigOrFallback(config, logError = { logs.add(it) })
        assertEquals(MathsDifficulty.MEDIUM, resolvedFromRegistry.difficulty)
        assertEquals(3, resolvedFromRegistry.count)

        fallbackController.onFallbackMathsProgress("""{"solvedCount":1}""")
        val restoredAfterKill = PhotoMissionController(
            config = config,
            startProgressJson = fallbackProgress,
            onProgress = {},
            onComplete = {},
            touchClock = {},
        )
        assertTrue(restoredAfterKill.state.value.fallbackActive)
        assertEquals("""{"solvedCount":1}""", restoredAfterKill.state.value.fallbackMathsJson)
    }

    private fun sampleAlarm(missions: List<MissionConfig>): Alarm = Alarm(
        id = 1L,
        hour = 7,
        minute = 0,
        repeatDaysMask = 0,
        label = "Wake",
        enabled = true,
        missionsJson = encodeMissions(missions),
        createdAt = 1000L,
    )

    private fun createSyntheticPlaceScene(width: Int, height: Int): RawArgbImage {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val base = when {
                    y < height / 3 -> 210 - (x * 40 / width)
                    y < (2 * height) / 3 -> if (x < width / 2) 135 else 65
                    else -> if (x < width / 3) 45 else 185
                }
                val windowOverlay = if (x in (width / 5)..(width * 2 / 5) && y in (height / 5)..(height * 3 / 5)) 55 else 0
                val wave = (sin(x * 0.05) * 18 + sin(y * 0.07) * 12).roundToInt()
                val v = (base + windowOverlay + wave).coerceIn(20, 240)
                pixels[y * width + x] = argb(v, v, v)
            }
        }
        return RawArgbImage(width = width, height = height, argbPixels = pixels)
    }

    private fun adjustBrightness(src: RawArgbImage, factor: Float): RawArgbImage {
        val out = IntArray(src.argbPixels.size) { i ->
            val p = src.argbPixels[i]
            val r = (((p ushr 16) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
            val g = (((p ushr 8) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
            val b = ((p and 0xFF) * factor).roundToInt().coerceIn(0, 255)
            argb(r, g, b)
        }
        return RawArgbImage(src.width, src.height, out)
    }

    private fun boxBlur(src: RawArgbImage, radius: Int): RawArgbImage {
        val w = src.width
        val h = src.height
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = maxOf(0, y - radius)
            val y1 = minOf(h - 1, y + radius)
            for (x in 0 until w) {
                val x0 = maxOf(0, x - radius)
                val x1 = minOf(w - 1, x + radius)
                var sum = 0
                var count = 0
                for (sy in y0..y1) {
                    val row = sy * w
                    for (sx in x0..x1) {
                        sum += src.argbPixels[row + sx] and 0xFF
                        count++
                    }
                }
                val avg = (sum / count).coerceIn(0, 255)
                out[y * w + x] = argb(avg, avg, avg)
            }
        }
        return RawArgbImage(w, h, out)
    }

    private fun createRandomNoiseScene(width: Int, height: Int, seed: Int): RawArgbImage {
        val rng = Random(seed)
        val blockSize = 16
        val cols = (width + blockSize - 1) / blockSize
        val rows = (height + blockSize - 1) / blockSize
        val grid = IntArray(rows * cols) { rng.nextInt(30, 230) }
        val pixels = IntArray(width * height) { idx ->
            val y = idx / width
            val x = idx % width
            val v = grid[(y / blockSize) * cols + (x / blockSize)]
            argb(v, v, v)
        }
        return RawArgbImage(width, height, pixels)
    }

    private fun rotate90Clockwise(src: RawArgbImage): RawArgbImage {
        val dstW = src.height
        val dstH = src.width
        val out = IntArray(dstW * dstH)
        for (y in 0 until src.height) {
            val srcRow = y * src.width
            val dstX = src.height - 1 - y
            for (x in 0 until src.width) {
                out[x * dstW + dstX] = src.argbPixels[srcRow + x]
            }
        }
        return RawArgbImage(width = dstW, height = dstH, argbPixels = out)
    }

    private fun createSolidScene(width: Int, height: Int, r: Int, g: Int, b: Int): RawArgbImage {
        val c = argb(r, g, b)
        return RawArgbImage(width, height, IntArray(width * height) { c })
    }

    private fun createLowContrastScene(width: Int, height: Int): RawArgbImage {
        val pixels = IntArray(width * height) { i ->
            val v = if ((i % 2) == 0) 120 else 128
            argb(v, v, v)
        }
        return RawArgbImage(width, height, pixels)
    }

    private fun createDarkPatternScene(width: Int, height: Int): RawArgbImage {
        val pixels = IntArray(width * height) { i ->
            val v = if (((i / width) % 16) < 8) 6 else 18
            argb(v, v, v)
        }
        return RawArgbImage(width, height, pixels)
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}
