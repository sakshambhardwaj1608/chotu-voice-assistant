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
 * Crash-proof Dual Speech-to-Text Manager for Oppo/Realme/OnePlus/Vivo & all Android devices.
 * Wraps every native/JNI/Recognizer call in try/catch(Throwable) so Mic taps never crash.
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

    fun startListening(languageTag: String = "en-IN", sttMode: String = "auto") {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            mainHandler.post { onError("Microphone permission needed! Tap Allow in Settings.") }
            return
        }

        when (sttMode) {
            "vosk" -> startVoskOffline(languageTag)
            "google" -> startSystemSpeech(languageTag, allowOfflineFallback = false)
            else -> {
                val sysAvail = try {
                    SpeechRecognizer.isRecognitionAvailable(context)
                } catch (_: Throwable) {
                    false
                }
                if (sysAvail) {
                    startSystemSpeech(languageTag, allowOfflineFallback = true)
                } else {
                    startVoskOffline(languageTag)
                }
            }
        }
    }

    private fun startVoskOffline(languageTag: String) {
        mainHandler.post {
            stopInternal()
            onPartial("Listening offline...")
        }

        scope.launch {
            try {
                val model = VoskModelManager.getModel(context, languageTag)
                if (model == null) {
                    withContext(Dispatchers.Main) {
                        onError("Offline voice model failed to load.")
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
                }

                svc.startListening(object : VoskListener {
                    override fun onPartialResult(hypothesis: String?) {
                        val p = extractJsonField(hypothesis, "partial")
                        if (p.isNotEmpty()) {
                            lastPartialText = p
                            val combined = if (accumulatedText.isNotEmpty()) "$accumulatedText $p" else p
                            mainHandler.post {
                                onRmsChanged(6.0f)
                                onPartial(combined)
                            }
                        }
                    }

                    override fun onResult(hypothesis: String?) {
                        val t = extractJsonField(hypothesis, "text")
                        if (t.isNotEmpty()) {
                            if (accumulatedText.isNotEmpty()) accumulatedText.append(" ")
                            accumulatedText.append(t)
                            lastPartialText = ""
                            val full = accumulatedText.toString().trim()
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
                            if (full.isNotEmpty()) onFinal(full)
                            else onError("Could not hear speech. Speak clearly near mic.")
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
                        mainHandler.post { stopListening() }
                    }
                })
            } catch (t: Throwable) {
                Log.e("OfflineSpeechManager", "Vosk init exception", t)
                withContext(Dispatchers.Main) {
                    stopInternal()
                    onStateChanged(false)
                    onError("Mic unavailable (${t.javaClass.simpleName}). Check Mic permission.")
                }
            }
        }
    }

    private fun startSystemSpeech(languageTag: String, allowOfflineFallback: Boolean) {
        mainHandler.post {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                    if (allowOfflineFallback) startVoskOffline(languageTag)
                    else onError("System Speech unavailable on this phone.")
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
                        val shouldFallback = allowOfflineFallback && error in setOf(
                            SpeechRecognizer.ERROR_NETWORK,
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                            SpeechRecognizer.ERROR_SERVER,
                            SpeechRecognizer.ERROR_CLIENT,
                            12,
                            13
                        )
                        if (shouldFallback) {
                            Log.w("OfflineSpeechManager", "System speech error $error -> Offline Vosk")
                            startVoskOffline(languageTag)
                            return
                        }
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission needed"
                            SpeechRecognizer.ERROR_NO_MATCH -> "Could not understand. Try again."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                            else -> "Speech error ($error)"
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
            } catch (t: Throwable) {
                Log.e("OfflineSpeechManager", "System SpeechRecognizer crash prevented", t)
                stopInternal()
                isListening = false
                onStateChanged(false)
                if (allowOfflineFallback) {
                    startVoskOffline(languageTag)
                } else {
                    onError("System speech failed: ${t.message}")
                }
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            val vs = voskService
            if (vs != null) {
                try {
                    vs.stop()
                } catch (_: Throwable) {
                    stopInternal()
                    onStateChanged(false)
                }
                return@post
            }
            try {
                systemRecognizer?.stopListening()
            } catch (_: Throwable) {}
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
        } catch (_: Throwable) {}
        voskService = null
        try {
            voskRecognizer?.close()
        } catch (_: Throwable) {}
        voskRecognizer = null

        try {
            systemRecognizer?.cancel()
            systemRecognizer?.destroy()
        } catch (_: Throwable) {}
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
