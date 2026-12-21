package com.riseup.alarm.data

import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

class AlarmRepository(
    private val alarmDao: AlarmDao,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
    private val isLockBypassed: () -> Boolean = { PreRingLockDebugOverride.ignoreLock },
) {
    fun observeAll(): Flow<List<Alarm>> = alarmDao.observeAll()

    suspend fun getById(id: Long): Alarm? = alarmDao.getById(id)

    suspend fun insert(alarm: Alarm): Long = alarmDao.insert(alarm)

    suspend fun update(alarm: Alarm): Result<Unit> {
        val lockFailure = checkLockForAlarmId(alarm.id)
        if (lockFailure != null) return lockFailure
        alarmDao.update(alarm)
        return Result.success(Unit)
    }

    suspend fun deleteById(id: Long): Result<Unit> {
        val lockFailure = checkLockForAlarmId(id)
        if (lockFailure != null) return lockFailure
        alarmDao.deleteById(id)
        return Result.success(Unit)
    }

    suspend fun setEnabled(id: Long, enabled: Boolean): Result<Unit> {
        val lockFailure = checkLockForAlarmId(id)
        if (lockFailure != null) return lockFailure
        alarmDao.setEnabled(id, enabled)
        return Result.success(Unit)
    }

    /**
     * System-internal mutation paths (e.g., disabling a one-time alarm after firing)
     * bypass pre-ring lock enforcement.
     */
    suspend fun updateSystem(alarm: Alarm) {
        alarmDao.update(alarm)
    }

    suspend fun deleteByIdSystem(id: Long) {
        alarmDao.deleteById(id)
    }

    suspend fun setEnabledSystem(id: Long, enabled: Boolean) {
        alarmDao.setEnabled(id, enabled)
    }

    private suspend fun checkLockForAlarmId(id: Long): Result<Unit>? {
        if (isLockBypassed()) return null
        val existing = alarmDao.getById(id) ?: return null
        val until = lockedUntil(existing, clockMillis(), zoneIdProvider()) ?: return null
        return Result.failure(AlarmLockedException(triggerMillis = until))
    }
}
