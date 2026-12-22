package com.chotu.agent.ime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.TextView
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.agent.AgentAction
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.agent.ChotuAgentBrain
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.stt.OfflineSpeechManager

/**
 * Wispr-Flow / SuperFlow style Android Voice Keyboard (InputMethodService).
 * Supports instant dictation cleanup in any app AND an inline AI Agent mode.
 */
class VoiceKeyboardService : InputMethodService() {

    private lateinit var prefs: PrefsManager
    private lateinit var executor: AgentExecutor
    private var speechManager: OfflineSpeechManager? = null

    private var tvTranscript: TextView? = null
    private var btnMic: Button? = null
    private var btnLang: Button? = null
    private var btnAgentMode: Button? = null

    private var isAgentMode = false
    private var currentLang = "en-IN" // Cycles: en-IN -> hi-IN -> en-US

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        currentLang = prefs.speechLang
        executor = AgentExecutor(this)
    }

    override fun onCreateInputView(): View {
        val view = LayoutInflater.from(this).inflate(R.layout.keyboard_voice, null)

        tvTranscript = view.findViewById(R.id.tvLiveTranscript)
        btnMic = view.findViewById(R.id.btnKeyboardMic)
        btnLang = view.findViewById(R.id.btnLangToggle)
        btnAgentMode = view.findViewById(R.id.btnAgentMode)

        updateLangButton()
        updateModeButton()

        speechManager?.destroy()
        speechManager = OfflineSpeechManager(
            context = this,
            onPartial = { partial ->
                tvTranscript?.setTextColor(Color.parseColor("#F0F6FC"))
                tvTranscript?.text = partial
            },
            onFinal = { raw ->
                handleRecognizedSpeech(raw)
            },
            onRmsChanged = { _ -> },
            onError = { err ->
                tvTranscript?.setTextColor(Color.parseColor("#EF4444"))
                tvTranscript?.text = err
            },
            onStateChanged = { listening ->
                if (listening) {
                    btnMic?.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#EF4444"))
                    btnMic?.setTextColor(Color.WHITE)
                    btnMic?.text = "⏹  LISTENING... TAP TO STOP"
                } else {
                    btnMic?.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#00D4FF"))
                    btnMic?.setTextColor(Color.parseColor("#0D1117"))
                    btnMic?.text = if (isAgentMode) "🤖  SPEAK COMMAND" else "🎙  TAP TO SPEAK"
                }
            }
        )

        btnMic?.setOnClickListener {
            val sm = speechManager ?: return@setOnClickListener
            if (sm.isListening) {
                sm.stopListening()
            } else {
                tvTranscript?.setTextColor(Color.parseColor("#00D4FF"))
                tvTranscript?.text = if (isAgentMode) "Listening for command..." else "Listening..."
                sm.startListening(currentLang)
            }
        }

        btnLang?.setOnClickListener {
            currentLang = when (currentLang) {
                "en-IN" -> "hi-IN"
                "hi-IN" -> "en-US"
                else -> "en-IN"
            }
            prefs.speechLang = currentLang
            updateLangButton()
        }

        btnAgentMode?.setOnClickListener {
            isAgentMode = !isAgentMode
            updateModeButton()
        }

        view.findViewById<Button>(R.id.btnSwitchIme).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        view.findViewById<Button>(R.id.btnComma).setOnClickListener {
            currentInputConnection?.commitText(", ", 1)
        }
        view.findViewById<Button>(R.id.btnPeriod).setOnClickListener {
            currentInputConnection?.commitText(". ", 1)
        }
        view.findViewById<Button>(R.id.btnSpace).setOnClickListener {
            currentInputConnection?.commitText(" ", 1)
        }
        view.findViewById<Button>(R.id.btnBackspace).setOnClickListener {
            currentInputConnection?.deleteSurroundingText(1, 0)
        }
        view.findViewById<Button>(R.id.btnEnter).setOnClickListener {
            val ic = currentInputConnection ?: return@setOnClickListener
            val imeAction = currentInputEditorInfo?.imeOptions ?: 0
            if ((imeAction and EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_SEND) {
                ic.performEditorAction(EditorInfo.IME_ACTION_SEND)
            } else {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            }
        }

        return view
    }

    private fun handleRecognizedSpeech(raw: String) {
        if (isAgentMode) {
            val result = ChotuAgentBrain.process(raw)
            val execInfo = executor.execute(result.action, prefs.whatsappAutoSend)
            val display = execInfo ?: result.replyText
            tvTranscript?.setTextColor(Color.parseColor("#10B981"))
            tvTranscript?.text = "🤖 $display"
            if (prefs.autoSpeakReplies) {
                val app = application as ChotuApplication
                app.ttsManager.speak(result.replyText, prefs.selectedVoice, result.replyIsHindi)
            }
            if (result.action is AgentAction.SpeakReply) {
                // Keep mode active; user heard answer
            }
        } else {
            val cleaned = WisprTextCleaner.clean(raw, prefs.wisprCleanupEnabled)
            if (cleaned.isNotEmpty()) {
                val ic = currentInputConnection
                val before = ic?.getTextBeforeCursor(1, 0)?.toString().orEmpty()
                val needsSpace = before.isNotEmpty() && !before.last().isWhitespace()
                ic?.commitText((if (needsSpace) " " else "") + cleaned, 1)
                tvTranscript?.setTextColor(Color.parseColor("#10B981"))
                tvTranscript?.text = "✓ $cleaned"
            }
        }
    }

    private fun updateLangButton() {
        val label = when (currentLang) {
            "hi-IN" -> "Lang: हिन्दी"
            "en-US" -> "Lang: EN-US"
            else -> "Lang: EN-IN"
        }
        btnLang?.text = label
    }

    private fun updateModeButton() {
        if (isAgentMode) {
            btnAgentMode?.text = "Mode: Agent 🤖"
            btnAgentMode?.setTextColor(Color.parseColor("#00D4FF"))
            btnMic?.text = "🤖  SPEAK COMMAND"
        } else {
            btnAgentMode?.text = "Mode: Type ✍"
            btnAgentMode?.setTextColor(Color.parseColor("#10B981"))
            btnMic?.text = "🎙  TAP TO SPEAK"
        }
    }

    override fun onDestroy() {
        speechManager?.destroy()
        super.onDestroy()
    }
}
