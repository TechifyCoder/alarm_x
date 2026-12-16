package com.riseup.alarm.engine

import android.util.Log

private const val SCHEDULER_LOG_TAG = "RiseupScheduler"
const val SCHEDULER_NOOP_MESSAGE = "scheduler noop"

class NoOpAlarmScheduler(
    private val logger: (String) -> Unit = ::defaultSchedulerLogger,
) : AlarmSchedulerPort {
    override fun scheduleAll() {
        logger(SCHEDULER_NOOP_MESSAGE)
    }

    override fun schedule(alarmId: Long) {
        logger(SCHEDULER_NOOP_MESSAGE)
    }

    override fun cancel(alarmId: Long) {
        logger(SCHEDULER_NOOP_MESSAGE)
    }
}

private fun defaultSchedulerLogger(message: String) {
    try {
        Log.i(SCHEDULER_LOG_TAG, message)
    } catch (_: Throwable) {
        println("$SCHEDULER_LOG_TAG: $message")
    }
}
