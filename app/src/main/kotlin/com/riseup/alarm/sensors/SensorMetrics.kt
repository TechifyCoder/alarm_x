package com.riseup.alarm.sensors

import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.missions.PdrPoint
import com.riseup.alarm.missions.SquatPhase
import com.riseup.alarm.missions.SquatRejectReason
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class SensorTypeKey {
    STEP_DETECTOR,
    GRAVITY,
    LINEAR_ACCELERATION,
    GYROSCOPE,
    ROTATION_VECTOR,
    ACCELEROMETER,
}

enum class SensorAccuracyLabel {
    HIGH,
    MEDIUM,
    LOW,
    UNRELIABLE,
}

data class SensorSnapshot(
    val isListening: Boolean = false,
    val stepsTotal: Int = 0,
    val cadenceSpm: Float = 0f,
    val headingDegrees: Float? = null,
    val headingAccuracy: SensorAccuracyLabel = SensorAccuracyLabel.UNRELIABLE,
    val verticalLinearAccel: Float = 0f,
    val gyroMagnitude: Float = 0f,
    val phoneTiltDegrees: Float = 0f,
    val availability: Map<SensorTypeKey, Boolean> = SensorTypeKey.entries.associateWith { false },
    val squatPhase: SquatPhase = SquatPhase.IDLE,
    val squatRepsInLab: Int = 0,
    val lastSquatRejectReason: SquatRejectReason? = null,
    val acceptedSteps: Int = 0,
    val rejectedSteps: Int = 0,
    val pathPoints: List<PdrPoint> = listOf(PdrPoint(0f, 0f)),
    val netDisplacementMeters: Float = 0f,
    val pathLengthMeters: Float = 0f,
) {
    val hasStepFallbackWarning: Boolean
        get() = availability[SensorTypeKey.STEP_DETECTOR] != true &&
            availability[SensorTypeKey.ACCELEROMETER] != true
}

/**
 * Computes step cadence in steps per minute over a trailing [windowMillis] (default 10 s).
 */
class CadenceWindow(
    private val windowMillis: Long = DEFAULT_CADENCE_WINDOW_MS,
) {
    private val timestamps = ArrayDeque<Long>()

    fun recordStep(timestampMillis: Long) {
        timestamps.addLast(timestampMillis)
        prune(timestampMillis)
    }

    fun cadenceSpm(nowMillis: Long): Float {
        if (windowMillis <= 0L) return 0f
        prune(nowMillis)
        if (timestamps.isEmpty()) return 0f
        return (timestamps.size * 60_000f) / windowMillis.toFloat()
    }

    fun reset() {
        timestamps.clear()
    }

    private fun prune(nowMillis: Long) {
        val cutoff = nowMillis - windowMillis
        while (timestamps.isNotEmpty() && timestamps.first() < cutoff) {
            timestamps.removeFirst()
        }
    }

    companion object {
        const val DEFAULT_CADENCE_WINDOW_MS = 10_000L
    }
}

/**
 * Circular unit-vector smoother for heading angles in [0, 360) degrees so wrap-around at 0/360
 * averages cleanly.
 */
class CircularHeadingSmoother {
    private val samples = ArrayDeque<Float>()

    fun add(rawDegrees: Float, maxSteps: Int): Float {
        val limit = maxSteps.coerceIn(
            DevConfig.HEADING_SMOOTH_STEPS_MIN,
            DevConfig.HEADING_SMOOTH_STEPS_MAX,
        )
        val normalized = normalizeDegrees(rawDegrees)
        samples.addLast(normalized)
        while (samples.size > limit) {
            samples.removeFirst()
        }
        var sumCos = 0.0
        var sumSin = 0.0
        for (deg in samples) {
            val rad = deg * PI / 180.0
            sumCos += cos(rad)
            sumSin += sin(rad)
        }
        val avgRad = atan2(sumSin, sumCos)
        return normalizeDegrees((avgRad * 180.0 / PI).toFloat())
    }

    fun reset() {
        samples.clear()
    }
}

fun normalizeDegrees(degrees: Float): Float {
    if (degrees.isNaN() || degrees.isInfinite()) return 0f
    val mod = degrees % 360f
    val nonNegative = if (mod < 0f) mod + 360f else mod
    return if (nonNegative >= 360f || nonNegative == -0.0f) 0f else nonNegative
}

fun gyroMagnitude(x: Float, y: Float, z: Float): Float =
    sqrt((x * x + y * y + z * z).toDouble()).toFloat()

/**
 * Projects linear acceleration onto the unit gravity axis; falls back to [az] when no gravity
 * reference is available yet.
 */
fun verticalLinearAcceleration(
    ax: Float,
    ay: Float,
    az: Float,
    gx: Float,
    gy: Float,
    gz: Float,
): Float {
    val gMag = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
    if (gMag < 1e-3f) return az
    return (ax * gx + ay * gy + az * gz) / gMag
}

/**
 * Computes phone tilt angle in degrees from horizontal (0 deg flat, 90 deg upright).
 */
fun phoneTiltDegrees(gx: Float, gy: Float, gz: Float): Float {
    val gMag = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
    if (gMag < 1e-3f) return 0f
    val cosTheta = (abs(gz) / gMag).coerceIn(0f, 1f)
    return (acos(cosTheta.toDouble()) * 180.0 / PI).toFloat()
}

/**
 * Computes tilt angle in degrees away from portrait upright (+Y up, screen facing out):
 * 0 deg when held upright portrait, 90 deg when laid flat, 180 deg when upside down.
 */
fun uprightTiltDegrees(gx: Float, gy: Float, gz: Float): Float {
    val gMag = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
    if (gMag < 1e-3f) return 0f
    val cosTheta = (gy / gMag).coerceIn(-1f, 1f)
    return (acos(cosTheta.toDouble()) * 180.0 / PI).toFloat()
}

fun accuracyFromAndroidValue(accuracy: Int): SensorAccuracyLabel = when (accuracy) {
    3 -> SensorAccuracyLabel.HIGH
    2 -> SensorAccuracyLabel.MEDIUM
    1 -> SensorAccuracyLabel.LOW
    else -> SensorAccuracyLabel.UNRELIABLE
}

fun formatSensorDebugLog(
    deviceModel: String,
    androidVersion: String,
    availability: Map<SensorTypeKey, Boolean>,
    devConfig: DevConfig,
    lastLogLines: List<String>,
): String {
    val sb = StringBuilder()
    sb.appendLine("=== Riseup Sensor Lab Debug Log ===")
    sb.appendLine("Device: $deviceModel")
    sb.appendLine("Android: $androidVersion")
    sb.appendLine("Sensors:")
    SensorTypeKey.entries.forEach { key ->
        val status = if (availability[key] == true) "Available" else "Missing"
        sb.appendLine("  ${key.name}=$status")
    }
    sb.appendLine("DevConfig:")
    devConfig.toKeyValueLines().forEach { line ->
        sb.appendLine("  $line")
    }
    val tail = lastLogLines.takeLast(DEBUG_LOG_TAIL_LIMIT)
    sb.appendLine("AppLog (last ${tail.size}):")
    if (tail.isEmpty()) {
        sb.appendLine("  (empty)")
    } else {
        tail.forEach { line ->
            sb.appendLine("  $line")
        }
    }
    return sb.toString().trimEnd()
}

fun formatOneDecimal(value: Float): String = String.format(Locale.US, "%.1f", value)

fun formatTwoDecimals(value: Float): String = String.format(Locale.US, "%.2f", value)

const val DEBUG_LOG_TAIL_LIMIT = 30
