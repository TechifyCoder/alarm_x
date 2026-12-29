package com.riseup.alarm.diag

import java.util.Locale

/**
 * Tunable sensor mission thresholds exposed in the Developer Sensor Lab.
 */
data class DevConfig(
    val stepMinIntervalMs: Int = DEFAULT_STEP_MIN_INTERVAL_MS,
    val stepMaxIntervalMs: Int = DEFAULT_STEP_MAX_INTERVAL_MS,
    val stepGyroMax: Float = DEFAULT_STEP_GYRO_MAX,
    val stepAccelMin: Float = DEFAULT_STEP_ACCEL_MIN,
    val spotMinCadenceSpm: Int = DEFAULT_SPOT_MIN_CADENCE_SPM,
    val spotWindowMs: Int = DEFAULT_SPOT_WINDOW_MS,
    val squatMinCycleMs: Int = DEFAULT_SQUAT_MIN_CYCLE_MS,
    val squatMaxCycleMs: Int = DEFAULT_SQUAT_MAX_CYCLE_MS,
    val squatMinPeak: Float = DEFAULT_SQUAT_MIN_PEAK,
    val squatGyroMax: Float = DEFAULT_SQUAT_GYRO_MAX,
    val squatTiltMaxDeg: Int = DEFAULT_SQUAT_TILT_MAX_DEG,
    val strideFactor: Float = DEFAULT_STRIDE_FACTOR,
    val headingSmoothSteps: Int = DEFAULT_HEADING_SMOOTH_STEPS,
    val photoHammingMax: Int = DEFAULT_PHOTO_HAMMING_MAX,
    val photoCorrMin: Float = DEFAULT_PHOTO_CORR_MIN,
) {
    fun clamped(): DevConfig = DevConfig(
        stepMinIntervalMs = stepMinIntervalMs.coerceIn(STEP_MIN_INTERVAL_MIN, STEP_MIN_INTERVAL_MAX),
        stepMaxIntervalMs = stepMaxIntervalMs.coerceIn(STEP_MAX_INTERVAL_MIN, STEP_MAX_INTERVAL_MAX),
        stepGyroMax = clampFloat(stepGyroMax, DEFAULT_STEP_GYRO_MAX, STEP_GYRO_MAX_MIN, STEP_GYRO_MAX_MAX),
        stepAccelMin = clampFloat(stepAccelMin, DEFAULT_STEP_ACCEL_MIN, STEP_ACCEL_MIN_MIN, STEP_ACCEL_MIN_MAX),
        spotMinCadenceSpm = spotMinCadenceSpm.coerceIn(SPOT_MIN_CADENCE_MIN, SPOT_MIN_CADENCE_MAX),
        spotWindowMs = spotWindowMs.coerceIn(SPOT_WINDOW_MIN, SPOT_WINDOW_MAX),
        squatMinCycleMs = squatMinCycleMs.coerceIn(SQUAT_MIN_CYCLE_MIN, SQUAT_MIN_CYCLE_MAX),
        squatMaxCycleMs = squatMaxCycleMs.coerceIn(SQUAT_MAX_CYCLE_MIN, SQUAT_MAX_CYCLE_MAX),
        squatMinPeak = clampFloat(squatMinPeak, DEFAULT_SQUAT_MIN_PEAK, SQUAT_MIN_PEAK_MIN, SQUAT_MIN_PEAK_MAX),
        squatGyroMax = clampFloat(squatGyroMax, DEFAULT_SQUAT_GYRO_MAX, SQUAT_GYRO_MAX_MIN, SQUAT_GYRO_MAX_MAX),
        squatTiltMaxDeg = squatTiltMaxDeg.coerceIn(SQUAT_TILT_MAX_MIN, SQUAT_TILT_MAX_MAX),
        strideFactor = clampFloat(strideFactor, DEFAULT_STRIDE_FACTOR, STRIDE_FACTOR_MIN, STRIDE_FACTOR_MAX),
        headingSmoothSteps = headingSmoothSteps.coerceIn(HEADING_SMOOTH_STEPS_MIN, HEADING_SMOOTH_STEPS_MAX),
        photoHammingMax = photoHammingMax.coerceIn(PHOTO_HAMMING_MAX_MIN, PHOTO_HAMMING_MAX_MAX),
        photoCorrMin = clampFloat(photoCorrMin, DEFAULT_PHOTO_CORR_MIN, PHOTO_CORR_MIN_MIN, PHOTO_CORR_MIN_MAX),
    )

    fun toKeyValueLines(): List<String> {
        val c = clamped()
        return listOf(
            "STEP_MIN_INTERVAL_MS=${c.stepMinIntervalMs}",
            "STEP_MAX_INTERVAL_MS=${c.stepMaxIntervalMs}",
            "STEP_GYRO_MAX=${formatDecimal(c.stepGyroMax, 1)}",
            "STEP_ACCEL_MIN=${formatDecimal(c.stepAccelMin, 1)}",
            "SPOT_MIN_CADENCE_SPM=${c.spotMinCadenceSpm}",
            "SPOT_WINDOW_MS=${c.spotWindowMs}",
            "SQUAT_MIN_CYCLE_MS=${c.squatMinCycleMs}",
            "SQUAT_MAX_CYCLE_MS=${c.squatMaxCycleMs}",
            "SQUAT_MIN_PEAK=${formatDecimal(c.squatMinPeak, 1)}",
            "SQUAT_GYRO_MAX=${formatDecimal(c.squatGyroMax, 1)}",
            "SQUAT_TILT_MAX_DEG=${c.squatTiltMaxDeg}",
            "STRIDE_FACTOR=${formatDecimal(c.strideFactor, 2)}",
            "HEADING_SMOOTH_STEPS=${c.headingSmoothSteps}",
            "PHOTO_HAMMING_MAX=${c.photoHammingMax}",
            "PHOTO_CORR_MIN=${formatDecimal(c.photoCorrMin, 2)}",
        )
    }

    companion object {
        const val DEFAULT_STEP_MIN_INTERVAL_MS = 280
        const val STEP_MIN_INTERVAL_MIN = 150
        const val STEP_MIN_INTERVAL_MAX = 500

        const val DEFAULT_STEP_MAX_INTERVAL_MS = 1500
        const val STEP_MAX_INTERVAL_MIN = 800
        const val STEP_MAX_INTERVAL_MAX = 3000

        const val DEFAULT_STEP_GYRO_MAX = 3.0f
        const val STEP_GYRO_MAX_MIN = 1.0f
        const val STEP_GYRO_MAX_MAX = 8.0f

        const val DEFAULT_STEP_ACCEL_MIN = 1.0f
        const val STEP_ACCEL_MIN_MIN = 0.3f
        const val STEP_ACCEL_MIN_MAX = 3.0f

        const val DEFAULT_SPOT_MIN_CADENCE_SPM = 110
        const val SPOT_MIN_CADENCE_MIN = 80
        const val SPOT_MIN_CADENCE_MAX = 160

        const val DEFAULT_SPOT_WINDOW_MS = 10_000
        const val SPOT_WINDOW_MIN = 5_000
        const val SPOT_WINDOW_MAX = 20_000

        const val DEFAULT_SQUAT_MIN_CYCLE_MS = 1200
        const val SQUAT_MIN_CYCLE_MIN = 600
        const val SQUAT_MIN_CYCLE_MAX = 2500

        const val DEFAULT_SQUAT_MAX_CYCLE_MS = 4000
        const val SQUAT_MAX_CYCLE_MIN = 2000
        const val SQUAT_MAX_CYCLE_MAX = 8000

        const val DEFAULT_SQUAT_MIN_PEAK = 1.5f
        const val SQUAT_MIN_PEAK_MIN = 0.5f
        const val SQUAT_MIN_PEAK_MAX = 4.0f

        const val DEFAULT_SQUAT_GYRO_MAX = 2.5f
        const val SQUAT_GYRO_MAX_MIN = 1.0f
        const val SQUAT_GYRO_MAX_MAX = 8.0f

        const val DEFAULT_SQUAT_TILT_MAX_DEG = 35
        const val SQUAT_TILT_MAX_MIN = 10
        const val SQUAT_TILT_MAX_MAX = 70

        const val DEFAULT_STRIDE_FACTOR = 0.43f
        const val STRIDE_FACTOR_MIN = 0.35f
        const val STRIDE_FACTOR_MAX = 0.60f

        const val DEFAULT_HEADING_SMOOTH_STEPS = 3
        const val HEADING_SMOOTH_STEPS_MIN = 1
        const val HEADING_SMOOTH_STEPS_MAX = 8

        const val DEFAULT_PHOTO_HAMMING_MAX = 18
        const val PHOTO_HAMMING_MAX_MIN = 4
        const val PHOTO_HAMMING_MAX_MAX = 32

        const val DEFAULT_PHOTO_CORR_MIN = 0.70f
        const val PHOTO_CORR_MIN_MIN = 0.40f
        const val PHOTO_CORR_MIN_MAX = 0.95f

        private fun clampFloat(value: Float, fallback: Float, min: Float, max: Float): Float {
            if (value.isNaN() || value.isInfinite()) return fallback
            return value.coerceIn(min, max)
        }

        private fun formatDecimal(value: Float, decimals: Int): String =
            String.format(Locale.US, "%.${decimals}f", value)
    }
}
