package com.chotu.agent.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.chotu.agent.R
import com.chotu.agent.agent.ChotuAccessibilityService
import com.chotu.agent.data.PrefsManager

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var btnPerms: Button
    private lateinit var btnOverlay: Button
    private lateinit var btnAccessibility: Button

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = PrefsManager(this)

        btnPerms = findViewById(R.id.btnSetPerms)
        btnOverlay = findViewById(R.id.btnSetOverlay)
        btnAccessibility = findViewById(R.id.btnSetAccessibility)

        btnPerms.setOnClickListener {
            val list = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) list.add(Manifest.permission.POST_NOTIFICATIONS)
            permLauncher.launch(list.toTypedArray())
        }
        btnOverlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btnSetKeyboard).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        findViewById<Button>(R.id.btnSetModels).setOnClickListener {
            startActivity(Intent(this, ModelManagerActivity::class.java))
        }
        findViewById<Button>(R.id.btnSetTasks).setOnClickListener {
            startActivity(Intent(this, NotesActivity::class.java))
        }

        val btnStt = findViewById<Button>(R.id.btnSetSttMode)
        val btnLang = findViewById<Button>(R.id.btnSetLang)
        val btnVoice = findViewById<Button>(R.id.btnSetVoice)

        fun updateLabels() {
            btnStt.text = "Speech Engine: ${prefs.sttMode.uppercase()}"
            btnLang.text = "Language: ${prefs.speechLang}"
            btnVoice.text = "Chotu-TTS Voice: ${prefs.selectedVoice}"
        }
        updateLabels()

        btnStt.setOnClickListener {
            prefs.sttMode = when (prefs.sttMode) {
                "auto" -> "vosk"
                "vosk" -> "google"
                else -> "auto"
            }
            updateLabels()
        }
        btnLang.setOnClickListener {
            prefs.speechLang = when (prefs.speechLang) {
                "en-IN" -> "hi-IN"
                "hi-IN" -> "en-US"
                else -> "en-IN"
            }
            updateLabels()
        }
        btnVoice.setOnClickListener {
            prefs.selectedVoice = if (prefs.selectedVoice == "af_heart") "am_michael" else "af_heart"
            updateLabels()
        }

        val cbAuto = findViewById<CheckBox>(R.id.cbSetAutoSend)
        cbAuto.isChecked = prefs.whatsappAutoSend
        cbAuto.setOnCheckedChangeListener { _, checked -> prefs.whatsappAutoSend = checked }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        btnPerms.text = if (micOk) "Mic & Contacts Permission ✓" else "Mic & Contacts Permission"
        btnOverlay.text = if (Settings.canDrawOverlays(this)) "Allow Overlay Popup ✓" else "Allow Overlay Popup (For 'Hello Nova')"
        btnAccessibility.text = if (ChotuAccessibilityService.isEnabled()) "WhatsApp Auto-Send ✓" else "WhatsApp Auto-Send (Accessibility)"
    }
}
