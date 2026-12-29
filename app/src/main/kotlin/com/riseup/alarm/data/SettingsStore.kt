package com.riseup.alarm.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.riseup.alarm.AppConfig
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
    val emergencyPassesPerMonth: Int = SettingsStore.DEFAULT_EMERGENCY_PASSES_PER_MONTH,
    val emergencyUsedThisMonth: Int = 0,
    val emergencyMonthKey: String = "",
    val reduceMotion: Boolean = false,
    val timelapseIntervalSec: Int = SettingsStore.DEFAULT_TIMELAPSE_INTERVAL_SEC,
    val timelapseFrameSize: Int = SettingsStore.DEFAULT_TIMELAPSE_FRAME_SIZE,
    val keepOriginalFrames: Boolean = false,
    val tlStartWindowSec: Int = SettingsStore.DEFAULT_TL_START_WINDOW_SEC,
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
            emergencyPassesPerMonth = (prefs[KEY_EMERGENCY_PASSES_PER_MONTH]
                ?: DEFAULT_EMERGENCY_PASSES_PER_MONTH)
                .coerceIn(MIN_EMERGENCY_PASSES, MAX_EMERGENCY_PASSES),
            emergencyUsedThisMonth = (prefs[KEY_EMERGENCY_USED_THIS_MONTH] ?: 0).coerceAtLeast(0),
            emergencyMonthKey = prefs[KEY_EMERGENCY_MONTH_KEY].orEmpty(),
            reduceMotion = prefs[KEY_REDUCE_MOTION] ?: false,
            timelapseIntervalSec = (prefs[KEY_TIMELAPSE_INTERVAL_SEC] ?: DEFAULT_TIMELAPSE_INTERVAL_SEC)
                .coerceIn(MIN_TIMELAPSE_INTERVAL_SEC, MAX_TIMELAPSE_INTERVAL_SEC),
            timelapseFrameSize = normalizeTimelapseFrameSize(
                prefs[KEY_TIMELAPSE_FRAME_SIZE] ?: DEFAULT_TIMELAPSE_FRAME_SIZE,
            ),
            keepOriginalFrames = prefs[KEY_KEEP_ORIGINAL_FRAMES] ?: false,
            tlStartWindowSec = (prefs[KEY_TL_START_WINDOW_SEC] ?: DEFAULT_TL_START_WINDOW_SEC)
                .coerceIn(MIN_TL_START_WINDOW_SEC, MAX_TL_START_WINDOW_SEC),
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

    suspend fun setEmergencyPassesPerMonth(passes: Int) {
        val clamped = passes.coerceIn(MIN_EMERGENCY_PASSES, MAX_EMERGENCY_PASSES)
        dataStore.edit { prefs ->
            prefs[KEY_EMERGENCY_PASSES_PER_MONTH] = clamped
        }
    }

    suspend fun setReduceMotion(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_REDUCE_MOTION] = enabled
        }
    }

    suspend fun setTimelapseIntervalSec(seconds: Int) {
        val clamped = seconds.coerceIn(MIN_TIMELAPSE_INTERVAL_SEC, MAX_TIMELAPSE_INTERVAL_SEC)
        dataStore.edit { prefs ->
            prefs[KEY_TIMELAPSE_INTERVAL_SEC] = clamped
        }
    }

    suspend fun setTimelapseFrameSize(longSide: Int) {
        val normalized = normalizeTimelapseFrameSize(longSide)
        dataStore.edit { prefs ->
            prefs[KEY_TIMELAPSE_FRAME_SIZE] = normalized
        }
    }

    suspend fun setKeepOriginalFrames(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_KEEP_ORIGINAL_FRAMES] = enabled
        }
    }

    suspend fun setTlStartWindowSec(seconds: Int) {
        val clamped = seconds.coerceIn(MIN_TL_START_WINDOW_SEC, MAX_TL_START_WINDOW_SEC)
        dataStore.edit { prefs ->
            prefs[KEY_TL_START_WINDOW_SEC] = clamped
        }
    }

    suspend fun syncEmergencyMonth(currentMonthKey: String): UserSettings {
        var latest = UserSettings()
        dataStore.edit { prefs ->
            val storedMonth = prefs[KEY_EMERGENCY_MONTH_KEY].orEmpty()
            val used = if (storedMonth == currentMonthKey) {
                (prefs[KEY_EMERGENCY_USED_THIS_MONTH] ?: 0).coerceAtLeast(0)
            } else {
                0
            }
            if (storedMonth != currentMonthKey) {
                prefs[KEY_EMERGENCY_MONTH_KEY] = currentMonthKey
                prefs[KEY_EMERGENCY_USED_THIS_MONTH] = 0
            }
            latest = UserSettings(
                onboardingDone = prefs[KEY_ONBOARDING_DONE] ?: false,
                amoledBlack = prefs[KEY_AMOLED_BLACK] ?: false,
                heightCm = (prefs[KEY_HEIGHT_CM] ?: DEFAULT_HEIGHT_CM)
                    .coerceIn(MIN_HEIGHT_CM, MAX_HEIGHT_CM),
                shieldDuringAlarms = prefs[KEY_SHIELD_DURING_ALARMS] ?: true,
                emergencyPassesPerMonth = (prefs[KEY_EMERGENCY_PASSES_PER_MONTH]
                    ?: DEFAULT_EMERGENCY_PASSES_PER_MONTH)
                    .coerceIn(MIN_EMERGENCY_PASSES, MAX_EMERGENCY_PASSES),
                emergencyUsedThisMonth = used,
                emergencyMonthKey = currentMonthKey,
                reduceMotion = prefs[KEY_REDUCE_MOTION] ?: false,
                timelapseIntervalSec = (prefs[KEY_TIMELAPSE_INTERVAL_SEC] ?: DEFAULT_TIMELAPSE_INTERVAL_SEC)
                    .coerceIn(MIN_TIMELAPSE_INTERVAL_SEC, MAX_TIMELAPSE_INTERVAL_SEC),
                timelapseFrameSize = normalizeTimelapseFrameSize(
                    prefs[KEY_TIMELAPSE_FRAME_SIZE] ?: DEFAULT_TIMELAPSE_FRAME_SIZE,
                ),
                keepOriginalFrames = prefs[KEY_KEEP_ORIGINAL_FRAMES] ?: false,
                tlStartWindowSec = (prefs[KEY_TL_START_WINDOW_SEC] ?: DEFAULT_TL_START_WINDOW_SEC)
                    .coerceIn(MIN_TL_START_WINDOW_SEC, MAX_TL_START_WINDOW_SEC),
            )
        }
        return latest
    }

    suspend fun consumeEmergencyPass(currentMonthKey: String): Boolean {
        var usedPass = false
        dataStore.edit { prefs ->
            val perMonth = (prefs[KEY_EMERGENCY_PASSES_PER_MONTH]
                ?: DEFAULT_EMERGENCY_PASSES_PER_MONTH)
                .coerceIn(MIN_EMERGENCY_PASSES, MAX_EMERGENCY_PASSES)
            val storedMonth = prefs[KEY_EMERGENCY_MONTH_KEY].orEmpty()
            val currentUsed = if (storedMonth == currentMonthKey) {
                (prefs[KEY_EMERGENCY_USED_THIS_MONTH] ?: 0).coerceAtLeast(0)
            } else {
                0
            }
            prefs[KEY_EMERGENCY_MONTH_KEY] = currentMonthKey
            if ((perMonth - currentUsed) > 0) {
                prefs[KEY_EMERGENCY_USED_THIS_MONTH] = currentUsed + 1
                usedPass = true
            } else {
                prefs[KEY_EMERGENCY_USED_THIS_MONTH] = currentUsed
                usedPass = false
            }
        }
        return usedPass
    }

    companion object {
        const val DEFAULT_HEIGHT_CM = 170
        const val MIN_HEIGHT_CM = 120
        const val MAX_HEIGHT_CM = 220

        const val DEFAULT_EMERGENCY_PASSES_PER_MONTH = 2
        const val MIN_EMERGENCY_PASSES = 0
        const val MAX_EMERGENCY_PASSES = 5

        const val DEFAULT_TIMELAPSE_INTERVAL_SEC = 2
        const val MIN_TIMELAPSE_INTERVAL_SEC = 2
        const val MAX_TIMELAPSE_INTERVAL_SEC = 5
        const val FRAME_SIZE_640 = 640
        const val FRAME_SIZE_960 = 960
        const val DEFAULT_TIMELAPSE_FRAME_SIZE = FRAME_SIZE_960

        const val MIN_TL_START_WINDOW_SEC = 60
        const val MAX_TL_START_WINDOW_SEC = 300
        const val DEFAULT_TL_START_WINDOW_SEC = AppConfig.TL_START_WINDOW_SEC

        fun normalizeTimelapseFrameSize(value: Int): Int =
            if (value == FRAME_SIZE_640) FRAME_SIZE_640 else FRAME_SIZE_960

        private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        private val KEY_AMOLED_BLACK = booleanPreferencesKey("amoled_black")
        private val KEY_HEIGHT_CM = intPreferencesKey("height_cm")
        private val KEY_SHIELD_DURING_ALARMS = booleanPreferencesKey("shield_during_alarms")
        private val KEY_EMERGENCY_PASSES_PER_MONTH = intPreferencesKey("emergency_passes_per_month")
        private val KEY_EMERGENCY_USED_THIS_MONTH = intPreferencesKey("emergency_used_this_month")
        private val KEY_EMERGENCY_MONTH_KEY = stringPreferencesKey("emergency_month_key")
        private val KEY_REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
        private val KEY_TIMELAPSE_INTERVAL_SEC = intPreferencesKey("timelapse_interval_sec")
        private val KEY_TIMELAPSE_FRAME_SIZE = intPreferencesKey("timelapse_frame_size")
        private val KEY_KEEP_ORIGINAL_FRAMES = booleanPreferencesKey("keep_original_frames")
        private val KEY_TL_START_WINDOW_SEC = intPreferencesKey("tl_start_window_sec")
    }
}
