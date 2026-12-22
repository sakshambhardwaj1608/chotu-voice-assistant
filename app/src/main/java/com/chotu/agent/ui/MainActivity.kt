package com.chotu.agent.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.agent.AgentAction
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.agent.ChotuAccessibilityService
import com.chotu.agent.agent.ChotuAgentBrain
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.ime.WisprTextCleaner
import com.chotu.agent.llm.LiteRtAgentEngine
import com.chotu.agent.overlay.AssistantOverlayService
import com.chotu.agent.stt.OfflineSpeechManager
import com.chotu.agent.stt.VoskModelManager
import com.chotu.agent.wake.ChotuWakeService
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var executor: AgentExecutor
    private lateinit var liteRtEngine: LiteRtAgentEngine
    private lateinit var chatAdapter: ChatAdapter

    private var assistantSpeech: OfflineSpeechManager? = null
    private var scribeSpeech: OfflineSpeechManager? = null
    private var orbAnimator: ObjectAnimator? = null
    private var flashState = false

    private lateinit var rvChat: RecyclerView
    private lateinit var tvAssistantLive: TextView
    private lateinit var etCommand: EditText
    private lateinit var btnMainOrb: FrameLayout
    private lateinit var btnSttModePill: TextView
    private lateinit var btnLangPill: TextView
    private lateinit var btnLlmStatusPill: TextView
    private lateinit var swWakeWord: Switch

    private lateinit var tabAssistant: View
    private lateinit var tabGallery: View
    private lateinit var tabScribe: View
    private lateinit var tabSetup: View

    private lateinit var navAssistant: TextView
    private lateinit var navGallery: TextView
    private lateinit var navScribe: TextView
    private lateinit var navSetup: TextView

    private lateinit var btnPermSetup: Button
    private lateinit var btnOverlayPerm: Button
    private lateinit var btnEnableAccessibility: Button
    private lateinit var btnVoiceToggle: Button
    private lateinit var tvGalleryLlmStatus: TextView
    private lateinit var tvTtsVoiceSub: TextView

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micOk = results[Manifest.permission.RECORD_AUDIO] == true
        addAiBubble("SYSTEM", if (micOk) "Mic & Contacts permissions granted ✓" else "Mic permission is required for voice & Hey Chotu.")
        refreshStatusBadges()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PrefsManager(this)
        executor = AgentExecutor(this)
        liteRtEngine = LiteRtAgentEngine(this)

        bindViews()
        setupTabs()
        setupChat()
        setupAssistantSpeech()
        setupGalleryTab()
        setupScribeTab()
        setupConfigTab()

        // Pre-unpack Vosk model for background "Hey Chotu" & offline fallback
        lifecycleScope.launch {
            VoskModelManager.getModel(this@MainActivity, prefs.speechLang)
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestCorePermissions()
        }

        if (prefs.wakeWordEnabled && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            ChotuWakeService.start(this)
        }

        if (intent?.action == Intent.ACTION_ASSIST) {
            btnMainOrb.postDelayed({ toggleAssistantMic() }, 250)
        }
    }

    private fun bindViews() {
        rvChat = findViewById(R.id.rvChat)
        tvAssistantLive = findViewById(R.id.tvAssistantLive)
        etCommand = findViewById(R.id.etCommand)
        btnMainOrb = findViewById(R.id.btnMainOrb)
        btnSttModePill = findViewById(R.id.btnSttModePill)
        btnLangPill = findViewById(R.id.btnLangPill)
        btnLlmStatusPill = findViewById(R.id.btnLlmStatusPill)
        swWakeWord = findViewById(R.id.swWakeWord)

        tabAssistant = findViewById(R.id.tabAssistant)
        tabGallery = findViewById(R.id.tabGallery)
        tabScribe = findViewById(R.id.tabScribe)
        tabSetup = findViewById(R.id.tabSetup)

        navAssistant = findViewById(R.id.navAssistant)
        navGallery = findViewById(R.id.navGallery)
        navScribe = findViewById(R.id.navScribe)
        navSetup = findViewById(R.id.navSetup)

        btnPermSetup = findViewById(R.id.btnPermSetup)
        btnOverlayPerm = findViewById(R.id.btnOverlayPerm)
        btnEnableAccessibility = findViewById(R.id.btnEnableAccessibility)
        btnVoiceToggle = findViewById(R.id.btnVoiceToggle)
        tvGalleryLlmStatus = findViewById(R.id.tvGalleryLlmStatus)
        tvTtsVoiceSub = findViewById(R.id.tvTtsVoiceSub)
    }

    private fun setupTabs() {
        navAssistant.setOnClickListener { showTab(0) }
        navGallery.setOnClickListener { showTab(1) }
        navScribe.setOnClickListener { showTab(2) }
        navSetup.setOnClickListener { showTab(3) }
    }

    private fun showTab(index: Int) {
        tabAssistant.visibility = if (index == 0) View.VISIBLE else View.GONE
        tabGallery.visibility = if (index == 1) View.VISIBLE else View.GONE
        tabScribe.visibility = if (index == 2) View.VISIBLE else View.GONE
        tabSetup.visibility = if (index == 3) View.VISIBLE else View.GONE

        val active = Color.parseColor("#38BDF8")
        val inactive = Color.parseColor("#64748B")
        navAssistant.setTextColor(if (index == 0) active else inactive)
        navGallery.setTextColor(if (index == 1) active else inactive)
        navScribe.setTextColor(if (index == 2) active else inactive)
        navSetup.setTextColor(if (index == 3) active else inactive)
    }

    private fun setupChat() {
        val initial = mutableListOf(
            ChatItem(
                isUser = false,
                badge = "CHOTU AI v3.0",
                text = "Tap the glowing mic orb and speak naturally:\n• \"Open WhatsApp\"\n• \"Open flashlight\"\n• \"Manu ko WhatsApp pe message bhej Hello\"\n• \"YouTube pe lo-fi music chalao\"\n\nOr turn ON the 'Hey Chotu' switch above so I wake up automatically in the background!",
                speakable = true
            )
        )
        chatAdapter = ChatAdapter(initial) { item ->
            (application as ChotuApplication).ttsManager.speak(item.text, prefs.selectedVoice, item.isHindi)
        }
        rvChat.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        rvChat.adapter = chatAdapter
    }

    private fun setupAssistantSpeech() {
        updateModePills()

        swWakeWord.isChecked = prefs.wakeWordEnabled
        swWakeWord.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    swWakeWord.isChecked = false
                    requestCorePermissions()
                    return@setOnCheckedChangeListener
                }
                prefs.wakeWordEnabled = true
                ChotuWakeService.start(this)
                Toast.makeText(this, "Background 'Hey Chotu' active! Say 'Hey Chotu' anytime.", Toast.LENGTH_LONG).show()
            } else {
                prefs.wakeWordEnabled = false
                ChotuWakeService.stop(this)
                Toast.makeText(this, "Background wake listener stopped.", Toast.LENGTH_SHORT).show()
            }
        }

        btnSttModePill.setOnClickListener {
            prefs.sttMode = when (prefs.sttMode) {
                "auto" -> "vosk"
                "vosk" -> "google"
                else -> "auto"
            }
            updateModePills()
        }

        btnLangPill.setOnClickListener {
            prefs.speechLang = when (prefs.speechLang) {
                "en-IN" -> "hi-IN"
                "hi-IN" -> "en-US"
                else -> "en-IN"
            }
            updateModePills()
        }

        btnLlmStatusPill.setOnClickListener { showTab(1) }

        assistantSpeech = OfflineSpeechManager(
            context = this,
            onPartial = { p ->
                tvAssistantLive.setTextColor(Color.parseColor("#38BDF8"))
                tvAssistantLive.text = p
            },
            onFinal = { cmd ->
                tvAssistantLive.setTextColor(Color.parseColor("#94A3B8"))
                tvAssistantLive.text = "Tap the glowing orb or say 'Hey Chotu'"
                handleUserInput(cmd)
                if (prefs.wakeWordEnabled) ChotuWakeService.resume(this)
            },
            onRmsChanged = { _ -> },
            onError = { err ->
                tvAssistantLive.setTextColor(Color.parseColor("#EF4444"))
                tvAssistantLive.text = err
                if (prefs.wakeWordEnabled) ChotuWakeService.resume(this)
            },
            onStateChanged = { listening ->
                if (listening) {
                    btnMainOrb.setBackgroundResource(R.drawable.bg_orb_active)
                    startOrbPulse()
                    tvAssistantLive.setTextColor(Color.parseColor("#F87171"))
                    tvAssistantLive.text = "Listening... speak now"
                } else {
                    btnMainOrb.setBackgroundResource(R.drawable.bg_orb_glow)
                    stopOrbPulse()
                }
            }
        )

        btnMainOrb.setOnClickListener { toggleAssistantMic() }

        findViewById<TextView>(R.id.btnSendText).setOnClickListener { sendTypedCommand() }
        etCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendTypedCommand()
                true
            } else false
        }
    }

    private fun toggleAssistantMic() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestCorePermissions()
            return
        }
        val sm = assistantSpeech ?: return
        if (sm.isListening) {
            sm.stopListening()
        } else {
            // Pause wake listener while actively recording a command
            ChotuWakeService.pause(this)
            sm.startListening(prefs.speechLang, prefs.sttMode)
        }
    }

    private fun sendTypedCommand() {
        val txt = etCommand.text.toString().trim()
        if (txt.isEmpty()) return
        etCommand.setText("")
        handleUserInput(txt)
    }

    private fun handleUserInput(raw: String) {
        chatAdapter.addItem(ChatItem(isUser = true, badge = "", text = raw))
        scrollChatToBottom()

        val result = ChotuAgentBrain.process(raw)
        val isFallback = result.action is AgentAction.SpeakReply &&
            (result.replyText.startsWith("I heard:") || result.replyText.startsWith("मैंने सुना:"))

        // If command wasn't a direct OS intent AND LiteRT-LM Edge LLM is loaded, answer intelligently via on-device LLM!
        if (isFallback && liteRtEngine.isInitialized()) {
            askEdgeLlmInChat(raw)
            return
        }

        val execDetails = executor.execute(result.action, prefs.whatsappAutoSend)
        val finalReply = if (execDetails != null && (result.action is AgentAction.CheckBattery || result.action is AgentAction.ScreenAction)) {
            execDetails
        } else if (execDetails != null && result.action !is AgentAction.SpeakReply) {
            "${result.replyText} ($execDetails)"
        } else {
            result.replyText
        }

        addAiBubble("CHOTU AGENT", finalReply, speakable = true, isHindi = result.replyIsHindi)
        if (prefs.autoSpeakReplies) {
            val spoken = if (execDetails != null && (result.action is AgentAction.CheckBattery || result.action is AgentAction.ScreenAction)) {
                execDetails
            } else {
                result.replyText
            }
            (application as ChotuApplication).ttsManager.speak(spoken, prefs.selectedVoice, result.replyIsHindi)
        }
    }

    private fun askEdgeLlmInChat(prompt: String) {
        chatAdapter.addItem(ChatItem(isUser = false, badge = "LITERT-LM EDGE", text = "Thinking...", speakable = true))
        scrollChatToBottom()
        val sb = StringBuilder()
        lifecycleScope.launch {
            liteRtEngine.streamPrompt(prompt)
                .catch { e ->
                    chatAdapter.updateLastAiText("Edge LLM error: ${e.message}")
                }
                .collect { token ->
                    sb.append(token)
                    chatAdapter.updateLastAiText(sb.toString())
                    scrollChatToBottom()
                }
            val finalStr = sb.toString().trim()
            if (finalStr.isNotEmpty() && prefs.autoSpeakReplies) {
                (application as ChotuApplication).ttsManager.speak(finalStr, prefs.selectedVoice, false)
            }
        }
    }

    private fun setupGalleryTab() {
        findViewById<Button>(R.id.btnOpenModels).setOnClickListener {
            startActivity(Intent(this, ModelManagerActivity::class.java))
        }
        findViewById<Button>(R.id.btnLoadEdgeLlm).setOnClickListener {
            if (!liteRtEngine.isModelDownloaded()) {
                Toast.makeText(this, "Download Qwen3-0.6B first in Manage Models!", Toast.LENGTH_SHORT).show()
                startActivity(Intent(this, ModelManagerActivity::class.java))
                return@setOnClickListener
            }
            tvGalleryLlmStatus.text = "Initializing Google LiteRT-LM Engine..."
            lifecycleScope.launch {
                val res = liteRtEngine.initialize(executor, prefs.whatsappAutoSend)
                if (res.isSuccess) {
                    tvGalleryLlmStatus.text = "Qwen3-0.6B Loaded ✓ (Mobile Actions ToolSet Active)"
                    btnLlmStatusPill.text = "Edge LLM: Active ✓"
                    btnLlmStatusPill.setTextColor(Color.parseColor("#10B981"))
                    Toast.makeText(this@MainActivity, "Google LiteRT-LM ready!", Toast.LENGTH_SHORT).show()
                } else {
                    tvGalleryLlmStatus.text = "Load failed: ${res.exceptionOrNull()?.message}"
                }
            }
        }

        findViewById<LinearLayout>(R.id.cardActionWhatsApp).setOnClickListener {
            showTab(0)
            handleUserInput("Manu ko WhatsApp pe message bhej Hello bhai")
        }
        findViewById<LinearLayout>(R.id.cardActionFlash).setOnClickListener {
            flashState = !flashState
            val res = executor.execute(AgentAction.ToggleFlashlight(flashState), false)
            Toast.makeText(this, res ?: "Done", Toast.LENGTH_SHORT).show()
        }
        findViewById<LinearLayout>(R.id.cardActionYouTube).setOnClickListener {
            handleUserInput("YouTube pe lo-fi music chalao")
        }
        findViewById<LinearLayout>(R.id.cardActionMaps).setOnClickListener {
            handleUserInput("Maps pe nearest petrol pump dikhao")
        }
        findViewById<LinearLayout>(R.id.cardActionNotes).setOnClickListener {
            startActivity(Intent(this, NotesActivity::class.java))
        }
        findViewById<LinearLayout>(R.id.cardActionTtsTest).setOnClickListener {
            val sample = "Hello! I am Chotu TTS version zero point three, running offline on your Android phone."
            (application as ChotuApplication).ttsManager.speak(sample, prefs.selectedVoice, false) { msg ->
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
            }
        }

        val etPrompt = findViewById<EditText>(R.id.etPromptLab)
        val tvOut = findViewById<TextView>(R.id.tvPromptOutput)
        findViewById<Button>(R.id.btnPromptPolish).setOnClickListener {
            val raw = etPrompt.text.toString().trim()
            if (raw.isNotEmpty()) {
                tvOut.text = WisprTextCleaner.clean(raw, true)
            }
        }
        findViewById<Button>(R.id.btnPromptAskLlm).setOnClickListener {
            val p = etPrompt.text.toString().trim()
            if (p.isEmpty()) return@setOnClickListener
            if (!liteRtEngine.isInitialized()) {
                tvOut.text = "Load Qwen3-0.6B above first (or download it in Manage Models)."
                return@setOnClickListener
            }
            tvOut.text = "Generating..."
            val sb = StringBuilder()
            lifecycleScope.launch {
                liteRtEngine.streamPrompt(p)
                    .catch { e -> tvOut.text = "Error: ${e.message}" }
                    .collect { chunk ->
                        sb.append(chunk)
                        tvOut.text = sb.toString()
                    }
            }
        }
    }

    private fun setupScribeTab() {
        val etScribe = findViewById<EditText>(R.id.etScribeBox)
        val btnScribeMic = findViewById<Button>(R.id.btnScribeMic)

        scribeSpeech = OfflineSpeechManager(
            context = this,
            onPartial = { p ->
                val cur = etScribe.text.toString()
                if (cur.isEmpty()) etScribe.setText(p)
            },
            onFinal = { raw ->
                val clean = WisprTextCleaner.clean(raw, prefs.wisprCleanupEnabled)
                val cur = etScribe.text.toString().trim()
                val next = if (cur.isEmpty()) clean else "$cur $clean"
                etScribe.setText(next)
                etScribe.setSelection(next.length)
                if (prefs.wakeWordEnabled) ChotuWakeService.resume(this)
            },
            onRmsChanged = {},
            onError = { err ->
                Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
                if (prefs.wakeWordEnabled) ChotuWakeService.resume(this)
            },
            onStateChanged = { listening ->
                btnScribeMic.text = if (listening) "⏹ Stop Scribe" else "🎙 Start Scribe"
            }
        )

        btnScribeMic.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestCorePermissions()
                return@setOnClickListener
            }
            val sm = scribeSpeech ?: return@setOnClickListener
            if (sm.isListening) sm.stopListening() else {
                ChotuWakeService.pause(this)
                sm.startListening(prefs.speechLang, prefs.sttMode)
            }
        }

        findViewById<Button>(R.id.btnScribeCopy).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Chotu Scribe", etScribe.text.toString()))
            Toast.makeText(this, "Copied to clipboard!", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnEnableIme).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        findViewById<Button>(R.id.btnPickIme).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }
    }

    private fun setupConfigTab() {
        btnPermSetup.setOnClickListener { requestCorePermissions() }
        btnOverlayPerm.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        btnEnableAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btnStartBubble).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                val svc = Intent(this, AssistantOverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc) else startService(svc)
                Toast.makeText(this, "Floating Mic Bubble started ✓", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<Button>(R.id.btnSetupModels).setOnClickListener {
            startActivity(Intent(this, ModelManagerActivity::class.java))
        }

        btnVoiceToggle.text = "Chotu-TTS Voice: ${prefs.selectedVoice}"
        tvTtsVoiceSub.text = "Test v0.3 voice (${prefs.selectedVoice})"
        btnVoiceToggle.setOnClickListener {
            prefs.selectedVoice = if (prefs.selectedVoice == "af_heart") "am_michael" else "af_heart"
            btnVoiceToggle.text = "Chotu-TTS Voice: ${prefs.selectedVoice}"
            tvTtsVoiceSub.text = "Test v0.3 voice (${prefs.selectedVoice})"
        }

        val cbAutoSend = findViewById<CheckBox>(R.id.cbAutoSend)
        val cbWisprClean = findViewById<CheckBox>(R.id.cbWisprClean)
        cbAutoSend.isChecked = prefs.whatsappAutoSend
        cbWisprClean.isChecked = prefs.wisprCleanupEnabled
        cbAutoSend.setOnCheckedChangeListener { _, c -> prefs.whatsappAutoSend = c }
        cbWisprClean.setOnCheckedChangeListener { _, c -> prefs.wisprCleanupEnabled = c }
    }

    override fun onResume() {
        super.onResume()
        refreshStatusBadges()
    }

    private fun refreshStatusBadges() {
        val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        btnPermSetup.text = if (micOk) "1. Mic & Contacts ✓" else "1. Mic & Contacts Permission"
        btnOverlayPerm.text = if (Settings.canDrawOverlays(this)) "2. Overlay Popup ✓" else "2. Allow Overlay Popup ('Hey Chotu')"
        btnEnableAccessibility.text = if (ChotuAccessibilityService.isEnabled()) "3. WhatsApp Auto-Send ✓" else "3. WhatsApp Auto-Send (Accessibility)"

        if (liteRtEngine.isInitialized()) {
            tvGalleryLlmStatus.text = "Qwen3-0.6B Loaded ✓ (Mobile Actions ToolSet Active)"
            btnLlmStatusPill.text = "Edge LLM: Active ✓"
        } else if (liteRtEngine.isModelDownloaded()) {
            tvGalleryLlmStatus.text = "Qwen3-0.6B Downloaded ✓ — Tap 'Load Edge LLM' to activate!"
            btnLlmStatusPill.text = "Edge LLM: Ready"
        }
    }

    private fun updateModePills() {
        val sttLabel = when (prefs.sttMode) {
            "vosk" -> "STT: Offline Vosk"
            "google" -> "STT: Google"
            else -> "STT: Smart Auto"
        }
        btnSttModePill.text = sttLabel
        btnLangPill.text = "Lang: ${prefs.speechLang}"
    }

    private fun addAiBubble(badge: String, text: String, speakable: Boolean = false, isHindi: Boolean = false) {
        chatAdapter.addItem(ChatItem(isUser = false, badge = badge, text = text, speakable = speakable, isHindi = isHindi))
        scrollChatToBottom()
    }

    private fun scrollChatToBottom() {
        rvChat.post {
            if (chatAdapter.itemCount > 0) rvChat.smoothScrollToPosition(chatAdapter.itemCount - 1)
        }
    }

    private fun startOrbPulse() {
        orbAnimator?.cancel()
        orbAnimator = ObjectAnimator.ofPropertyValuesHolder(
            btnMainOrb,
            PropertyValuesHolder.ofFloat("scaleX", 1f, 1.15f),
            PropertyValuesHolder.ofFloat("scaleY", 1f, 1.15f)
        ).apply {
            duration = 550
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }

    private fun stopOrbPulse() {
        orbAnimator?.cancel()
        btnMainOrb.scaleX = 1f
        btnMainOrb.scaleY = 1f
    }

    private fun requestCorePermissions() {
        val list = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(list.toTypedArray())
    }

    override fun onDestroy() {
        orbAnimator?.cancel()
        assistantSpeech?.destroy()
        scribeSpeech?.destroy()
        liteRtEngine.close()
        super.onDestroy()
    }
}
