package com.chotu.agent.ui

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.agent.AgentAction
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.agent.ChotuAgentBrain
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.stt.OfflineSpeechManager
import com.chotu.agent.wake.ChotuWakeService

class WakeAssistantActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var executor: AgentExecutor
    private var speechManager: OfflineSpeechManager? = null
    private var orbAnimator: ObjectAnimator? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_wake_assistant)

        prefs = PrefsManager(this)
        executor = AgentExecutor(this)

        val tvTitle = findViewById<TextView>(R.id.tvWakeTitle)
        val tvTranscript = findViewById<TextView>(R.id.tvWakeTranscript)
        val wakeOrb = findViewById<FrameLayout>(R.id.wakeOrb)

        findViewById<View>(R.id.wakeRoot).setOnClickListener { finish() }

        orbAnimator = ObjectAnimator.ofPropertyValuesHolder(
            wakeOrb,
            PropertyValuesHolder.ofFloat("scaleX", 1f, 1.18f),
            PropertyValuesHolder.ofFloat("scaleY", 1f, 1.18f)
        ).apply {
            duration = 650
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }

        speechManager = OfflineSpeechManager(
            context = this,
            onPartial = { p ->
                tvTranscript.text = p
            },
            onFinal = { cmd ->
                orbAnimator?.cancel()
                val res = ChotuAgentBrain.process(cmd)
                val exec = executor.execute(res.action, prefs.whatsappAutoSend)
                val reply = if (exec != null && (res.action is AgentAction.CheckBattery || res.action is AgentAction.ScreenAction)) {
                    exec
                } else {
                    res.replyText
                }
                tvTitle.text = "Chotu AI"
                tvTranscript.text = "$cmd\n→ $reply"
                if (prefs.autoSpeakReplies) {
                    (application as ChotuApplication).ttsManager.speak(reply, prefs.selectedVoice, res.replyIsHindi)
                }
                handler.postDelayed({ finish() }, 2000)
            },
            onRmsChanged = {},
            onError = { err ->
                orbAnimator?.cancel()
                tvTitle.text = "Chotu AI"
                tvTranscript.text = err
                handler.postDelayed({ finish() }, 1800)
            },
            onStateChanged = { listening ->
                if (listening) {
                    tvTitle.text = "Hey Chotu • Listening..."
                }
            }
        )

        wakeOrb.setOnClickListener {
            val sm = speechManager ?: return@setOnClickListener
            if (sm.isListening) sm.stopListening() else sm.startListening(prefs.speechLang, prefs.sttMode)
        }

        handler.postDelayed({
            speechManager?.startListening(prefs.speechLang, prefs.sttMode)
        }, 180)
    }

    override fun onDestroy() {
        orbAnimator?.cancel()
        speechManager?.destroy()
        super.onDestroy()
        // Resume background "Hey Chotu" listener smoothly
        handler.postDelayed({ ChotuWakeService.resume(applicationContext) }, 600)
    }
}
