package com.riseup.alarm.reliability

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

const val RELIABILITY_DATASTORE_NAME = "riseup_reliability"

val Context.riseupReliabilityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = RELIABILITY_DATASTORE_NAME,
)

data class ReliabilityPrefs(
    val autostartConfirmed: Boolean = false,
    val dndConfirmed: Boolean = false,
    val bannerDismissedLocalDate: String? = null,
    val activityPermissionAsked: Boolean = false,
    val notificationPermissionAsked: Boolean = false,
    val lastSelfTestPassed: Boolean? = null,
    val lastSelfTestDeltaMs: Long? = null,
    val lastSelfTestRecordedAtMs: Long? = null,
)

class ReliabilityStore(
    private val dataStore: DataStore<Preferences>,
) {
    val prefs: Flow<ReliabilityPrefs> = dataStore.data.map { data ->
        ReliabilityPrefs(
            autostartConfirmed = data[KEY_AUTOSTART_CONFIRMED] ?: false,
            dndConfirmed = data[KEY_DND_CONFIRMED] ?: false,
            bannerDismissedLocalDate = data[KEY_BANNER_DISMISSED_DATE],
            activityPermissionAsked = data[KEY_ACTIVITY_ASKED] ?: false,
            notificationPermissionAsked = data[KEY_NOTIF_ASKED] ?: false,
            lastSelfTestPassed = data[KEY_SELF_TEST_PASSED],
            lastSelfTestDeltaMs = data[KEY_SELF_TEST_DELTA_MS],
            lastSelfTestRecordedAtMs = data[KEY_SELF_TEST_TIME_MS],
        )
    }

    suspend fun current(): ReliabilityPrefs = prefs.first()

    suspend fun setAutostartConfirmed(confirmed: Boolean) {
        dataStore.edit { it[KEY_AUTOSTART_CONFIRMED] = confirmed }
    }

    suspend fun setDndConfirmed(confirmed: Boolean) {
        dataStore.edit { it[KEY_DND_CONFIRMED] = confirmed }
    }

    suspend fun dismissBannerForDate(localDateYyyyMmDd: String) {
        dataStore.edit { it[KEY_BANNER_DISMISSED_DATE] = localDateYyyyMmDd }
    }

    suspend fun markActivityPermissionAsked() {
        dataStore.edit { it[KEY_ACTIVITY_ASKED] = true }
    }

    suspend fun markNotificationPermissionAsked() {
        dataStore.edit { it[KEY_NOTIF_ASKED] = true }
    }

    suspend fun recordSelfTestResult(
        passed: Boolean,
        deltaMs: Long,
        recordedAtMs: Long,
    ) {
        dataStore.edit { prefs ->
            prefs[KEY_SELF_TEST_PASSED] = passed
            prefs[KEY_SELF_TEST_DELTA_MS] = deltaMs
            prefs[KEY_SELF_TEST_TIME_MS] = recordedAtMs
        }
    }

    companion object {
        private val KEY_AUTOSTART_CONFIRMED = booleanPreferencesKey("autostart_confirmed")
        private val KEY_DND_CONFIRMED = booleanPreferencesKey("dnd_confirmed")
        private val KEY_BANNER_DISMISSED_DATE = stringPreferencesKey("banner_dismissed_date")
        private val KEY_ACTIVITY_ASKED = booleanPreferencesKey("activity_permission_asked")
        private val KEY_NOTIF_ASKED = booleanPreferencesKey("notification_permission_asked")
        private val KEY_SELF_TEST_PASSED = booleanPreferencesKey("self_test_passed")
        private val KEY_SELF_TEST_DELTA_MS = androidx.datastore.preferences.core.longPreferencesKey("self_test_delta_ms")
        private val KEY_SELF_TEST_TIME_MS = androidx.datastore.preferences.core.longPreferencesKey("self_test_time_ms")
    }
}

fun formatLocalDateYyyyMmDd(
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toString()
