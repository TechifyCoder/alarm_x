package com.riseup.alarm.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

const val SETTINGS_DATASTORE_NAME = "riseup_settings"

val Context.riseupSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SETTINGS_DATASTORE_NAME,
)

data class UserSettings(
    val onboardingDone: Boolean = false,
    val amoledBlack: Boolean = false,
    val heightCm: Int = SettingsStore.DEFAULT_HEIGHT_CM,
    val shieldDuringAlarms: Boolean = true,
)

class SettingsStore(
    private val dataStore: DataStore<Preferences>,
) {
    val settings: Flow<UserSettings> = dataStore.data.map { prefs ->
        UserSettings(
            onboardingDone = prefs[KEY_ONBOARDING_DONE] ?: false,
            amoledBlack = prefs[KEY_AMOLED_BLACK] ?: false,
            heightCm = (prefs[KEY_HEIGHT_CM] ?: DEFAULT_HEIGHT_CM)
                .coerceIn(MIN_HEIGHT_CM, MAX_HEIGHT_CM),
            shieldDuringAlarms = prefs[KEY_SHIELD_DURING_ALARMS] ?: true,
        )
    }

    suspend fun setOnboardingDone(done: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ONBOARDING_DONE] = done
        }
    }

    suspend fun setAmoledBlack(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AMOLED_BLACK] = enabled
        }
    }

    suspend fun setHeightCm(heightCm: Int) {
        val clamped = heightCm.coerceIn(MIN_HEIGHT_CM, MAX_HEIGHT_CM)
        dataStore.edit { prefs ->
            prefs[KEY_HEIGHT_CM] = clamped
        }
    }

    suspend fun setShieldDuringAlarms(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SHIELD_DURING_ALARMS] = enabled
        }
    }

    companion object {
        const val DEFAULT_HEIGHT_CM = 170
        const val MIN_HEIGHT_CM = 120
        const val MAX_HEIGHT_CM = 220

        private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        private val KEY_AMOLED_BLACK = booleanPreferencesKey("amoled_black")
        private val KEY_HEIGHT_CM = intPreferencesKey("height_cm")
        private val KEY_SHIELD_DURING_ALARMS = booleanPreferencesKey("shield_during_alarms")
    }
}
