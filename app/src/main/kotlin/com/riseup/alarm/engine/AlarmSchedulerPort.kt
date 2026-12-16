package com.riseup.alarm.engine

interface AlarmSchedulerPort {
    fun scheduleAll()
    fun schedule(alarmId: Long)
    fun cancel(alarmId: Long)
}
