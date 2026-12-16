package com.riseup.alarm.engine

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.riseup.alarm.AppConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

const val MONITOR_DATASTORE_NAME = "riseup_monitor"

val Context.riseupMonitorDataStore: DataStore<Preferences> by preferencesDataStore(
    name = MONITOR_DATASTORE_NAME,
)

data class MonitorPrefs(
    val screenOffLimitMin: Int = SCREEN_OFF_LIMIT_DEFAULT_MIN,
    val monitorOverrideMin: Int = 0,
    val offSinceMillis: Long = 0L,
    val monitorStartedAtMillis: Long = 0L,
    val savedMonitorEndsAtMillis: Long = 0L,
    val inactivityLimitMin: Int = INACTIVITY_LIMIT_DEFAULT_MIN,
    val studySessionLengthMin: Int = AppConfig.MONITOR_DEFAULT_MINUTES,
    val lastInactivityScheduleAtMillis: Long = 0L,
    val pendingCheckStartedAtMillis: Long = 0L,
    val pendingCheckTarget: Int = 0,
)

class MonitorStateStore(
    private val dataStore: DataStore<Preferences>,
) {
    val prefs: Flow<MonitorPrefs> = dataStore.data.map { p ->
        MonitorPrefs(
            screenOffLimitMin = clampScreenOffLimitMin(p[KEY_SCREEN_OFF_LIMIT_MIN] ?: SCREEN_OFF_LIMIT_DEFAULT_MIN),
            monitorOverrideMin = clampMonitorOverrideMin(p[KEY_MONITOR_OVERRIDE_MIN] ?: 0),
            offSinceMillis = (p[KEY_OFF_SINCE_MS] ?: 0L).coerceAtLeast(0L),
            monitorStartedAtMillis = (p[KEY_MONITOR_STARTED_AT_MS] ?: 0L).coerceAtLeast(0L),
            savedMonitorEndsAtMillis = (p[KEY_SAVED_MONITOR_ENDS_AT_MS] ?: 0L).coerceAtLeast(0L),
            inactivityLimitMin = clampInactivityLimitMin(p[KEY_INACTIVITY_LIMIT_MIN] ?: INACTIVITY_LIMIT_DEFAULT_MIN),
            studySessionLengthMin = normalizeStudySessionLengthMin(
                p[KEY_STUDY_SESSION_LENGTH_MIN] ?: AppConfig.MONITOR_DEFAULT_MINUTES,
            ),
            lastInactivityScheduleAtMillis = (p[KEY_LAST_INACTIVITY_SCHEDULE_MS] ?: 0L).coerceAtLeast(0L),
            pendingCheckStartedAtMillis = (p[KEY_PENDING_CHECK_STARTED_MS] ?: 0L).coerceAtLeast(0L),
            pendingCheckTarget = p[KEY_PENDING_CHECK_TARGET] ?: 0,
        )
    }

    suspend fun current(): MonitorPrefs = prefs.first()

    suspend fun setScreenOffLimitMin(minutes: Int) {
        val safe = clampScreenOffLimitMin(minutes)
        dataStore.edit { p ->
            p[KEY_SCREEN_OFF_LIMIT_MIN] = safe
        }
    }

    suspend fun setMonitorOverrideMin(minutes: Int) {
        val safe = clampMonitorOverrideMin(minutes)
        dataStore.edit { p ->
            p[KEY_MONITOR_OVERRIDE_MIN] = safe
        }
    }

    suspend fun setInactivityLimitMin(minutes: Int) {
        val safe = clampInactivityLimitMin(minutes)
        dataStore.edit { p ->
            p[KEY_INACTIVITY_LIMIT_MIN] = safe
        }
    }

    suspend fun setStudySessionLengthMin(minutes: Int) {
        val safe = normalizeStudySessionLengthMin(minutes)
        dataStore.edit { p ->
            p[KEY_STUDY_SESSION_LENGTH_MIN] = safe
        }
    }

    suspend fun setLastInactivityScheduleAtMillis(millis: Long) {
        dataStore.edit { p ->
            p[KEY_LAST_INACTIVITY_SCHEDULE_MS] = millis.coerceAtLeast(0L)
        }
    }

    suspend fun setPendingCheck(startedAtMillis: Long, targetNumber: Int) {
        dataStore.edit { p ->
            p[KEY_PENDING_CHECK_STARTED_MS] = startedAtMillis.coerceAtLeast(0L)
            p[KEY_PENDING_CHECK_TARGET] = targetNumber
        }
    }

    suspend fun clearPendingCheck() {
        dataStore.edit { p ->
            p[KEY_PENDING_CHECK_STARTED_MS] = 0L
            p[KEY_PENDING_CHECK_TARGET] = 0
        }
    }

    suspend fun setOffSinceMillis(offSinceMillis: Long) {
        dataStore.edit { p ->
            p[KEY_OFF_SINCE_MS] = offSinceMillis.coerceAtLeast(0L)
        }
    }

    suspend fun saveMonitorWindow(startedAtMillis: Long, endsAtMillis: Long) {
        dataStore.edit { p ->
            p[KEY_MONITOR_STARTED_AT_MS] = startedAtMillis.coerceAtLeast(0L)
            p[KEY_SAVED_MONITOR_ENDS_AT_MS] = endsAtMillis.coerceAtLeast(0L)
        }
    }

    suspend fun saveMonitorEndsAt(endsAtMillis: Long) {
        if (endsAtMillis <= 0L) return
        dataStore.edit { p ->
            p[KEY_SAVED_MONITOR_ENDS_AT_MS] = endsAtMillis
        }
    }

    suspend fun clearActiveMonitorState() {
        dataStore.edit { p ->
            p[KEY_OFF_SINCE_MS] = 0L
            p[KEY_MONITOR_STARTED_AT_MS] = 0L
            p[KEY_SAVED_MONITOR_ENDS_AT_MS] = 0L
            p[KEY_LAST_INACTIVITY_SCHEDULE_MS] = 0L
            p[KEY_PENDING_CHECK_STARTED_MS] = 0L
            p[KEY_PENDING_CHECK_TARGET] = 0
        }
    }

    companion object {
        private val KEY_SCREEN_OFF_LIMIT_MIN = intPreferencesKey("screen_off_limit_min")
        private val KEY_MONITOR_OVERRIDE_MIN = intPreferencesKey("monitor_override_min")
        private val KEY_OFF_SINCE_MS = longPreferencesKey("off_since_ms")
        private val KEY_MONITOR_STARTED_AT_MS = longPreferencesKey("monitor_started_at_ms")
        private val KEY_SAVED_MONITOR_ENDS_AT_MS = longPreferencesKey("saved_monitor_ends_at_ms")
        private val KEY_INACTIVITY_LIMIT_MIN = intPreferencesKey("inactivity_limit_min")
        private val KEY_STUDY_SESSION_LENGTH_MIN = intPreferencesKey("study_session_length_min")
        private val KEY_LAST_INACTIVITY_SCHEDULE_MS = longPreferencesKey("last_inactivity_schedule_ms")
        private val KEY_PENDING_CHECK_STARTED_MS = longPreferencesKey("pending_check_started_ms")
        private val KEY_PENDING_CHECK_TARGET = intPreferencesKey("pending_check_target")
    }
}
