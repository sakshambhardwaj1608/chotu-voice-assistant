package com.chotu.agent.stt

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener as VoskListener
import org.vosk.android.SpeechService

/**
 * Dual-Engine Speech-to-Text Manager:
 * 1. Primary (100% Offline, works on Realme/Oppo/Vivo/OnePlus with zero Google dependency): Vosk AudioRecord Engine
 * 2. Secondary (System/Google SpeechRecognizer without forced offline trap)
 */
class OfflineSpeechManager(
    private val context: Context,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onRmsChanged: (Float) -> Unit,
    private val onError: (String) -> Unit,
    private val onStateChanged: (Boolean) -> Unit
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var voskService: SpeechService? = null
    private var voskRecognizer: Recognizer? = null
    private var systemRecognizer: SpeechRecognizer? = null
    private var lastPartialText = ""
    private var accumulatedText = StringBuilder()

    @Volatile
    var isListening: Boolean = false
        private set

    fun startListening(languageTag: String = "en-IN", useSystemEngine: Boolean = false) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            onError("Microphone permission needed! Tap '1. Permissions' to allow.")
            return
        }

        if (useSystemEngine) {
            startSystemSpeech(languageTag)
        } else {
            startVoskOffline(languageTag)
        }
    }

    private fun startVoskOffline(languageTag: String) {
        mainHandler.post {
            stopInternal()
            onPartial("Preparing offline voice engine...")
        }

        scope.launch {
            try {
                val model = VoskModelManager.getModel(context, languageTag)
                if (model == null) {
                    withContext(Dispatchers.Main) {
                        onError("Offline Vosk failed to load. Switching to System Speech...")
                        startSystemSpeech(languageTag)
                    }
                    return@launch
                }

                val rec = Recognizer(model, 16000.0f)
                val svc = SpeechService(rec, 16000.0f)
                voskRecognizer = rec
                voskService = svc
                lastPartialText = ""
                accumulatedText = StringBuilder()

                withContext(Dispatchers.Main) {
                    isListening = true
                    onStateChanged(true)
                    onPartial("Listening offline...")
                }

                svc.startListening(object : VoskListener {
                    override fun onPartialResult(hypothesis: String?) {
                        val p = extractJsonField(hypothesis, "partial")
                        if (p.isNotEmpty()) {
                            lastPartialText = p
                            val combined = if (accumulatedText.isNotEmpty()) {
                                "${accumulatedText} $p"
                            } else p
                            mainHandler.post { onPartial(combined) }
                        }
                    }

                    override fun onResult(hypothesis: String?) {
                        val t = extractJsonField(hypothesis, "text")
                        if (t.isNotEmpty()) {
                            if (accumulatedText.isNotEmpty()) accumulatedText.append(" ")
                            accumulatedText.append(t)
                            lastPartialText = ""
                            val full = accumulatedText.toString().trim()
                            // Deliver immediately on natural speech pause for snappy assistant UX!
                            mainHandler.post {
                                stopInternal()
                                onStateChanged(false)
                                onFinal(full)
                            }
                        }
                    }

                    override fun onFinalResult(hypothesis: String?) {
                        val t = extractJsonField(hypothesis, "text")
                        if (t.isNotEmpty()) {
                            if (accumulatedText.isNotEmpty()) accumulatedText.append(" ")
                            accumulatedText.append(t)
                        } else if (lastPartialText.isNotEmpty() && accumulatedText.isEmpty()) {
                            accumulatedText.append(lastPartialText)
                        }
                        val full = accumulatedText.toString().trim()
                        mainHandler.post {
                            stopInternal()
                            onStateChanged(false)
                            if (full.isNotEmpty()) {
                                onFinal(full)
                            } else {
                                onError("No speech detected. Speak closer to mic.")
                            }
                        }
                    }

                    override fun onError(e: Exception?) {
                        Log.e("OfflineSpeechManager", "Vosk error", e)
                        mainHandler.post {
                            stopInternal()
                            onStateChanged(false)
                            onError("Mic error: ${e?.message ?: "Unknown"}")
                        }
                    }

                    override fun onTimeout() {
                        mainHandler.post {
                            stopListening()
                        }
                    }
                })
            } catch (e: Throwable) {
                Log.e("OfflineSpeechManager", "Vosk init exception", e)
                withContext(Dispatchers.Main) {
                    stopInternal()
                    onStateChanged(false)
                    onError("Vosk error (${e.message}), trying System Speech...")
                    startSystemSpeech(languageTag)
                }
            }
        }
    }

    private fun startSystemSpeech(languageTag: String) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("System Speech unavailable on this phone. Use Offline Vosk mode.")
                return@post
            }
            stopInternal()
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            systemRecognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    onStateChanged(true)
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {
                    onRmsChanged(rmsdB)
                }

                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    isListening = false
                    onStateChanged(false)
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission needed"
                        SpeechRecognizer.ERROR_NO_MATCH -> "Could not hear clearly, try again"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "System speech needs internet or offline pack. Switch STT Engine to Offline Vosk!"
                        else -> "System speech error ($error)"
                    }
                    onError(msg)
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    onStateChanged(false)
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = list?.firstOrNull().orEmpty().trim()
                    if (text.isNotEmpty()) onFinal(text) else onError("No speech detected")
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = list?.firstOrNull().orEmpty().trim()
                    if (text.isNotEmpty()) onPartial(text)
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            sr.startListening(intent)
        }
    }

    fun stopListening() {
        mainHandler.post {
            val vs = voskService
            if (vs != null) {
                try {
                    vs.stop()
                } catch (_: Exception) {
                    stopInternal()
                    onStateChanged(false)
                }
                return@post
            }
            try {
                systemRecognizer?.stopListening()
            } catch (_: Exception) {}
            isListening = false
            onStateChanged(false)
        }
    }

    fun destroy() {
        mainHandler.post { stopInternal() }
    }

    private fun stopInternal() {
        try {
            voskService?.stop()
            voskService?.shutdown()
        } catch (_: Exception) {}
        voskService = null
        try {
            voskRecognizer?.close()
        } catch (_: Exception) {}
        voskRecognizer = null

        try {
            systemRecognizer?.cancel()
            systemRecognizer?.destroy()
        } catch (_: Exception) {}
        systemRecognizer = null
        isListening = false
    }

    private fun extractJsonField(jsonStr: String?, key: String): String {
        if (jsonStr.isNullOrBlank()) return ""
        return try {
            JSONObject(jsonStr).optString(key, "").trim()
        } catch (_: Exception) {
            ""
        }
    }
}
