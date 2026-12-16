package com.riseup.alarm.engine

import com.riseup.alarm.reliability.ReliabilityChecker
import java.util.concurrent.atomic.AtomicBoolean

interface ReliabilityGate {
    fun canSave(): Boolean
    fun bypassOnce() {}
}

class AlwaysAllowReliabilityGate : ReliabilityGate {
    override fun canSave(): Boolean = true
}

class RealReliabilityGate(
    private val checker: ReliabilityChecker,
) : ReliabilityGate {
    private val bypassNext = AtomicBoolean(false)

    override fun canSave(): Boolean {
        if (bypassNext.getAndSet(false)) return true
        return !checker.hasCriticalMissingSync()
    }

    override fun bypassOnce() {
        bypassNext.set(true)
    }
}
