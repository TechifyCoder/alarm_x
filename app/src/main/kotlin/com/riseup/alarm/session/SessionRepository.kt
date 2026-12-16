package com.riseup.alarm.session

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.riseup.alarm.diag.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

const val SESSION_DATASTORE_NAME = "riseup_session"
const val ERROR_SESSION_DECODE = "E_SESSION_DECODE"
private const val SESSION_LOG_TAG = "Session"

val Context.riseupSessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SESSION_DATASTORE_NAME,
)

private val sessionJsonCodec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeSession(session: AlarmSession): String =
    sessionJsonCodec.encodeToString(session)

fun decodeSession(
    rawJson: String?,
    onDecodeError: (String) -> Unit = { code -> AppLog.log("E", SESSION_LOG_TAG, code) },
): AlarmSession {
    if (rawJson == null) return AlarmSession(state = SessionState.IDLE)
    if (rawJson.isBlank()) {
        onDecodeError(ERROR_SESSION_DECODE)
        return AlarmSession(state = SessionState.IDLE)
    }
    return try {
        sessionJsonCodec.decodeFromString<AlarmSession>(rawJson)
    } catch (_: SerializationException) {
        onDecodeError(ERROR_SESSION_DECODE)
        AlarmSession(state = SessionState.IDLE)
    } catch (_: IllegalArgumentException) {
        onDecodeError(ERROR_SESSION_DECODE)
        AlarmSession(state = SessionState.IDLE)
    }
}

class SessionRepository(
    private val dataStore: DataStore<Preferences>,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", SESSION_LOG_TAG, msg) },
    private val logError: (String) -> Unit = { code -> AppLog.log("E", SESSION_LOG_TAG, code) },
) {
    private val mutex = Mutex()
    private val _session = MutableStateFlow(AlarmSession(state = SessionState.IDLE))
    val session: StateFlow<AlarmSession> = _session.asStateFlow()

    init {
        scope.launch {
            dataStore.data.collect { prefs ->
                mutex.withLock {
                    _session.value = decodeSession(prefs[KEY_SESSION_JSON], logError)
                }
            }
        }
    }

    suspend fun refresh(): AlarmSession = mutex.withLock {
        val raw = dataStore.data.first()[KEY_SESSION_JSON]
        val decoded = decodeSession(raw, logError)
        _session.value = decoded
        decoded
    }

    suspend fun apply(event: SessionEvent): SessionReduction = mutex.withLock {
        val raw = dataStore.data.first()[KEY_SESSION_JSON]
        val current = decodeSession(raw, logError)
        val result = reduce(current, event)
        when (result) {
            is SessionReduction.Ok -> {
                val encoded = encodeSession(result.session)
                dataStore.edit { prefs ->
                    prefs[KEY_SESSION_JSON] = encoded
                }
                _session.value = result.session
                logInfo("session ${current.state} -> ${result.session.state} (${event.logName})")
            }
            is SessionReduction.Rejected -> {
                _session.value = current
                logInfo("session ${current.state} rejected ${result.code} (${event.logName})")
            }
        }
        result
    }

    companion object {
        val KEY_SESSION_JSON = stringPreferencesKey("alarm_session_json")
    }
}
