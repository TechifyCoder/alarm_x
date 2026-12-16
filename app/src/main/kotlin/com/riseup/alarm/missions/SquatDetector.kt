package com.riseup.alarm.missions

import com.riseup.alarm.diag.DevConfig
import kotlin.math.abs

enum class SquatPhase {
    IDLE,
    DOWN_1,
    UP_2,
    DOWN_3,
}

enum class SquatRejectReason {
    TOO_FAST,
    TOO_SLOW,
    SHAKING,
    TILTED,
    WEAK,
}

sealed class SquatEvent {
    data class RepCounted(
        val minExcursionPeak: Float,
        val durationMs: Long,
    ) : SquatEvent()

    data class RepRejected(
        val reason: SquatRejectReason,
        val durationMs: Long = 0L,
    ) : SquatEvent()
}

/**
 * Pure Kotlin state machine detecting a squat rep as three consecutive excursions
 * `NEGATIVE -> POSITIVE -> NEGATIVE` against threshold `T`.
 *
 * Excursion threshold crossing uses `|aVertical| >= threshold`, while sub-threshold attempts above
 * [weakFloor] still complete phase tracking so shallow attempts emit [SquatRejectReason.WEAK].
 */
class SquatDetector(
    minCycleMs: Int = DevConfig.DEFAULT_SQUAT_MIN_CYCLE_MS,
    maxCycleMs: Int = DevConfig.DEFAULT_SQUAT_MAX_CYCLE_MS,
    maxGyroMag: Float = DevConfig.DEFAULT_SQUAT_GYRO_MAX,
    maxTiltDeg: Int = DevConfig.DEFAULT_SQUAT_TILT_MAX_DEG,
    initialThreshold: Float = DevConfig.DEFAULT_SQUAT_MIN_PEAK,
) {
    private var minCycleMs: Int = minCycleMs.coerceAtLeast(1)
    private var maxCycleMs: Int = maxCycleMs.coerceAtLeast(this.minCycleMs)
    private var maxGyroMag: Float = maxGyroMag.coerceAtLeast(0.1f)
    private var maxTiltDeg: Int = maxTiltDeg.coerceIn(1, 180)
    private var threshold: Float = initialThreshold.coerceAtLeast(MIN_THRESHOLD)

    var phase: SquatPhase = SquatPhase.IDLE
        private set

    var lastRejectReason: SquatRejectReason? = null
        private set

    private var lastSampleMs: Long = Long.MIN_VALUE
    private var settlingNegativeTail: Boolean = false

    private var weakStartMs: Long = 0L
    private var strongStartMs: Long? = null
    private var weakLastActiveMs: Long = 0L

    private var weakStartTiltDeg: Float = 0f
    private var strongStartTiltDeg: Float? = null
    private var maxCycleGyroMag: Float = 0f

    private var peak1: Float = 0f
    private var peak2: Float = 0f
    private var peak3: Float = 0f
    private var phase1Strong: Boolean = false
    private var phase2Strong: Boolean = false
    private var phase3Strong: Boolean = false
    private var inStrongPhase3: Boolean = false

    fun currentThreshold(): Float = threshold

    fun setThreshold(value: Float) {
        if (!value.isNaN() && !value.isInfinite()) {
            threshold = value.coerceAtLeast(MIN_THRESHOLD)
        }
    }

    fun updateConfig(
        minCycleMs: Int,
        maxCycleMs: Int,
        maxGyroMag: Float,
        maxTiltDeg: Int,
        threshold: Float = this.threshold,
    ) {
        this.minCycleMs = minCycleMs.coerceAtLeast(1)
        this.maxCycleMs = maxCycleMs.coerceAtLeast(this.minCycleMs)
        this.maxGyroMag = maxGyroMag.coerceAtLeast(0.1f)
        this.maxTiltDeg = maxTiltDeg.coerceIn(1, 180)
        setThreshold(threshold)
    }

    fun reset() {
        phase = SquatPhase.IDLE
        lastSampleMs = Long.MIN_VALUE
        settlingNegativeTail = false
        clearCycle()
    }

    fun consume(
        tMs: Long,
        aVertical: Float,
        gyroMag: Float,
        tiltDeg: Float,
    ): SquatEvent? {
        if (aVertical.isNaN() || gyroMag.isNaN() || tiltDeg.isNaN()) return null
        val safeTimeMs = if (lastSampleMs != Long.MIN_VALUE && tMs < lastSampleMs) {
            lastSampleMs
        } else {
            tMs
        }
        lastSampleMs = safeTimeMs

        val floor = weakFloor()

        if (settlingNegativeTail) {
            if (aVertical > -floor) {
                settlingNegativeTail = false
            } else {
                return null
            }
        }

        if (phase != SquatPhase.IDLE) {
            val cycleOrigin = strongStartMs ?: weakStartMs
            val staleLimit = maxCycleMs.toLong() + STALE_TIMEOUT_GRACE_MS
            if ((safeTimeMs - cycleOrigin) > staleLimit) {
                val hadProgressed = phase == SquatPhase.UP_2 || phase == SquatPhase.DOWN_3
                val duration = (safeTimeMs - cycleOrigin).coerceAtLeast(0L)
                resetCycleStateOnly()
                if (hadProgressed) {
                    val event = SquatEvent.RepRejected(SquatRejectReason.TOO_SLOW, duration)
                    lastRejectReason = SquatRejectReason.TOO_SLOW
                    return event
                }
            }
        }

        return when (phase) {
            SquatPhase.IDLE -> handleIdle(safeTimeMs, aVertical, gyroMag, tiltDeg, floor)
            SquatPhase.DOWN_1 -> handleDown1(safeTimeMs, aVertical, gyroMag, tiltDeg, floor)
            SquatPhase.UP_2 -> handleUp2(safeTimeMs, aVertical, gyroMag, floor)
            SquatPhase.DOWN_3 -> handleDown3(safeTimeMs, aVertical, gyroMag, floor)
        }
    }

    private fun handleIdle(
        tMs: Long,
        aVertical: Float,
        gyroMag: Float,
        tiltDeg: Float,
        floor: Float,
    ): SquatEvent? {
        if (aVertical <= -floor) {
            phase = SquatPhase.DOWN_1
            weakStartMs = tMs
            weakLastActiveMs = tMs
            weakStartTiltDeg = tiltDeg
            maxCycleGyroMag = gyroMag
            peak1 = -aVertical
            peak2 = 0f
            peak3 = 0f
            if (-aVertical >= threshold) {
                strongStartMs = tMs
                strongStartTiltDeg = tiltDeg
                phase1Strong = true
            }
        }
        return null
    }

    private fun handleDown1(
        tMs: Long,
        aVertical: Float,
        gyroMag: Float,
        tiltDeg: Float,
        floor: Float,
    ): SquatEvent? {
        maxCycleGyroMag = maxOf(maxCycleGyroMag, gyroMag)
        if (aVertical <= -floor) {
            val mag = -aVertical
            if (mag >= threshold && !phase1Strong) {
                strongStartMs = tMs
                strongStartTiltDeg = tiltDeg
                phase1Strong = true
                if ((tMs - weakStartMs) > STALE_PRE_THRESHOLD_GAP_MS) {
                    // Restart cycle clock from first |aVertical| >= T if preceded by quiet bump.
                    weakStartMs = tMs
                    weakStartTiltDeg = tiltDeg
                    maxCycleGyroMag = gyroMag
                }
            }
            weakLastActiveMs = tMs
            peak1 = maxOf(peak1, mag)
        } else if (aVertical >= floor) {
            phase = SquatPhase.UP_2
            peak2 = aVertical
            phase2Strong = aVertical >= threshold
        } else if (!phase1Strong && (tMs - weakLastActiveMs) > WEAK_IDLE_ABANDON_MS) {
            resetCycleStateOnly()
        }
        return null
    }

    private fun handleUp2(
        tMs: Long,
        aVertical: Float,
        gyroMag: Float,
        floor: Float,
    ): SquatEvent? {
        maxCycleGyroMag = maxOf(maxCycleGyroMag, gyroMag)
        if (aVertical >= floor) {
            peak2 = maxOf(peak2, aVertical)
            if (aVertical >= threshold) {
                phase2Strong = true
            }
        } else if (aVertical <= -floor) {
            phase = SquatPhase.DOWN_3
            val mag = -aVertical
            peak3 = mag
            if (mag >= threshold) {
                phase3Strong = true
                inStrongPhase3 = true
            }
        }
        return null
    }

    private fun handleDown3(
        tMs: Long,
        aVertical: Float,
        gyroMag: Float,
        floor: Float,
    ): SquatEvent? {
        maxCycleGyroMag = maxOf(maxCycleGyroMag, gyroMag)
        if (aVertical < 0f) {
            val mag = -aVertical
            peak3 = maxOf(peak3, mag)
            if (mag >= threshold) {
                phase3Strong = true
                inStrongPhase3 = true
                return null
            }
        }

        // End condition for strong Phase 3: the moment |aVertical| < threshold.
        if (inStrongPhase3 && abs(aVertical) < threshold) {
            val result = finalizeCycle(tMs)
            if (aVertical <= -floor) {
                settlingNegativeTail = true
            }
            return result
        }

        // End condition for sub-threshold Phase 3: return near neutral or turn positive.
        if (!inStrongPhase3 && aVertical > -floor) {
            return finalizeCycle(tMs)
        }

        return null
    }

    private fun finalizeCycle(endMs: Long): SquatEvent {
        val allStrong = phase1Strong && phase2Strong && phase3Strong
        val startMs = if (allStrong) strongStartMs ?: weakStartMs else weakStartMs
        val startTilt = if (allStrong) strongStartTiltDeg ?: weakStartTiltDeg else weakStartTiltDeg
        val durationMs = (endMs - startMs).coerceAtLeast(0L)
        val minPeak = minOf(peak1, peak2, peak3)
        val tilted = startTilt > maxTiltDeg.toFloat()
        val shaking = maxCycleGyroMag > maxGyroMag

        resetCycleStateOnly()

        val rejectReason = when {
            tilted -> SquatRejectReason.TILTED
            shaking -> SquatRejectReason.SHAKING
            !allStrong || minPeak < threshold -> SquatRejectReason.WEAK
            durationMs < minCycleMs -> SquatRejectReason.TOO_FAST
            durationMs > maxCycleMs -> SquatRejectReason.TOO_SLOW
            else -> null
        }

        return if (rejectReason != null) {
            lastRejectReason = rejectReason
            SquatEvent.RepRejected(reason = rejectReason, durationMs = durationMs)
        } else {
            SquatEvent.RepCounted(minExcursionPeak = minPeak, durationMs = durationMs)
        }
    }

    private fun resetCycleStateOnly() {
        phase = SquatPhase.IDLE
        clearCycle()
    }

    private fun clearCycle() {
        weakStartMs = 0L
        strongStartMs = null
        weakLastActiveMs = 0L
        weakStartTiltDeg = 0f
        strongStartTiltDeg = null
        maxCycleGyroMag = 0f
        peak1 = 0f
        peak2 = 0f
        peak3 = 0f
        phase1Strong = false
        phase2Strong = false
        phase3Strong = false
        inStrongPhase3 = false
    }

    private fun weakFloor(): Float =
        (threshold * WEAK_FLOOR_RATIO).coerceIn(MIN_WEAK_FLOOR, MAX_WEAK_FLOOR)

    companion object {
        const val MIN_THRESHOLD = 0.2f
        const val CALIBRATED_MIN_THRESHOLD = 0.8f
        const val CALIBRATED_MAX_THRESHOLD = 3.0f
        const val CALIBRATION_PEAK_FACTOR = 0.6f

        private const val WEAK_FLOOR_RATIO = 0.4f
        private const val MIN_WEAK_FLOOR = 0.35f
        private const val MAX_WEAK_FLOOR = 0.55f
        private const val WEAK_IDLE_ABANDON_MS = 1_500L
        private const val STALE_PRE_THRESHOLD_GAP_MS = 500L
        private const val STALE_TIMEOUT_GRACE_MS = 2_000L
    }
}

fun calibratedSquatThreshold(smallestExcursionPeak: Float): Float =
    (smallestExcursionPeak * SquatDetector.CALIBRATION_PEAK_FACTOR)
        .coerceIn(SquatDetector.CALIBRATED_MIN_THRESHOLD, SquatDetector.CALIBRATED_MAX_THRESHOLD)
