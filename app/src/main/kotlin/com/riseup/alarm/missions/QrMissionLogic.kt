package com.riseup.alarm.missions

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.QR_LABEL_MAX_LENGTH
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.engine.MissionActivityClock
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val QR_MAX_DECODE_FPS = 5
const val QR_MIN_FRAME_INTERVAL_MS = 1_000L / QR_MAX_DECODE_FPS
const val QR_WRONG_FEEDBACK_MS = 2_000L
const val QR_WRONG_VIBRATE_MS = 200L
const val QR_CAMERA_MAX_TRIES = 3

private const val QR_VIBRATE_COOLDOWN_MS = 1_500L
private const val QR_LOG_TAG = "QrMission"

val QR_SUPPORTED_FORMATS: List<BarcodeFormat> = listOf(
    BarcodeFormat.QR_CODE,
    BarcodeFormat.EAN_13,
    BarcodeFormat.EAN_8,
    BarcodeFormat.UPC_A,
    BarcodeFormat.UPC_E,
    BarcodeFormat.CODE_128,
    BarcodeFormat.CODE_39,
    BarcodeFormat.DATA_MATRIX,
)

val QR_FALLBACK_MATHS_CONFIG: MissionConfig.Maths = MissionConfig.Maths(
    difficulty = MathsDifficulty.MEDIUM,
    count = 3,
)

fun sha256Hex(raw: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
    return buildString(digest.size * 2) {
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            append(HEX_DIGITS[value ushr 4])
            append(HEX_DIGITS[value and 0x0F])
        }
    }
}

private const val HEX_DIGITS = "0123456789abcdef"

fun verifyQrCodeHash(rawText: String, expectedHash: String): Boolean {
    if (rawText.isEmpty() || expectedHash.isBlank()) return false
    return sha256Hex(rawText) == expectedHash.trim().lowercase(Locale.US)
}

fun clampQrLabel(label: String): String = label.take(QR_LABEL_MAX_LENGTH)

class QrDecodeThrottle(
    private val minIntervalMs: Long = QR_MIN_FRAME_INTERVAL_MS,
) {
    private var lastAttemptMs: Long = Long.MIN_VALUE

    @Synchronized
    fun shouldDecode(nowMs: Long): Boolean {
        val allowed = lastAttemptMs == Long.MIN_VALUE || nowMs - lastAttemptMs >= minIntervalMs
        if (allowed) {
            lastAttemptMs = nowMs
        }
        return allowed
    }

    @Synchronized
    fun reset() {
        lastAttemptMs = Long.MIN_VALUE
    }
}

data class RotatedLuminance(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)

fun extractLuminancePlane(
    planeBuffer: ByteBuffer,
    rowStride: Int,
    pixelStride: Int,
    width: Int,
    height: Int,
): ByteArray {
    val output = ByteArray(width * height)
    if (width <= 0 || height <= 0) return output

    val dup = planeBuffer.duplicate()
    dup.rewind()
    val remaining = dup.remaining()

    if (pixelStride == 1 && rowStride == width && remaining >= output.size) {
        dup.get(output, 0, output.size)
        return output
    }

    var outOffset = 0
    for (row in 0 until height) {
        val rowStart = row * rowStride
        if (rowStart >= remaining) break
        if (pixelStride == 1) {
            val copyLen = minOf(width, remaining - rowStart)
            dup.position(rowStart)
            dup.get(output, outOffset, copyLen)
            outOffset += width
        } else {
            for (col in 0 until width) {
                val idx = rowStart + col * pixelStride
                output[outOffset++] = if (idx < remaining) dup.get(idx) else 0
            }
        }
    }
    return output
}

fun rotateLuminanceClockwise(
    data: ByteArray,
    width: Int,
    height: Int,
    degrees: Int,
): RotatedLuminance {
    if (width <= 0 || height <= 0 || data.size < width * height) {
        return RotatedLuminance(data, width, height)
    }
    return when (((degrees % 360) + 360) % 360) {
        90 -> {
            val out = ByteArray(width * height)
            for (y in 0 until height) {
                val srcRow = y * width
                val dstX = height - 1 - y
                for (x in 0 until width) {
                    out[x * height + dstX] = data[srcRow + x]
                }
            }
            RotatedLuminance(out, width = height, height = width)
        }
        180 -> {
            val out = ByteArray(width * height)
            for (y in 0 until height) {
                val srcRow = y * width
                val dstRow = (height - 1 - y) * width
                for (x in 0 until width) {
                    out[dstRow + (width - 1 - x)] = data[srcRow + x]
                }
            }
            RotatedLuminance(out, width = width, height = height)
        }
        270 -> {
            val out = ByteArray(width * height)
            for (y in 0 until height) {
                val srcRow = y * width
                for (x in 0 until width) {
                    out[(width - 1 - x) * height + y] = data[srcRow + x]
                }
            }
            RotatedLuminance(out, width = height, height = width)
        }
        else -> RotatedLuminance(data, width = width, height = height)
    }
}

fun createQrMultiFormatReader(): MultiFormatReader = MultiFormatReader().apply {
    setHints(
        mapOf(
            DecodeHintType.POSSIBLE_FORMATS to QR_SUPPORTED_FORMATS,
            DecodeHintType.TRY_HARDER to true,
        ),
    )
}

fun decodeLuminanceWithZxing(
    luminance: ByteArray,
    width: Int,
    height: Int,
    rotationDegrees: Int = 0,
    reader: MultiFormatReader = createQrMultiFormatReader(),
): String? {
    if (width <= 0 || height <= 0 || luminance.size < width * height) return null

    val primary = rotateLuminanceClockwise(luminance, width, height, rotationDegrees)
    decodeSingleOrientation(primary.bytes, primary.width, primary.height, reader, inverted = false)?.let {
        return it
    }

    // 1D barcodes need bars aligned perpendicular to the scanline; retry +90 deg.
    val rotated90 = rotateLuminanceClockwise(primary.bytes, primary.width, primary.height, 90)
    decodeSingleOrientation(rotated90.bytes, rotated90.width, rotated90.height, reader, inverted = false)?.let {
        return it
    }

    // Support light-on-dark QR codes displayed on dark screens.
    return decodeSingleOrientation(primary.bytes, primary.width, primary.height, reader, inverted = true)
}

private fun decodeSingleOrientation(
    bytes: ByteArray,
    width: Int,
    height: Int,
    reader: MultiFormatReader,
    inverted: Boolean,
): String? {
    val baseSource = PlanarYUVLuminanceSource(
        bytes,
        width,
        height,
        0,
        0,
        width,
        height,
        false,
    )
    val source = if (inverted) baseSource.invert() else baseSource
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    return try {
        reader.decodeWithState(bitmap).text
    } catch (_: ReaderException) {
        null
    } finally {
        reader.reset()
    }
}

enum class QrCameraPermissionState {
    GRANTED,
    NEEDS_RATIONALE,
    DENIED_OPEN_SETTINGS,
}

fun decideQrCameraPermissionState(
    hasPermission: Boolean,
    permissionAsked: Boolean,
    shouldShowRationale: Boolean,
    deniedThisSession: Boolean = false,
): QrCameraPermissionState = when {
    hasPermission -> QrCameraPermissionState.GRANTED
    deniedThisSession -> QrCameraPermissionState.DENIED_OPEN_SETTINGS
    !permissionAsked || shouldShowRationale -> QrCameraPermissionState.NEEDS_RATIONALE
    else -> QrCameraPermissionState.DENIED_OPEN_SETTINGS
}

fun shouldShowQrTorchControl(hasFlashUnit: Boolean): Boolean = hasFlashUnit

@Serializable
data class QrProgress(
    val attempts: Int = 0,
    val fallbackActive: Boolean = false,
    val fallbackMathsJson: String = "",
)

private val qrProgressJsonCodec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeQrProgress(progress: QrProgress): String =
    qrProgressJsonCodec.encodeToString(progress)

fun decodeQrProgress(json: String): QrProgress? {
    if (json.isBlank()) return null
    return runCatching {
        qrProgressJsonCodec.decodeFromString<QrProgress>(json)
    }.getOrNull()
}

data class QrMissionUiState(
    val label: String,
    val wrongCodeVisible: Boolean = false,
    val wrongFeedbackExpiresAt: Long = 0L,
    val attempts: Int = 0,
    val fallbackActive: Boolean = false,
    val fallbackMathsJson: String = "",
    val completed: Boolean = false,
)

class QrMissionController(
    private val config: MissionConfig.Qr,
    startProgressJson: String,
    private val onProgress: (String) -> Unit,
    private val onComplete: () -> Unit,
    private val touchClock: (Long) -> Unit = { MissionActivityClock.touch(it) },
    private val onWrongFeedback: () -> Unit = {},
    private val onSuccessFeedback: () -> Unit = {},
    private val onFallbackLog: (String) -> Unit = { code -> AppLog.log("E", QR_LOG_TAG, code) },
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val restored = decodeQrProgress(startProgressJson)
    private var lastWrongHash: String? = null
    private var lastWrongVibrateMs: Long = Long.MIN_VALUE

    private val _state = MutableStateFlow(
        QrMissionUiState(
            label = config.label,
            attempts = restored?.attempts ?: 0,
            fallbackActive = restored?.fallbackActive ?: false,
            fallbackMathsJson = restored?.fallbackMathsJson ?: "",
        ),
    )
    val state: StateFlow<QrMissionUiState> = _state.asStateFlow()

    fun onDecodedText(rawText: String): Boolean {
        val current = _state.value
        if (current.completed || current.fallbackActive || rawText.isEmpty()) return false

        val now = clockMillis()
        touchClock(now)

        val matched = verifyQrCodeHash(rawText, config.codeHash)
        val nextAttempts = current.attempts + 1
        return if (matched) {
            _state.value = current.copy(
                attempts = nextAttempts,
                wrongCodeVisible = false,
                wrongFeedbackExpiresAt = 0L,
                completed = true,
            )
            onProgress(
                encodeQrProgress(
                    QrProgress(
                        attempts = nextAttempts,
                        fallbackActive = false,
                        fallbackMathsJson = current.fallbackMathsJson,
                    ),
                ),
            )
            onSuccessFeedback()
            onComplete()
            true
        } else {
            val scannedHash = sha256Hex(rawText)
            val shouldVibrate = !current.wrongCodeVisible ||
                scannedHash != lastWrongHash ||
                lastWrongVibrateMs == Long.MIN_VALUE ||
                now - lastWrongVibrateMs >= QR_VIBRATE_COOLDOWN_MS
            lastWrongHash = scannedHash
            _state.value = current.copy(
                attempts = nextAttempts,
                wrongCodeVisible = true,
                wrongFeedbackExpiresAt = now + QR_WRONG_FEEDBACK_MS,
            )
            onProgress(
                encodeQrProgress(
                    QrProgress(
                        attempts = nextAttempts,
                        fallbackActive = false,
                        fallbackMathsJson = current.fallbackMathsJson,
                    ),
                ),
            )
            if (shouldVibrate) {
                lastWrongVibrateMs = now
                onWrongFeedback()
            }
            false
        }
    }

    fun onTick(nowMs: Long = clockMillis()) {
        val current = _state.value
        if (current.wrongCodeVisible && nowMs >= current.wrongFeedbackExpiresAt) {
            _state.value = current.copy(
                wrongCodeVisible = false,
                wrongFeedbackExpiresAt = 0L,
            )
        }
    }

    fun onCameraOpenFailedAfterRetries() {
        val current = _state.value
        if (current.completed || current.fallbackActive) return
        onFallbackLog(ERROR_MISSION_FALLBACK)
        _state.value = current.copy(
            fallbackActive = true,
            wrongCodeVisible = false,
            wrongFeedbackExpiresAt = 0L,
        )
        onProgress(
            encodeQrProgress(
                QrProgress(
                    attempts = current.attempts,
                    fallbackActive = true,
                    fallbackMathsJson = current.fallbackMathsJson,
                ),
            ),
        )
    }

    fun onFallbackMathsProgress(mathsJson: String) {
        val current = _state.value
        if (current.completed) return
        _state.value = current.copy(
            fallbackActive = true,
            fallbackMathsJson = mathsJson,
        )
        onProgress(
            encodeQrProgress(
                QrProgress(
                    attempts = current.attempts,
                    fallbackActive = true,
                    fallbackMathsJson = mathsJson,
                ),
            ),
        )
    }
}
