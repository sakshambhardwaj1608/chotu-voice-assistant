package com.chotu.agent.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.agent.ChotuAgentBrain
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.stt.OfflineSpeechManager
import com.chotu.agent.ui.MainActivity

class VoiceKeyboardService : InputMethodService() {

    private lateinit var prefs: PrefsManager
    private lateinit var executor: AgentExecutor
    private var speechManager: OfflineSpeechManager? = null

    private var tvTranscript: TextView? = null
    private var btnMic: Button? = null
    private var btnLang: Button? = null
    private var btnAgentMode: Button? = null
    private var btnToggleQwerty: Button? = null
    private var panelVoice: LinearLayout? = null
    private var panelQwerty: LinearLayout? = null

    private var isAgentMode = false
    private var isQwertyMode = false
    private var isCaps = false
    private var currentLang = "en-IN"
    private val keyButtons = ArrayList<Button>()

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
        btnToggleQwerty = view.findViewById(R.id.btnToggleQwerty)
        panelVoice = view.findViewById(R.id.panelVoice)
        panelQwerty = view.findViewById(R.id.panelQwerty)

        buildQwertyKeys(panelQwerty)
        updateLangButton()
        updateModeButton()

        speechManager?.destroy()
        speechManager = OfflineSpeechManager(
            context = this,
            onPartial = { partial ->
                tvTranscript?.setTextColor(Color.parseColor("#F0F6FC"))
                tvTranscript?.text = partial
            },
            onFinal = { raw -> handleRecognizedSpeech(raw) },
            onRmsChanged = {},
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

        tvTranscript?.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        }

        btnMic?.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                tvTranscript?.setTextColor(Color.parseColor("#F59E0B"))
                tvTranscript?.text = "⚠ Mic permission needed! Tap here to open Chotu AI and Allow."
                return@setOnClickListener
            }
            val sm = speechManager ?: return@setOnClickListener
            if (sm.isListening) sm.stopListening() else {
                tvTranscript?.setTextColor(Color.parseColor("#00D4FF"))
                tvTranscript?.text = if (isAgentMode) "Listening for command..." else "Listening offline..."
                sm.startListening(currentLang, useSystemEngine = prefs.useSystemSpeech)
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

        btnToggleQwerty?.setOnClickListener {
            isQwertyMode = !isQwertyMode
            panelVoice?.visibility = if (isQwertyMode) View.GONE else View.VISIBLE
            panelQwerty?.visibility = if (isQwertyMode) View.VISIBLE else View.GONE
            btnToggleQwerty?.text = if (isQwertyMode) "🎙 Voice" else "⌨ Keys"
        }

        view.findViewById<Button>(R.id.btnFixText).setOnClickListener {
            val ic = currentInputConnection ?: return@setOnClickListener
            val before = ic.getTextBeforeCursor(200, 0)?.toString().orEmpty()
            if (before.isNotBlank()) {
                val fixed = WisprTextCleaner.clean(before, smartCleanup = true)
                ic.deleteSurroundingText(before.length, 0)
                ic.commitText(fixed, 1)
                tvTranscript?.setTextColor(Color.parseColor("#10B981"))
                tvTranscript?.text = "✨ Cleaned text"
            }
        }

        view.findViewById<Button>(R.id.btnQuickReply1).setOnClickListener { commitSnippet("Haan, aa raha hoon") }
        view.findViewById<Button>(R.id.btnQuickReply2).setOnClickListener { commitSnippet("Call you in 5 min") }
        view.findViewById<Button>(R.id.btnQuickReply3).setOnClickListener { commitSnippet("Ok 👍") }

        view.findViewById<Button>(R.id.btnSwitchIme).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        view.findViewById<Button>(R.id.btnComma).setOnClickListener { commitSnippet(", ") }
        view.findViewById<Button>(R.id.btnPeriod).setOnClickListener { commitSnippet(". ") }
        view.findViewById<Button>(R.id.btnSpace).setOnClickListener { currentInputConnection?.commitText(" ", 1) }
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

    private fun buildQwertyKeys(container: LinearLayout?) {
        container ?: return
        container.removeAllViews()
        keyButtons.clear()

        val rows = listOf(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
            listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
            listOf("⇧", "z", "x", "c", "v", "b", "n", "m", "?")
        )

        val density = resources.displayMetrics.density
        val heightPx = (38 * density).toInt()
        val marginPx = (2 * density).toInt()

        for (rowKeys in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = marginPx * 2 }
            }
            for (k in rowKeys) {
                val btn = Button(this).apply {
                    text = k
                    isAllCaps = false
                    textSize = 14f
                    setTextColor(Color.parseColor("#F0F6FC"))
                    setBackgroundColor(Color.parseColor("#21262D"))
                    setPadding(0, 0, 0, 0)
                    layoutParams = LinearLayout.LayoutParams(0, heightPx, 1f).apply {
                        marginStart = marginPx
                        marginEnd = marginPx
                    }
                    setOnClickListener {
                        when (k) {
                            "⇧" -> {
                                isCaps = !isCaps
                                refreshCapsLabels()
                            }
                            else -> {
                                val ch = if (isCaps && k.length == 1 && k[0].isLetter()) k.uppercase() else k
                                currentInputConnection?.commitText(ch, 1)
                            }
                        }
                    }
                }
                if (k.length == 1 && k[0].isLetter()) keyButtons.add(btn)
                row.addView(btn)
            }
            container.addView(row)
        }
    }

    private fun refreshCapsLabels() {
        for (btn in keyButtons) {
            val t = btn.text.toString()
            btn.text = if (isCaps) t.uppercase() else t.lowercase()
        }
    }

    private fun commitSnippet(snippet: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val needsSpace = before.isNotEmpty() && !before.last().isWhitespace() && !snippet.startsWith(",") && !snippet.startsWith(".")
        ic.commitText((if (needsSpace) " " else "") + snippet, 1)
    }

    private fun handleRecognizedSpeech(raw: String) {
        if (isAgentMode) {
            val result = ChotuAgentBrain.process(raw)
            val execInfo = executor.execute(result.action, prefs.whatsappAutoSend)
            val display = execInfo ?: result.replyText
            tvTranscript?.setTextColor(Color.parseColor("#10B981"))
            tvTranscript?.text = "🤖 $display"
            if (prefs.autoSpeakReplies) {
                (application as ChotuApplication).ttsManager.speak(result.replyText, prefs.selectedVoice, result.replyIsHindi)
            }
        } else {
            val cleaned = WisprTextCleaner.clean(raw, prefs.wisprCleanupEnabled)
            if (cleaned.isNotEmpty()) {
                commitSnippet(cleaned)
                tvTranscript?.setTextColor(Color.parseColor("#10B981"))
                tvTranscript?.text = "✓ $cleaned"
            }
        }
    }

    private fun updateLangButton() {
        btnLang?.text = when (currentLang) {
            "hi-IN" -> "हिन्दी"
            "en-US" -> "EN-US"
            else -> "EN-IN"
        }
    }

    private fun updateModeButton() {
        if (isAgentMode) {
            btnAgentMode?.text = "Agent 🤖"
            btnAgentMode?.setTextColor(Color.parseColor("#00D4FF"))
            btnMic?.text = "🤖  SPEAK COMMAND"
        } else {
            btnAgentMode?.text = "Type ✍"
            btnAgentMode?.setTextColor(Color.parseColor("#10B981"))
            btnMic?.text = "🎙  TAP TO SPEAK"
        }
    }

    override fun onDestroy() {
        speechManager?.destroy()
        super.onDestroy()
    }
}
