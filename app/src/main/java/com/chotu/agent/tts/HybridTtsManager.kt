package com.chotu.agent.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Hybrid TTS Manager:
 * - Uses Chotu-TTS v0.3 (0.97 MB ONNX) for fast offline English voice replies
 * - Automatically falls back to Android System TTS for Hindi OR if ONNX encounters any error
 */
class HybridTtsManager(private val context: Context) {

    private val chotuTts = ChotuTtsEngine(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var androidTts: TextToSpeech? = null
    @Volatile
    private var androidTtsReady = false

    init {
        androidTts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                androidTts?.language = Locale("hi", "IN")
                androidTtsReady = true
            }
        }
        scope.launch {
            try {
                chotuTts.ensureInitialized()
            } catch (t: Throwable) {
                Log.w("HybridTtsManager", "Chotu-TTS pre-warm warning", t)
            }
        }
    }

    fun speak(
        text: String,
        voiceName: String = "af_heart",
        preferHindi: Boolean = false,
        onStatus: ((String) -> Unit)? = null
    ) {
        if (text.isBlank()) return
        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }

        if (preferHindi || hasDevanagari) {
            chotuTts.stop()
            speakWithSystemTts(text, Locale("hi", "IN"), onStatus, "System TTS (Hindi)")
            return
        }

        scope.launch {
            try {
                chotuTts.speakBlocking(text, voiceName)
                onStatus?.invoke("Chotu-TTS v0.3 ($voiceName)")
            } catch (t: Throwable) {
                Log.e("HybridTtsManager", "Chotu-TTS failed, falling back to Android TTS", t)
                speakWithSystemTts(text, Locale.US, onStatus, "System TTS fallback (${t.javaClass.simpleName})")
            }
        }
    }

    private fun speakWithSystemTts(
        text: String,
        locale: Locale,
        onStatus: ((String) -> Unit)?,
        label: String
    ) {
        val tts = androidTts
        if (tts != null && androidTtsReady) {
            tts.language = locale
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "chotu_sys")
            onStatus?.invoke(label)
        } else {
            onStatus?.invoke("TTS initializing, try again in 1 second")
        }
    }

    fun stop() {
        chotuTts.stop()
        try {
            androidTts?.stop()
        } catch (_: Exception) {}
    }
}
