package com.riseup.alarm.missions

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmValidationError
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.QR_DEFAULT_LABEL
import com.riseup.alarm.data.QR_LABEL_MAX_LENGTH
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.data.validateAlarm
import com.riseup.alarm.engine.AlarmMetaStore
import com.riseup.alarm.engine.MissionSoundTimerEngine
import com.riseup.alarm.ui.edit.formatMissionSummary
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrMissionTest {

    @Test
    fun hashCompare_samePasses_oneCharDiffFails_caseDiffFails_andRawNeverStored() {
        val rawSecret = "BathroomShelf-09!"
        val hash = sha256Hex(rawSecret)
        assertEquals(64, hash.length)

        assertTrue(verifyQrCodeHash(rawSecret, hash))
        assertTrue(verifyQrCodeHash(rawSecret, hash.uppercase()))
        assertFalse(verifyQrCodeHash("BathroomShelf-08!", hash))
        assertFalse(verifyQrCodeHash("bathroomshelf-09!", hash))
        assertFalse(verifyQrCodeHash("", hash))
        assertFalse(verifyQrCodeHash(rawSecret, ""))

        val qrMission = MissionConfig.Qr(label = "Bathroom shelf", codeHash = hash)
        val encodedJson = encodeMissions(listOf(qrMission))
        println("Sample QR missionsJson: $encodedJson")

        assertFalse("Raw code text must never be stored in JSON", encodedJson.contains(rawSecret))
        assertTrue(encodedJson.contains(hash))

        val roundtrip = decodeMissions(encodedJson)
        assertEquals(listOf(qrMission), roundtrip)

        // Saved pre-0.3.5 alarms keep decoding cleanly
        val legacyJson = """[{"type":"maths","difficulty":"MEDIUM","count":3},{"type":"squats","reps":15}]"""
        val legacy = decodeMissions(legacyJson)
        assertEquals(2, legacy.size)
        assertTrue(legacy[0] is MissionConfig.Maths)
        assertTrue(legacy[1] is MissionConfig.Squats)
    }

    @Test
    fun labelBoundaries_andDuplicateCodeRegistrationAllowed() {
        val hash = sha256Hex("shelf-code")

        val label30 = "a".repeat(QR_LABEL_MAX_LENGTH)
        val alarmValid30 = sampleAlarm(missions = listOf(MissionConfig.Qr(label = label30, codeHash = hash)))
        assertNull(validateAlarm(alarmValid30))

        val label31 = "a".repeat(QR_LABEL_MAX_LENGTH + 1)
        val alarmTooLong = sampleAlarm(missions = listOf(MissionConfig.Qr(label = label31, codeHash = hash)))
        assertEquals(AlarmValidationError.E_QR_LABEL, validateAlarm(alarmTooLong))

        val alarmMissingHash = sampleAlarm(missions = listOf(MissionConfig.Qr(label = QR_DEFAULT_LABEL, codeHash = "")))
        assertEquals(AlarmValidationError.E_QR_MISSING, validateAlarm(alarmMissingHash))

        // Registering the same code for two missions in one alarm is allowed
        val duplicateSameCodeAlarm = sampleAlarm(
            missions = listOf(
                MissionConfig.Qr(label = "First scan", codeHash = hash),
                MissionConfig.Qr(label = "Second scan", codeHash = hash),
            ),
        )
        assertNull(validateAlarm(duplicateSameCodeAlarm))

        assertEquals(
            "QR code, Bathroom shelf",
            formatMissionSummary(MissionConfig.Qr(label = "Bathroom shelf", codeHash = hash)),
        )
        assertEquals(QR_LABEL_MAX_LENGTH, clampQrLabel(label31).length)
    }

    @Test
    fun zxingDecode_handlesRotations_angledCode_barcodes_invertedAndStridedYPlane() {
        val qrText = "Riseup-Qr-Shelf-01"
        val qrCanvas = renderBarcodeLuminance(
            content = qrText,
            format = BarcodeFormat.QR_CODE,
            targetWidth = 240,
            targetHeight = 240,
        )

        // Rotations of phone / camera sensor: 0, 90, 180, 270
        for (deg in listOf(0, 90, 180, 270)) {
            assertEquals(
                "QR must decode cleanly at rotationDegrees=$deg",
                qrText,
                decodeLuminanceWithZxing(qrCanvas.bytes, qrCanvas.width, qrCanvas.height, rotationDegrees = deg),
            )
        }

        // Angled QR code rotated by 23 degrees in the image plane
        val angled = rotateLuminanceArbitraryAngle(qrCanvas.bytes, qrCanvas.width, qrCanvas.height, angleDegrees = 23.0)
        assertEquals(
            "Angled QR code must decode",
            qrText,
            decodeLuminanceWithZxing(angled.bytes, angled.width, angled.height, rotationDegrees = 0),
        )

        // Dark-screen inverted QR code (light foreground on dark background)
        val invertedBytes = ByteArray(qrCanvas.bytes.size) { idx ->
            (255 - (qrCanvas.bytes[idx].toInt() and 0xFF)).toByte()
        }
        assertEquals(
            qrText,
            decodeLuminanceWithZxing(invertedBytes, qrCanvas.width, qrCanvas.height),
        )

        // Strided camera YUV plane extraction (rowStride > width)
        val rowStride = qrCanvas.width + 32
        val stridedBuffer = ByteBuffer.allocate(rowStride * qrCanvas.height)
        for (row in 0 until qrCanvas.height) {
            stridedBuffer.position(row * rowStride)
            stridedBuffer.put(qrCanvas.bytes, row * qrCanvas.width, qrCanvas.width)
        }
        stridedBuffer.rewind()
        val unpacked = extractLuminancePlane(
            planeBuffer = stridedBuffer,
            rowStride = rowStride,
            pixelStride = 1,
            width = qrCanvas.width,
            height = qrCanvas.height,
        )
        assertEquals(qrText, decodeLuminanceWithZxing(unpacked, qrCanvas.width, qrCanvas.height))

        // 1D barcodes both horizontal and rotated 90 degrees
        val code128Text = "RISEUP128"
        val code128 = renderBarcodeLuminance(code128Text, BarcodeFormat.CODE_128, targetWidth = 320, targetHeight = 140)
        assertEquals(code128Text, decodeLuminanceWithZxing(code128.bytes, code128.width, code128.height, rotationDegrees = 0))
        assertEquals(code128Text, decodeLuminanceWithZxing(code128.bytes, code128.width, code128.height, rotationDegrees = 90))

        val ean13Text = "5901234123457"
        val ean13 = renderBarcodeLuminance(ean13Text, BarcodeFormat.EAN_13, targetWidth = 320, targetHeight = 140)
        assertEquals(ean13Text, decodeLuminanceWithZxing(ean13.bytes, ean13.width, ean13.height, rotationDegrees = 0))
        assertEquals(ean13Text, decodeLuminanceWithZxing(ean13.bytes, ean13.width, ean13.height, rotationDegrees = 270))
    }

    @Test
    fun decodeThrottle_limitsToFiveFramesPerSecond() {
        val throttle = QrDecodeThrottle(QR_MIN_FRAME_INTERVAL_MS)
        assertTrue(throttle.shouldDecode(0L))
        assertFalse(throttle.shouldDecode(100L))
        assertFalse(throttle.shouldDecode(199L))
        assertTrue(throttle.shouldDecode(200L))
        assertFalse(throttle.shouldDecode(399L))
        assertTrue(throttle.shouldDecode(400L))
    }

    @Test
    fun torchControl_andPermissionStatePaths() = runTest {
        assertTrue(shouldShowQrTorchControl(hasFlashUnit = true))
        assertFalse(shouldShowQrTorchControl(hasFlashUnit = false))

        assertEquals(
            QrCameraPermissionState.GRANTED,
            decideQrCameraPermissionState(hasPermission = true, permissionAsked = true, shouldShowRationale = false),
        )
        assertEquals(
            QrCameraPermissionState.NEEDS_RATIONALE,
            decideQrCameraPermissionState(hasPermission = false, permissionAsked = false, shouldShowRationale = false),
        )
        assertEquals(
            QrCameraPermissionState.NEEDS_RATIONALE,
            decideQrCameraPermissionState(hasPermission = false, permissionAsked = true, shouldShowRationale = true),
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

        val metaStore = AlarmMetaStore(InMemoryPreferencesDataStore())
        assertFalse(metaStore.hasAskedQrCameraPermission())
        metaStore.markQrCameraPermissionAsked()
        assertTrue(metaStore.hasAskedQrCameraPermission())
    }

    @Test
    fun wrongScanFeedback_andMidMissionProcessKillRecovery() {
        var nowMs = 10_000L
        var wrongVibrations = 0
        var successFeedbacks = 0
        var completed = 0
        var latestProgress = ""

        val expectedText = "Kitchen-Code-7"
        val config = MissionConfig.Qr(label = "Kitchen", codeHash = sha256Hex(expectedText))

        val controller1 = QrMissionController(
            config = config,
            startProgressJson = "",
            onProgress = { latestProgress = it },
            onComplete = { completed++ },
            touchClock = {},
            onWrongFeedback = { wrongVibrations++ },
            onSuccessFeedback = { successFeedbacks++ },
            clockMillis = { nowMs },
        )

        assertFalse(controller1.onDecodedText("Wrong-Code-1"))
        assertEquals(1, wrongVibrations)
        assertEquals(1, controller1.state.value.attempts)
        assertTrue(controller1.state.value.wrongCodeVisible)

        nowMs = 11_999L
        controller1.onTick(nowMs)
        assertTrue(controller1.state.value.wrongCodeVisible)

        nowMs = 12_000L
        controller1.onTick(nowMs)
        assertFalse(controller1.state.value.wrongCodeVisible)

        // Simulate process death & restoration from persisted progress JSON
        val controller2 = QrMissionController(
            config = config,
            startProgressJson = latestProgress,
            onProgress = { latestProgress = it },
            onComplete = { completed++ },
            touchClock = {},
            onWrongFeedback = { wrongVibrations++ },
            onSuccessFeedback = { successFeedbacks++ },
            clockMillis = { nowMs },
        )

        assertEquals(1, controller2.state.value.attempts)
        assertTrue(controller2.onDecodedText(expectedText))
        assertTrue(controller2.state.value.completed)
        assertEquals(1, successFeedbacks)
        assertEquals(1, completed)
    }

    @Test
    fun cameraFailureFallback_switchesToMathsMedium3_logsAndRestores() {
        val logs = mutableListOf<String>()
        var progress = ""
        val config = MissionConfig.Qr(label = "Desk", codeHash = sha256Hex("DeskCode"))

        val controller1 = QrMissionController(
            config = config,
            startProgressJson = "",
            onProgress = { progress = it },
            onComplete = {},
            touchClock = {},
            onFallbackLog = { logs.add(it) },
        )

        controller1.onCameraOpenFailedAfterRetries()
        assertEquals(listOf(ERROR_MISSION_FALLBACK), logs)
        assertTrue(controller1.state.value.fallbackActive)
        assertEquals(MathsDifficulty.MEDIUM, QR_FALLBACK_MATHS_CONFIG.difficulty)
        assertEquals(3, QR_FALLBACK_MATHS_CONFIG.count)

        val resolvedFromRegistry = resolveMissionConfigOrFallback(config, logError = { logs.add(it) })
        assertEquals(MathsDifficulty.MEDIUM, resolvedFromRegistry.difficulty)
        assertEquals(3, resolvedFromRegistry.count)

        controller1.onFallbackMathsProgress("""{"solvedCount":2}""")

        // Restore mid-fallback after process kill
        val controller2 = QrMissionController(
            config = config,
            startProgressJson = progress,
            onProgress = { progress = it },
            onComplete = {},
            touchClock = {},
        )
        assertTrue(controller2.state.value.fallbackActive)
        assertEquals("""{"solvedCount":2}""", controller2.state.value.fallbackMathsJson)
    }

    @Test
    fun fortySecondPauseRule_countsWrongAndRightQrScans() {
        var nowMs = 1_000_000L
        var timeoutEvents = 0
        var persistedTouch = 0L
        var latestTouch = 0L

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
        assertTrue(timerEngine.currentMuted)
        assertEquals(1_040_000L, timerEngine.currentDeadlineMs)

        val controller = QrMissionController(
            config = MissionConfig.Qr(label = "Shelf", codeHash = sha256Hex("ExactShelfCode")),
            startProgressJson = "",
            onProgress = {},
            onComplete = {},
            touchClock = { touchNow ->
                latestTouch = touchNow
                timerEngine.onTouch(touchNowMs = touchNow, persistedLastProgressAt = persistedTouch)
            },
            clockMillis = { nowMs },
        )

        // Wrong scan at 35 s must extend pause deadline by 40 s (to 75 s)
        nowMs = 1_035_000L
        assertFalse(controller.onDecodedText("WrongScan"))
        assertEquals(1_075_000L, timerEngine.currentDeadlineMs)

        nowMs = 1_045_000L
        assertFalse(timerEngine.evaluateTick(nowMs = nowMs, persistedLastProgressAt = persistedTouch, lastTouchMillis = latestTouch))
        assertTrue(timerEngine.currentMuted)
        assertEquals(0, timeoutEvents)

        // Wait past 40.001 s since last scan -> alarm returns
        nowMs = 1_075_001L
        assertTrue(timerEngine.evaluateTick(nowMs = nowMs, persistedLastProgressAt = persistedTouch, lastTouchMillis = latestTouch))
        assertFalse(timerEngine.currentMuted)
        assertEquals(1, timeoutEvents)

        // Right scan after timeout pauses sound again and finishes mission
        nowMs = 1_076_000L
        assertTrue(controller.onDecodedText("ExactShelfCode"))
        assertTrue(timerEngine.currentMuted)
        assertNotEquals(1_075_000L, timerEngine.currentDeadlineMs)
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

    private fun renderBarcodeLuminance(
        content: String,
        format: BarcodeFormat,
        targetWidth: Int,
        targetHeight: Int,
    ): RotatedLuminance {
        val matrix = MultiFormatWriter().encode(content, format, targetWidth, targetHeight)
        val width = matrix.width
        val height = matrix.height
        val bytes = ByteArray(width * height) { index ->
            val y = index / width
            val x = index % width
            if (matrix.get(x, y)) 0x10.toByte() else 0xF0.toByte()
        }
        return RotatedLuminance(bytes = bytes, width = width, height = height)
    }

    private fun rotateLuminanceArbitraryAngle(
        src: ByteArray,
        width: Int,
        height: Int,
        angleDegrees: Double,
    ): RotatedLuminance {
        val canvasSize = (maxOf(width, height) * 1.5).roundToInt()
        val out = ByteArray(canvasSize * canvasSize) { 0xF0.toByte() }
        val rad = Math.toRadians(angleDegrees)
        val cosA = cos(rad)
        val sinA = sin(rad)
        val srcCx = width / 2.0
        val srcCy = height / 2.0
        val dstCx = canvasSize / 2.0
        val dstCy = canvasSize / 2.0

        for (y in 0 until canvasSize) {
            val dy = y - dstCy
            for (x in 0 until canvasSize) {
                val dx = x - dstCx
                val sx = (dx * cosA + dy * sinA + srcCx).roundToInt()
                val sy = (-dx * sinA + dy * cosA + srcCy).roundToInt()
                if (sx in 0 until width && sy in 0 until height) {
                    out[y * canvasSize + x] = src[sy * width + sx]
                }
            }
        }
        return RotatedLuminance(out, width = canvasSize, height = canvasSize)
    }

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }
}
