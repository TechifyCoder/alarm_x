package com.riseup.alarm.engine

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val ALARM_META_DATASTORE_NAME = "riseup_alarm_meta"
const val DUPLICATE_FIRE_WINDOW_MS = 60_000L

val Context.riseupAlarmMetaDataStore: DataStore<Preferences> by preferencesDataStore(
    name = ALARM_META_DATASTORE_NAME,
)

class AlarmMetaStore(
    private val dataStore: DataStore<Preferences>,
) {
    private val mutex = Mutex()

    /**
     * Atomically checks whether [alarmId] fired within the last [DUPLICATE_FIRE_WINDOW_MS].
     * Returns true if allowed to fire (and records [nowMillis]); false if duplicate.
     */
    suspend fun checkAndMarkFired(alarmId: Long, nowMillis: Long): Boolean = mutex.withLock {
        val key = lastFiredKey(alarmId)
        var allowed = false
        dataStore.edit { prefs ->
            val previous = prefs[key]
            val isDuplicate = previous != null &&
                nowMillis >= previous &&
                (nowMillis - previous) < DUPLICATE_FIRE_WINDOW_MS
            if (!isDuplicate) {
                prefs[key] = nowMillis
                allowed = true
            }
        }
        allowed
    }

    suspend fun hasAskedNotificationPermission(): Boolean =
        dataStore.data.first()[KEY_NOTIF_ASKED] ?: false

    suspend fun markNotificationPermissionAsked() {
        dataStore.edit { prefs ->
            prefs[KEY_NOTIF_ASKED] = true
        }
    }

    suspend fun hasAskedQrCameraPermission(): Boolean =
        dataStore.data.first()[KEY_QR_CAMERA_ASKED] ?: false

    suspend fun markQrCameraPermissionAsked() {
        dataStore.edit { prefs ->
            prefs[KEY_QR_CAMERA_ASKED] = true
        }
    }

    companion object {
        private val KEY_NOTIF_ASKED = booleanPreferencesKey("notification_permission_asked")
        private val KEY_QR_CAMERA_ASKED = booleanPreferencesKey("qr_camera_permission_asked")
        private fun lastFiredKey(alarmId: Long) = longPreferencesKey("last_fired_$alarmId")
    }
}
