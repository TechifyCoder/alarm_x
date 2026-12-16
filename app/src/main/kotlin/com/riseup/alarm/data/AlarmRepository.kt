package com.riseup.alarm.data

import kotlinx.coroutines.flow.Flow

class AlarmRepository(
    private val alarmDao: AlarmDao,
) {
    fun observeAll(): Flow<List<Alarm>> = alarmDao.observeAll()

    suspend fun getById(id: Long): Alarm? = alarmDao.getById(id)

    suspend fun insert(alarm: Alarm): Long = alarmDao.insert(alarm)

    suspend fun update(alarm: Alarm) {
        alarmDao.update(alarm)
    }

    suspend fun deleteById(id: Long) {
        alarmDao.deleteById(id)
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) {
        alarmDao.setEnabled(id, enabled)
    }
}
