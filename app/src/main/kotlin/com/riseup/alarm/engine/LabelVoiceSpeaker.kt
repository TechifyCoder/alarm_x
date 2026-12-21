package com.riseup.alarm.engine

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.riseup.alarm.diag.AppLog
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private const val TTS_TAG = "LabelVoice"

/**
 * Wraps Android TextToSpeech on USAGE_ALARM with automatic ducking callbacks.
 * Logs [ERROR_TTS_INIT] and stays silent if initialization or language data fails.
 */
class LabelVoiceSpeaker(
    context: Context,
    private val onDuckChange: (Boolean) -> Unit,
    private val logError: (String) -> Unit = { code -> AppLog.log("E", TTS_TAG, code) },
) {
    private val appContext = context.applicationContext
    private val ready = AtomicBoolean(false)
    private val failed = AtomicBoolean(false)
    private val shutDown = AtomicBoolean(false)
    private var tts: TextToSpeech? = null

    init {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                if (shutDown.get()) return@TextToSpeech
                if (status != TextToSpeech.SUCCESS) {
                    failed.set(true)
                    logError(ERROR_TTS_INIT)
                    return@TextToSpeech
                }
                val engine = tts ?: return@TextToSpeech
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                runCatching { engine.setAudioAttributes(attrs) }
                val langResult = runCatching { engine.setLanguage(Locale.getDefault()) }
                    .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                    langResult == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    failed.set(true)
                    logError(ERROR_TTS_INIT)
                    return@TextToSpeech
                }
                engine.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            onDuckChange(true)
                        }

                        override fun onDone(utteranceId: String?) {
                            onDuckChange(false)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            onDuckChange(false)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            onDuckChange(false)
                        }
                    },
                )
                ready.set(true)
            }
        }.onFailure {
            failed.set(true)
            logError(ERROR_TTS_INIT)
        }
    }

    fun speak(label: String): Boolean {
        val text = label.trim()
        if (text.isEmpty() || shutDown.get() || failed.get() || !ready.get()) {
            return false
        }
        val engine = tts ?: return false
        val id = "riseup_label_${System.currentTimeMillis()}"
        return runCatching {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
        }.getOrDefault(false)
    }

    fun shutdown() {
        if (!shutDown.compareAndSet(false, true)) return
        ready.set(false)
        onDuckChange(false)
        val engine = tts
        tts = null
        if (engine != null) {
            runCatching { engine.stop() }
            runCatching { engine.shutdown() }
        }
    }
}
