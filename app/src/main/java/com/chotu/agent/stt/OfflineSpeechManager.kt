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
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener as VoskListener
import org.vosk.android.SpeechService
import java.util.concurrent.Executors

/**
 * Thread-safe Dual Speech-to-Text Manager:
 * - Uses a dedicated single-thread executor for all Vosk native JNI calls so C++ Recognizer
 *   is never freed while RecognizerThread is still running (prevents SIGSEGV crashes).
 * - Falls back cleanly between Google/System Speech, Offline Vosk, and Android Voice Dialog.
 */
class OfflineSpeechManager(
    private val context: Context,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onRmsChanged: (Float) -> Unit,
    private val onError: (String) -> Unit,
    private val onStateChanged: (Boolean) -> Unit,
    private val onFallbackDialog: (() -> Unit)? = null
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val voskDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val voskScope = CoroutineScope(SupervisorJob() + voskDispatcher)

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
            stopSystemRecognizer()
            onPartial("Listening offline...")
        }

        voskScope.launch {
            try {
                stopVoskInternalSync()
                val model = VoskModelManager.getModel(context, languageTag)
                if (model == null) {
                    withContext(Dispatchers.Main) {
                        isListening = false
                        onStateChanged(false)
                        if (onFallbackDialog != null) onFallbackDialog.invoke()
                        else onError("Offline voice model failed to load.")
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
                            stopVoskAsync {
                                mainHandler.post {
                                    isListening = false
                                    onStateChanged(false)
                                    onFinal(full)
                                }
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
                        stopVoskAsync {
                            mainHandler.post {
                                isListening = false
                                onStateChanged(false)
                                if (full.isNotEmpty()) onFinal(full)
                                else onError("Could not hear speech. Speak clearly near mic.")
                            }
                        }
                    }

                    override fun onError(e: Exception?) {
                        Log.e("OfflineSpeechManager", "Vosk error", e)
                        stopVoskAsync {
                            mainHandler.post {
                                isListening = false
                                onStateChanged(false)
                                if (onFallbackDialog != null) onFallbackDialog.invoke()
                                else onError("Mic error: ${e?.message ?: "Unknown"}")
                            }
                        }
                    }

                    override fun onTimeout() {
                        stopListening()
                    }
                })
            } catch (t: Throwable) {
                Log.e("OfflineSpeechManager", "Vosk init exception", t)
                stopVoskInternalSync()
                withContext(Dispatchers.Main) {
                    isListening = false
                    onStateChanged(false)
                    if (onFallbackDialog != null) onFallbackDialog.invoke()
                    else onError("Mic unavailable (${t.javaClass.simpleName}).")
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
                stopSystemRecognizer()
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
                stopSystemRecognizer()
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
            stopSystemRecognizer()
            if (voskService != null) {
                stopVoskAsync {
                    mainHandler.post {
                        isListening = false
                        onStateChanged(false)
                    }
                }
            } else {
                isListening = false
                onStateChanged(false)
            }
        }
    }

    fun destroy() {
        mainHandler.post { stopSystemRecognizer() }
        voskScope.launch { stopVoskInternalSync() }
    }

    private fun stopVoskAsync(onDone: (() -> Unit)? = null) {
        voskScope.launch {
            stopVoskInternalSync()
            onDone?.invoke()
        }
    }

    private fun stopVoskInternalSync() {
        val svc = voskService
        voskService = null
        if (svc != null) {
            try {
                svc.stop()
            } catch (_: Throwable) {}
            try {
                svc.shutdown()
            } catch (_: Throwable) {}
        }
        val rec = voskRecognizer
        voskRecognizer = null
        if (rec != null) {
            try {
                rec.close()
            } catch (_: Throwable) {}
        }
    }

    private fun stopSystemRecognizer() {
        try {
            systemRecognizer?.cancel()
            systemRecognizer?.destroy()
        } catch (_: Throwable) {}
        systemRecognizer = null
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
