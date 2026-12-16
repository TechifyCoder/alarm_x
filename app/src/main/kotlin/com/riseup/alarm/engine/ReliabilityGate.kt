package com.riseup.alarm.engine

interface ReliabilityGate {
    fun canSave(): Boolean
}

class AlwaysAllowReliabilityGate : ReliabilityGate {
    override fun canSave(): Boolean = true
}
