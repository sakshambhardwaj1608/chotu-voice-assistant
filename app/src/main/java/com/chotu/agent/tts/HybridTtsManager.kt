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
 * - Uses Chotu-TTS v0.3 (0.97 MB ONNX) for ultra-fast offline English voice replies
 * - Automatically falls back to Android System TTS (hi-IN) for Devanagari / Hindi replies
 */
class HybridTtsManager(private val context: Context) {

    private val chotuTts = ChotuTtsEngine(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var androidTts: TextToSpeech? = null
    private var androidTtsReady = false

    init {
        androidTts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                androidTts?.language = Locale("hi", "IN")
                androidTtsReady = true
            }
        }
        // Pre-warm Chotu-TTS model & G2P dictionary in background
        scope.launch {
            try {
                chotuTts.ensureInitialized()
            } catch (e: Exception) {
                Log.w("HybridTtsManager", "Pre-warm failed", e)
            }
        }
    }

    fun speak(text: String, voiceName: String = "af_heart", preferHindi: Boolean = false) {
        if (text.isBlank()) return
        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }

        if (preferHindi || hasDevanagari) {
            chotuTts.stop()
            if (androidTtsReady) {
                androidTts?.language = Locale("hi", "IN")
                androidTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "chotu_hi")
            }
            return
        }

        scope.launch {
            try {
                chotuTts.speakBlocking(text, voiceName)
            } catch (e: Exception) {
                Log.e("HybridTtsManager", "Chotu-TTS fallback to system TTS", e)
                if (androidTtsReady) {
                    androidTts?.language = Locale.US
                    androidTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "chotu_en")
                }
            }
        }
    }

    fun stop() {
        chotuTts.stop()
        try {
            androidTts?.stop()
        } catch (_: Exception) {}
    }
}
