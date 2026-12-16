package com.riseup.alarm.engine

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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
        }
    }

    companion object {
        private val KEY_SCREEN_OFF_LIMIT_MIN = intPreferencesKey("screen_off_limit_min")
        private val KEY_MONITOR_OVERRIDE_MIN = intPreferencesKey("monitor_override_min")
        private val KEY_OFF_SINCE_MS = longPreferencesKey("off_since_ms")
        private val KEY_MONITOR_STARTED_AT_MS = longPreferencesKey("monitor_started_at_ms")
        private val KEY_SAVED_MONITOR_ENDS_AT_MS = longPreferencesKey("saved_monitor_ends_at_ms")
    }
}
