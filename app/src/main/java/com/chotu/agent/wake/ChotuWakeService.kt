package com.chotu.agent.wake

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.agent.ChotuAgentBrain
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.stt.OfflineSpeechManager
import com.chotu.agent.stt.VoskModelManager
import com.chotu.agent.ui.MainActivity
import com.chotu.agent.ui.WakeAssistantActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService

/**
 * Always-On Background "Hello Nova" Wake Word Service (Android 14 Foreground-Service Safe).
 * Uses verified vocabulary tokens ("hello nova", "okay nova", "nova", "aura", "wake") in Vosk Gr.fst.
 */
class ChotuWakeService : Service() {

    companion object {
        const val ACTION_PAUSE_WAKE = "com.chotu.voiceai.PAUSE_WAKE"
        const val ACTION_RESUME_WAKE = "com.chotu.voiceai.RESUME_WAKE"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) return
            try {
                val i = Intent(context, ChotuWakeService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(i)
                } else {
                    context.startService(i)
                }
            } catch (t: Throwable) {
                Log.e("ChotuWakeService", "Could not start wake service", t)
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, ChotuWakeService::class.java))
            } catch (_: Throwable) {}
        }

        fun pause(context: Context) {
            if (!isRunning) return
            try {
                context.startService(Intent(context, ChotuWakeService::class.java).setAction(ACTION_PAUSE_WAKE))
            } catch (_: Throwable) {}
        }

        fun resume(context: Context) {
            if (!PrefsManager(context).wakeWordEnabled) return
            try {
                context.startService(Intent(context, ChotuWakeService::class.java).setAction(ACTION_RESUME_WAKE))
            } catch (_: Throwable) {}
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var prefs: PrefsManager
    private lateinit var executor: AgentExecutor

    private var wakeService: SpeechService? = null
    private var wakeRecognizer: Recognizer? = null
    private var headlessSpeech: OfflineSpeechManager? = null
    @Volatile
    private var paused = false
    private var lastTriggerMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return
        }
        isRunning = true
        prefs = PrefsManager(this)
        executor = AgentExecutor(this)
        if (!startForegroundSafe()) {
            stopSelf()
            return
        }
        startWakeSpotter()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_WAKE -> {
                paused = true
                stopWakeSpotter()
            }
            ACTION_RESUME_WAKE -> {
                paused = false
                startWakeSpotter()
            }
        }
        return START_STICKY
    }

    private fun startWakeSpotter() {
        if (paused) return
        scope.launch {
            try {
                val model = VoskModelManager.getModel(this@ChotuWakeService, "en-IN") ?: return@launch
                if (paused) return@launch

                stopWakeSpotter()
                // Every token verified present inside model-en-in Gr.fst!
                val grammar = "[\"hello nova\", \"okay nova\", \"nova\", \"aura\", \"wake nova\", \"[unk]\"]"
                val rec = Recognizer(model, 16000.0f, grammar)
                val svc = SpeechService(rec, 16000.0f)
                wakeRecognizer = rec
                wakeService = svc

                svc.startListening(object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String?) {
                        checkWakeMatch(extractField(hypothesis, "partial"))
                    }

                    override fun onResult(hypothesis: String?) {
                        checkWakeMatch(extractField(hypothesis, "text"))
                    }

                    override fun onFinalResult(hypothesis: String?) {
                        checkWakeMatch(extractField(hypothesis, "text"))
                    }

                    override fun onError(e: Exception?) {
                        Log.w("ChotuWakeService", "Wake spotter error, restarting", e)
                        mainHandler.postDelayed({ if (!paused) startWakeSpotter() }, 1500)
                    }

                    override fun onTimeout() {
                        if (!paused) startWakeSpotter()
                    }
                })
            } catch (t: Throwable) {
                Log.e("ChotuWakeService", "Failed to start wake spotter", t)
            }
        }
    }

    private fun checkWakeMatch(heard: String) {
        if (heard.isEmpty() || paused) return
        val lower = heard.lowercase()
        val matched = lower.contains("nova") || lower.contains("aura")
        if (!matched) return

        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < 2500L) return
        lastTriggerMs = now

        Log.i("ChotuWakeService", "Nova wake word triggered by: $heard")
        paused = true
        stopWakeSpotter()

        mainHandler.post {
            playWakeFeedback()
            if (Settings.canDrawOverlays(this)) {
                try {
                    val popup = Intent(this, WakeAssistantActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    startActivity(popup)
                } catch (_: Throwable) {
                    runHeadlessCommand()
                }
            } else {
                runHeadlessCommand()
            }
        }
    }

    private fun runHeadlessCommand() {
        (application as ChotuApplication).ttsManager.speak("Yes?", prefs.selectedVoice, false)
        headlessSpeech?.destroy()
        headlessSpeech = OfflineSpeechManager(
            context = this,
            onPartial = {},
            onFinal = { cmd ->
                for (res in ChotuAgentBrain.processPlan(cmd)) {
                    val exec = executor.execute(res.action, prefs.whatsappAutoSend)
                    val speakTxt = exec ?: res.replyText
                    (application as ChotuApplication).ttsManager.speak(speakTxt, prefs.selectedVoice, res.replyIsHindi)
                }
                mainHandler.postDelayed({
                    paused = false
                    startWakeSpotter()
                }, 1500)
            },
            onRmsChanged = {},
            onError = {
                mainHandler.postDelayed({
                    paused = false
                    startWakeSpotter()
                }, 1000)
            },
            onStateChanged = {}
        )
        mainHandler.postDelayed({
            headlessSpeech?.startListening(prefs.speechLang, prefs.sttMode)
        }, 400)
    }

    private fun playWakeFeedback() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 140)
            mainHandler.postDelayed({ tg.release() }, 250)
        } catch (_: Throwable) {}

        try {
            @Suppress("DEPRECATION")
            val v = getSystemService(VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(60)
            }
        } catch (_: Throwable) {}
    }

    private fun stopWakeSpotter() {
        try {
            wakeService?.stop()
            wakeService?.shutdown()
        } catch (_: Throwable) {}
        wakeService = null
        try {
            wakeRecognizer?.close()
        } catch (_: Throwable) {}
        wakeRecognizer = null
    }

    private fun startForegroundSafe(): Boolean {
        return try {
            val channelId = "nova_wake_channel"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    channelId,
                    "Nova Background Listener",
                    NotificationManager.IMPORTANCE_LOW
                )
                getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
            }
            val pi = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, channelId)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }
            val notif = builder
                .setContentTitle("Nova AI is listening")
                .setContentText("Say \"Hello Nova\" anytime")
                .setSmallIcon(R.drawable.ic_mic)
                .setContentIntent(pi)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(202, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(202, notif)
            }
            true
        } catch (t: Throwable) {
            Log.e("ChotuWakeService", "startForeground failed", t)
            false
        }
    }

    private fun extractField(json: String?, key: String): String {
        if (json.isNullOrBlank()) return ""
        return try {
            JSONObject(json).optString(key, "").trim()
        } catch (_: Exception) {
            ""
        }
    }

    override fun onDestroy() {
        isRunning = false
        stopWakeSpotter()
        headlessSpeech?.destroy()
        super.onDestroy()
    }
}
