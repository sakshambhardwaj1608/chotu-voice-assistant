package com.chotu.agent.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.agent.AgentAction
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.agent.ChotuAccessibilityService
import com.chotu.agent.agent.ChotuAgentBrain
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.overlay.AssistantOverlayService
import com.chotu.agent.stt.OfflineSpeechManager
import com.chotu.agent.stt.VoskModelManager
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var executor: AgentExecutor
    private var speechManager: OfflineSpeechManager? = null

    private lateinit var tvChatLog: TextView
    private lateinit var scrollLog: ScrollView
    private lateinit var etCommand: EditText
    private lateinit var btnMainMic: Button
    private lateinit var btnVoiceToggle: Button
    private lateinit var btnMainLang: Button
    private lateinit var btnEnableAccessibility: Button
    private lateinit var btnPermSetup: Button

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true
        appendLog("System", if (micGranted) "Mic & Contacts permissions granted ✓" else "Mic permission is required for voice.")
        refreshStatusBadges()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PrefsManager(this)
        executor = AgentExecutor(this)

        tvChatLog = findViewById(R.id.tvChatLog)
        scrollLog = findViewById(R.id.scrollLog)
        etCommand = findViewById(R.id.etCommand)
        btnMainMic = findViewById(R.id.btnMainMic)
        btnVoiceToggle = findViewById(R.id.btnVoiceToggle)
        btnMainLang = findViewById(R.id.btnMainLang)
        btnEnableAccessibility = findViewById(R.id.btnEnableAccessibility)
        btnPermSetup = findViewById(R.id.btnPermSetup)

        val cbAutoSend = findViewById<CheckBox>(R.id.cbAutoSend)
        val cbWisprClean = findViewById<CheckBox>(R.id.cbWisprClean)
        cbAutoSend.isChecked = prefs.whatsappAutoSend
        cbWisprClean.isChecked = prefs.wisprCleanupEnabled

        cbAutoSend.setOnCheckedChangeListener { _, checked -> prefs.whatsappAutoSend = checked }
        cbWisprClean.setOnCheckedChangeListener { _, checked -> prefs.wisprCleanupEnabled = checked }

        updateVoiceLabel()
        updateLangLabel()

        // Pre-unpack offline Vosk Indian English model in background
        lifecycleScope.launch {
            val model = VoskModelManager.getModel(this@MainActivity, prefs.speechLang)
            if (model != null) {
                appendLog("Offline STT", "Vosk Indian English voice model ready ✓ (100% offline)")
            }
        }

        // Automatically ask for Mic + Contacts on first launch if not granted
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestCorePermissions()
        }

        speechManager = OfflineSpeechManager(
            context = this,
            onPartial = { partial ->
                etCommand.setText(partial)
                etCommand.setSelection(partial.length)
            },
            onFinal = { raw ->
                etCommand.setText("")
                runAgentCommand(raw)
            },
            onRmsChanged = {},
            onError = { err -> appendLog("Mic", err) },
            onStateChanged = { listening ->
                if (listening) {
                    btnMainMic.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#EF4444"))
                    btnMainMic.text = "⏹"
                } else {
                    btnMainMic.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#00D4FF"))
                    btnMainMic.text = "🎙"
                }
            }
        )

        btnPermSetup.setOnClickListener { requestCorePermissions() }

        findViewById<Button>(R.id.btnEnableIme).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            Toast.makeText(
                this,
                "Enable 'Chotu Voice Keyboard (Wispr Flow)', then switch to it in any app.",
                Toast.LENGTH_LONG
            ).show()
        }

        btnEnableAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(
                this,
                "Enable 'Chotu AI WhatsApp & Agent' for automatic WhatsApp Send.",
                Toast.LENGTH_LONG
            ).show()
        }

        findViewById<Button>(R.id.btnStartBubble).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                val svc = Intent(this, AssistantOverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc) else startService(svc)
                appendLog("System", "Floating Chotu Bubble started ✓")
            }
        }

        findViewById<Button>(R.id.btnModels).setOnClickListener {
            startActivity(Intent(this, ModelManagerActivity::class.java))
        }

        findViewById<Button>(R.id.btnNotes).setOnClickListener {
            startActivity(Intent(this, NotesActivity::class.java))
        }

        btnVoiceToggle.setOnClickListener {
            prefs.selectedVoice = if (prefs.selectedVoice == "af_heart") "am_michael" else "af_heart"
            updateVoiceLabel()
        }

        findViewById<Button>(R.id.btnTestChotuTts).setOnClickListener {
            val sample = "Hello! I am Chotu TTS version zero point three, running completely offline on your Android phone."
            appendLog("Chotu-TTS", "Synthesizing with ${prefs.selectedVoice}...")
            (application as ChotuApplication).ttsManager.speak(
                text = sample,
                voiceName = prefs.selectedVoice,
                preferHindi = false
            ) { statusMsg ->
                runOnUiThread { appendLog("Audio", statusMsg) }
            }
        }

        // Tap cycles Vosk Offline <-> System Speech; Long-tap cycles language
        btnMainLang.setOnClickListener {
            prefs.useSystemSpeech = !prefs.useSystemSpeech
            updateLangLabel()
            val mode = if (prefs.useSystemSpeech) "System/Google Speech" else "100% Offline Vosk"
            appendLog("STT", "Switched to $mode")
        }
        btnMainLang.setOnLongClickListener {
            prefs.speechLang = when (prefs.speechLang) {
                "en-IN" -> "hi-IN"
                "hi-IN" -> "en-US"
                else -> "en-IN"
            }
            updateLangLabel()
            true
        }

        findViewById<Button>(R.id.btnSendText).setOnClickListener {
            val txt = etCommand.text.toString().trim()
            if (txt.isNotEmpty()) {
                etCommand.setText("")
                runAgentCommand(txt)
            }
        }

        etCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                val txt = etCommand.text.toString().trim()
                if (txt.isNotEmpty()) {
                    etCommand.setText("")
                    runAgentCommand(txt)
                }
                true
            } else false
        }

        btnMainMic.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestCorePermissions()
                return@setOnClickListener
            }
            val sm = speechManager ?: return@setOnClickListener
            if (sm.isListening) sm.stopListening() else {
                sm.startListening(prefs.speechLang, useSystemEngine = prefs.useSystemSpeech)
            }
        }

        findViewById<Button>(R.id.chipWa).setOnClickListener {
            runAgentCommand("Manu ko WhatsApp pe message bhej Hello bhai, kya haal hai")
        }
        findViewById<Button>(R.id.chipYt).setOnClickListener {
            runAgentCommand("YouTube pe lo-fi music chalao")
        }
        findViewById<Button>(R.id.chipMaps).setOnClickListener {
            runAgentCommand("Maps pe nearest petrol pump dikhao")
        }
        findViewById<Button>(R.id.chipNote).setOnClickListener {
            runAgentCommand("Note likho call Manu at 5 pm")
        }
        findViewById<Button>(R.id.chipBattery).setOnClickListener {
            runAgentCommand("Battery kitni hai")
        }

        if (intent?.action == Intent.ACTION_ASSIST) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
            ) {
                btnMainMic.postDelayed({
                    speechManager?.startListening(prefs.speechLang, useSystemEngine = prefs.useSystemSpeech)
                }, 250)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatusBadges()
    }

    private fun refreshStatusBadges() {
        val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        btnPermSetup.text = if (micOk) "1. Permissions ✓" else "1. Permissions"
        btnEnableAccessibility.text = if (ChotuAccessibilityService.isEnabled()) "3. WhatsApp Agent ✓" else "3. WhatsApp Agent"
    }

    private fun runAgentCommand(raw: String) {
        appendLog("You", raw)
        val result = ChotuAgentBrain.process(raw)
        val execDetails = executor.execute(result.action, prefs.whatsappAutoSend)
        val speechResponse = if (execDetails != null && (result.action is AgentAction.CheckBattery || result.action is AgentAction.ScreenAction)) {
            execDetails
        } else {
            result.replyText
        }
        val display = if (execDetails != null && execDetails != speechResponse) "$speechResponse ($execDetails)" else speechResponse
        appendLog("Chotu", display)
        if (prefs.autoSpeakReplies) {
            (application as ChotuApplication).ttsManager.speak(
                text = speechResponse,
                voiceName = prefs.selectedVoice,
                preferHindi = result.replyIsHindi
            )
        }
    }

    private fun appendLog(who: String, text: String) {
        val current = tvChatLog.text.toString()
        tvChatLog.text = "$current\n\n[$who] $text"
        scrollLog.post { scrollLog.fullScroll(ScrollView.FOCUS_DOWN) }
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

    private fun updateVoiceLabel() {
        btnVoiceToggle.text = "Voice: ${prefs.selectedVoice}"
    }

    private fun updateLangLabel() {
        val engine = if (prefs.useSystemSpeech) "Sys" else "Vosk"
        val shortLang = when (prefs.speechLang) {
            "hi-IN" -> "HI"
            "en-US" -> "US"
            else -> "IN"
        }
        btnMainLang.text = "STT: $engine/$shortLang"
    }

    override fun onDestroy() {
        speechManager?.destroy()
        super.onDestroy()
    }
}
