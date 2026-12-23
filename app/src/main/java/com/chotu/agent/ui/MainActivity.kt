package com.chotu.agent.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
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
import com.chotu.agent.agent.ChotuAgentBrain
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.stt.OfflineSpeechManager
import com.chotu.agent.stt.VoskModelManager
import com.chotu.agent.wake.ChotuWakeService
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var executor: AgentExecutor
    private lateinit var chatAdapter: ChatAdapter

    private var speechManager: OfflineSpeechManager? = null
    private var orbAnimator: ObjectAnimator? = null

    private lateinit var rvChat: RecyclerView
    private lateinit var tvNovaStatus: TextView
    private lateinit var tvLiveTranscript: TextView
    private lateinit var btnMainOrb: FrameLayout
    private lateinit var swWakeWord: Switch
    private lateinit var typeBar: View
    private lateinit var etCommand: EditText

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micOk = results[Manifest.permission.RECORD_AUDIO] == true
        if (!micOk) {
            Toast.makeText(this, "Microphone permission is required for Nova AI.", Toast.LENGTH_LONG).show()
        }
        updateStatusSubtitle()
    }

    private val voiceDialogLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty().trim()
            if (spoken.isNotEmpty()) {
                handleUserInput(spoken)
            }
        }
        if (prefs.wakeWordEnabled) ChotuWakeService.resume(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PrefsManager(this)
        executor = AgentExecutor(this)

        rvChat = findViewById(R.id.rvChat)
        tvNovaStatus = findViewById(R.id.tvNovaStatus)
        tvLiveTranscript = findViewById(R.id.tvLiveTranscript)
        btnMainOrb = findViewById(R.id.btnMainOrb)
        swWakeWord = findViewById(R.id.swWakeWord)
        typeBar = findViewById(R.id.typeBar)
        etCommand = findViewById(R.id.etCommand)

        setupChat()
        checkPreviousCrash()
        setupSpeech()
        setupControls()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestCorePermissions()
        } else if (prefs.wakeWordEnabled) {
            ChotuWakeService.start(this)
        }

        if (intent?.action == Intent.ACTION_ASSIST) {
            btnMainOrb.postDelayed({ toggleMic() }, 250)
        }
    }

    private fun checkPreviousCrash() {
        val crashFile = java.io.File(filesDir, "last_crash.txt")
        if (crashFile.exists()) {
            val trace = crashFile.readText().take(900)
            crashFile.delete()
            chatAdapter.addItem(
                ChatItem(
                    isUser = false,
                    badge = "DIAGNOSTIC LOG",
                    text = "Previous crash caught:\n$trace",
                    speakable = false
                )
            )
        }
    }

    private fun setupChat() {
        val welcome = mutableListOf(
            ChatItem(
                isUser = false,
                badge = "NOVA AI",
                text = "Hi! Tap the orb or say \"Hello Nova\".\nTry: \"Open WhatsApp\", \"Open flashlight\", \"Manu ko WhatsApp pe message bhej Hello\", or \"10 minute baad yaad dilana pani pina hai\".",
                speakable = true
            )
        )
        chatAdapter = ChatAdapter(welcome) { item ->
            (application as ChotuApplication).ttsManager.speak(item.text, prefs.selectedVoice, item.isHindi)
        }
        rvChat.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        rvChat.adapter = chatAdapter
    }

    private fun setupSpeech() {
        speechManager = OfflineSpeechManager(
            context = this,
            onPartial = { p ->
                tvLiveTranscript.setTextColor(Color.parseColor("#38BDF8"))
                tvLiveTranscript.text = p
            },
            onFinal = { cmd ->
                tvLiveTranscript.setTextColor(Color.parseColor("#94A3B8"))
                tvLiveTranscript.text = "Speak naturally in English or Hindi"
                handleUserInput(cmd)
                if (prefs.wakeWordEnabled) ChotuWakeService.resume(this)
            },
            onRmsChanged = {},
            onError = { err ->
                tvLiveTranscript.setTextColor(Color.parseColor("#EF4444"))
                tvLiveTranscript.text = err
                if (prefs.wakeWordEnabled) ChotuWakeService.resume(this)
            },
            onStateChanged = { listening ->
                if (listening) {
                    btnMainOrb.setBackgroundResource(R.drawable.bg_orb_active)
                    startOrbPulse()
                    tvLiveTranscript.setTextColor(Color.parseColor("#F87171"))
                    tvLiveTranscript.text = "Listening... speak now"
                } else {
                    btnMainOrb.setBackgroundResource(R.drawable.bg_orb_glow)
                    stopOrbPulse()
                }
            },
            onFallbackDialog = {
                try {
                    val intent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, prefs.speechLang)
                        putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Speak to Nova AI")
                    }
                    voiceDialogLauncher.launch(intent)
                } catch (_: Throwable) {
                    tvLiveTranscript.text = "Voice input unavailable on this device. Tap ⌨ to type."
                }
            }
        )
    }

    private fun setupControls() {
        swWakeWord.isChecked = prefs.wakeWordEnabled
        swWakeWord.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    swWakeWord.isChecked = false
                    requestCorePermissions()
                    return@setOnCheckedChangeListener
                }
                prefs.wakeWordEnabled = true
                ChotuWakeService.start(this)
                Toast.makeText(this, "Background 'Hello Nova' active ✓", Toast.LENGTH_SHORT).show()
            } else {
                prefs.wakeWordEnabled = false
                ChotuWakeService.stop(this)
            }
            updateStatusSubtitle()
        }

        findViewById<TextView>(R.id.btnOpenSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        btnMainOrb.setOnClickListener { toggleMic() }

        findViewById<TextView>(R.id.btnToggleType).setOnClickListener {
            typeBar.visibility = if (typeBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        findViewById<TextView>(R.id.btnSendText).setOnClickListener { sendTyped() }
        etCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendTyped()
                true
            } else false
        }
    }

    private fun toggleMic() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestCorePermissions()
            return
        }
        val sm = speechManager ?: return
        if (sm.isListening) {
            sm.stopListening()
        } else {
            ChotuWakeService.pause(this)
            sm.startListening(prefs.speechLang, prefs.sttMode)
        }
    }

    private fun sendTyped() {
        val txt = etCommand.text.toString().trim()
        if (txt.isEmpty()) return
        etCommand.setText("")
        handleUserInput(txt)
    }

    private fun handleUserInput(raw: String) {
        chatAdapter.addItem(ChatItem(isUser = true, badge = "", text = raw))
        scrollToBottom()

        val plan = ChotuAgentBrain.processPlan(raw)
        val first = plan.first()
        val isFallback = plan.size == 1 && first.action is AgentAction.SpeakReply &&
            (first.replyText.startsWith("I heard:") || first.replyText.startsWith("मैंने सुना:"))

        val app = application as ChotuApplication
        if (isFallback && app.liteRtEngine.isInitialized()) {
            askEdgeLlm(raw)
            return
        }

        val summaries = ArrayList<String>()
        var lastSpoken = first.replyText
        var isHindi = first.replyIsHindi

        for (step in plan) {
            val exec = executor.execute(step.action, prefs.whatsappAutoSend)
            val txt = when {
                exec != null && (step.action is AgentAction.CheckBattery ||
                    step.action is AgentAction.ScreenAction ||
                    step.action is AgentAction.ListScheduledTasks ||
                    step.action is AgentAction.ScheduleTask) -> exec
                exec != null && step.action !is AgentAction.SpeakReply -> "${step.replyText} ($exec)"
                else -> step.replyText
            }
            summaries.add(txt)
            lastSpoken = if (exec != null && (step.action is AgentAction.CheckBattery || step.action is AgentAction.ScreenAction || step.action is AgentAction.ListScheduledTasks)) exec else step.replyText
            isHindi = step.replyIsHindi
        }

        val combined = summaries.joinToString("\n")
        chatAdapter.addItem(ChatItem(isUser = false, badge = "NOVA AGENT", text = combined, speakable = true, isHindi = isHindi))
        scrollToBottom()

        if (prefs.autoSpeakReplies) {
            app.ttsManager.speak(if (plan.size > 1) combined else lastSpoken, prefs.selectedVoice, isHindi)
        }
    }

    private fun askEdgeLlm(prompt: String) {
        val app = application as ChotuApplication
        chatAdapter.addItem(ChatItem(isUser = false, badge = "NOVA EDGE AI", text = "Thinking...", speakable = true))
        scrollToBottom()

        val sb = StringBuilder()
        lifecycleScope.launch {
            app.liteRtEngine.streamPrompt(prompt)
                .catch { e ->
                    chatAdapter.updateLastAiText("Edge AI error: ${e.message}")
                }
                .collect { chunk ->
                    sb.append(chunk)
                    chatAdapter.updateLastAiText(sb.toString())
                    scrollToBottom()
                }
            val finalStr = sb.toString().trim()
            if (finalStr.isNotEmpty() && prefs.autoSpeakReplies) {
                app.ttsManager.speak(finalStr, prefs.selectedVoice, false)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatusSubtitle()
    }

    private fun updateStatusSubtitle() {
        val app = application as ChotuApplication
        val llm = if (app.liteRtEngine.isInitialized()) "Edge LLM Active" else "Fast Agent"
        val wake = if (prefs.wakeWordEnabled) "Listening for 'Hello Nova'" else "Tap orb to speak"
        tvNovaStatus.text = "$wake • $llm"
    }

    private fun scrollToBottom() {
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
        speechManager?.destroy()
        super.onDestroy()
    }
}
