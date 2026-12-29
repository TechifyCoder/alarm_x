package com.riseup.alarm.diag

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

const val DEV_CONFIG_DATASTORE_NAME = "riseup_dev_config"

val Context.riseupDevConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DEV_CONFIG_DATASTORE_NAME,
)

class DevConfigStore(
    private val dataStore: DataStore<Preferences>,
) {
    val config: Flow<DevConfig> = dataStore.data.map(::fromPreferences)

    suspend fun current(): DevConfig = config.first()

    suspend fun setConfig(value: DevConfig) {
        val safe = value.clamped()
        dataStore.edit { prefs ->
            writeToPreferences(prefs, safe)
        }
    }

    suspend fun update(transform: (DevConfig) -> DevConfig) {
        dataStore.edit { prefs ->
            val current = fromPreferences(prefs)
            val next = transform(current).clamped()
            writeToPreferences(prefs, next)
        }
    }

    suspend fun resetToDefaults() {
        setConfig(DevConfig())
    }

    private fun fromPreferences(prefs: Preferences): DevConfig = DevConfig(
        stepMinIntervalMs = prefs[KEY_STEP_MIN_INTERVAL_MS] ?: DevConfig.DEFAULT_STEP_MIN_INTERVAL_MS,
        stepMaxIntervalMs = prefs[KEY_STEP_MAX_INTERVAL_MS] ?: DevConfig.DEFAULT_STEP_MAX_INTERVAL_MS,
        stepGyroMax = prefs[KEY_STEP_GYRO_MAX] ?: DevConfig.DEFAULT_STEP_GYRO_MAX,
        stepAccelMin = prefs[KEY_STEP_ACCEL_MIN] ?: DevConfig.DEFAULT_STEP_ACCEL_MIN,
        spotMinCadenceSpm = prefs[KEY_SPOT_MIN_CADENCE_SPM] ?: DevConfig.DEFAULT_SPOT_MIN_CADENCE_SPM,
        spotWindowMs = prefs[KEY_SPOT_WINDOW_MS] ?: DevConfig.DEFAULT_SPOT_WINDOW_MS,
        squatMinCycleMs = prefs[KEY_SQUAT_MIN_CYCLE_MS] ?: DevConfig.DEFAULT_SQUAT_MIN_CYCLE_MS,
        squatMaxCycleMs = prefs[KEY_SQUAT_MAX_CYCLE_MS] ?: DevConfig.DEFAULT_SQUAT_MAX_CYCLE_MS,
        squatMinPeak = prefs[KEY_SQUAT_MIN_PEAK] ?: DevConfig.DEFAULT_SQUAT_MIN_PEAK,
        squatGyroMax = prefs[KEY_SQUAT_GYRO_MAX] ?: DevConfig.DEFAULT_SQUAT_GYRO_MAX,
        squatTiltMaxDeg = prefs[KEY_SQUAT_TILT_MAX_DEG] ?: DevConfig.DEFAULT_SQUAT_TILT_MAX_DEG,
        strideFactor = prefs[KEY_STRIDE_FACTOR] ?: DevConfig.DEFAULT_STRIDE_FACTOR,
        headingSmoothSteps = prefs[KEY_HEADING_SMOOTH_STEPS] ?: DevConfig.DEFAULT_HEADING_SMOOTH_STEPS,
        photoHammingMax = prefs[KEY_PHOTO_HAMMING_MAX] ?: DevConfig.DEFAULT_PHOTO_HAMMING_MAX,
        photoCorrMin = prefs[KEY_PHOTO_CORR_MIN] ?: DevConfig.DEFAULT_PHOTO_CORR_MIN,
    ).clamped()

    private fun writeToPreferences(prefs: MutablePreferences, value: DevConfig) {
        prefs[KEY_STEP_MIN_INTERVAL_MS] = value.stepMinIntervalMs
        prefs[KEY_STEP_MAX_INTERVAL_MS] = value.stepMaxIntervalMs
        prefs[KEY_STEP_GYRO_MAX] = value.stepGyroMax
        prefs[KEY_STEP_ACCEL_MIN] = value.stepAccelMin
        prefs[KEY_SPOT_MIN_CADENCE_SPM] = value.spotMinCadenceSpm
        prefs[KEY_SPOT_WINDOW_MS] = value.spotWindowMs
        prefs[KEY_SQUAT_MIN_CYCLE_MS] = value.squatMinCycleMs
        prefs[KEY_SQUAT_MAX_CYCLE_MS] = value.squatMaxCycleMs
        prefs[KEY_SQUAT_MIN_PEAK] = value.squatMinPeak
        prefs[KEY_SQUAT_GYRO_MAX] = value.squatGyroMax
        prefs[KEY_SQUAT_TILT_MAX_DEG] = value.squatTiltMaxDeg
        prefs[KEY_STRIDE_FACTOR] = value.strideFactor
        prefs[KEY_HEADING_SMOOTH_STEPS] = value.headingSmoothSteps
        prefs[KEY_PHOTO_HAMMING_MAX] = value.photoHammingMax
        prefs[KEY_PHOTO_CORR_MIN] = value.photoCorrMin
    }

    companion object {
        private val KEY_STEP_MIN_INTERVAL_MS = intPreferencesKey("STEP_MIN_INTERVAL_MS")
        private val KEY_STEP_MAX_INTERVAL_MS = intPreferencesKey("STEP_MAX_INTERVAL_MS")
        private val KEY_STEP_GYRO_MAX = floatPreferencesKey("STEP_GYRO_MAX")
        private val KEY_STEP_ACCEL_MIN = floatPreferencesKey("STEP_ACCEL_MIN")
        private val KEY_SPOT_MIN_CADENCE_SPM = intPreferencesKey("SPOT_MIN_CADENCE_SPM")
        private val KEY_SPOT_WINDOW_MS = intPreferencesKey("SPOT_WINDOW_MS")
        private val KEY_SQUAT_MIN_CYCLE_MS = intPreferencesKey("SQUAT_MIN_CYCLE_MS")
        private val KEY_SQUAT_MAX_CYCLE_MS = intPreferencesKey("SQUAT_MAX_CYCLE_MS")
        private val KEY_SQUAT_MIN_PEAK = floatPreferencesKey("SQUAT_MIN_PEAK")
        private val KEY_SQUAT_GYRO_MAX = floatPreferencesKey("SQUAT_GYRO_MAX")
        private val KEY_SQUAT_TILT_MAX_DEG = intPreferencesKey("SQUAT_TILT_MAX_DEG")
        private val KEY_STRIDE_FACTOR = floatPreferencesKey("STRIDE_FACTOR")
        private val KEY_HEADING_SMOOTH_STEPS = intPreferencesKey("HEADING_SMOOTH_STEPS")
        private val KEY_PHOTO_HAMMING_MAX = intPreferencesKey("PHOTO_HAMMING_MAX")
        private val KEY_PHOTO_CORR_MIN = floatPreferencesKey("PHOTO_CORR_MIN")
    }
}
