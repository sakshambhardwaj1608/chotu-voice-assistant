package com.chotu.agent.ui

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.llm.ModelDownloadService
import com.chotu.agent.stt.VoskModelManager
import kotlinx.coroutines.launch

class ModelManagerActivity : AppCompatActivity() {

    private lateinit var btnQwen: Button
    private lateinit var pbQwen: ProgressBar
    private lateinit var btnHindi: Button
    private lateinit var pbHindi: ProgressBar

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val key = intent.getStringExtra(ModelDownloadService.EXTRA_MODEL_KEY) ?: return
            val progress = intent.getIntExtra(ModelDownloadService.EXTRA_PROGRESS, 0)
            val status = intent.getStringExtra(ModelDownloadService.EXTRA_STATUS).orEmpty()
            val done = intent.getBooleanExtra(ModelDownloadService.EXTRA_DONE, false)
            val err = intent.getStringExtra(ModelDownloadService.EXTRA_ERROR)

            if (key == ModelDownloadService.KEY_QWEN) {
                if (err != null) {
                    pbQwen.visibility = View.GONE
                    btnQwen.isEnabled = true
                    btnQwen.text = "Retry Qwen3-0.6B"
                    Toast.makeText(this@ModelManagerActivity, status, Toast.LENGTH_LONG).show()
                } else if (done) {
                    pbQwen.visibility = View.GONE
                    btnQwen.isEnabled = true
                    btnQwen.text = status
                } else {
                    pbQwen.visibility = View.VISIBLE
                    pbQwen.progress = progress
                    btnQwen.isEnabled = false
                    btnQwen.text = status
                }
            } else if (key == ModelDownloadService.KEY_HINDI_STT) {
                if (err != null) {
                    pbHindi.visibility = View.GONE
                    btnHindi.isEnabled = true
                    btnHindi.text = "Retry Hindi STT"
                    Toast.makeText(this@ModelManagerActivity, status, Toast.LENGTH_LONG).show()
                } else if (done) {
                    pbHindi.visibility = View.GONE
                    btnHindi.isEnabled = false
                    btnHindi.text = status
                } else {
                    pbHindi.visibility = View.VISIBLE
                    pbHindi.progress = progress
                    btnHindi.isEnabled = false
                    btnHindi.text = status
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_model_manager)

        val tvRam = findViewById<TextView>(R.id.tvDeviceRamInfo)
        val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        val availGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0)
        tvRam.text = String.format("Device RAM: %.1f GB total (%.1f GB free)", totalGb, availGb)

        btnQwen = findViewById(R.id.btnDownloadQwen)
        pbQwen = findViewById(R.id.pbQwen)
        btnHindi = findViewById(R.id.btnDownloadWhisper)
        pbHindi = findViewById(R.id.pbWhisper)

        syncButtonStates()

        btnQwen.setOnClickListener {
            val app = application as ChotuApplication
            if (app.liteRtEngine.isInitialized()) {
                Toast.makeText(this, "Qwen3-0.6B is already downloaded and loaded ✓", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (app.liteRtEngine.isModelDownloaded()) {
                btnQwen.isEnabled = false
                btnQwen.text = "Loading Qwen3-0.6B into memory..."
                lifecycleScope.launch {
                    val res = app.liteRtEngine.initialize(AgentExecutor(this@ModelManagerActivity), PrefsManager(this@ModelManagerActivity).whatsappAutoSend)
                    btnQwen.isEnabled = true
                    btnQwen.text = if (res.isSuccess) "Qwen3-0.6B Downloaded & Loaded ✓" else "Load failed — tap to retry"
                }
                return@setOnClickListener
            }
            // Start background download service so it continues even if user closes UI!
            ModelDownloadService.startDownload(this, ModelDownloadService.KEY_QWEN)
            pbQwen.visibility = View.VISIBLE
            btnQwen.isEnabled = false
            btnQwen.text = "Downloading in background..."
        }

        btnHindi.setOnClickListener {
            if (VoskModelManager.isHindiDownloaded(this)) {
                Toast.makeText(this, "Offline Hindi STT is already active ✓", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            ModelDownloadService.startDownload(this, ModelDownloadService.KEY_HINDI_STT)
            pbHindi.visibility = View.VISIBLE
            btnHindi.isEnabled = false
            btnHindi.text = "Downloading in background..."
        }

        findViewById<Button>(R.id.btnOpenAndroidOfflinePacks).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
    }

    private fun syncButtonStates() {
        val app = application as ChotuApplication
        when {
            ModelDownloadService.activeDownloadKey == ModelDownloadService.KEY_QWEN -> {
                pbQwen.visibility = View.VISIBLE
                pbQwen.progress = ModelDownloadService.lastProgress
                btnQwen.isEnabled = false
                btnQwen.text = ModelDownloadService.lastStatus.ifEmpty { "Downloading in background..." }
            }
            app.liteRtEngine.isInitialized() -> {
                pbQwen.visibility = View.GONE
                btnQwen.isEnabled = true
                btnQwen.text = "Qwen3-0.6B Downloaded & Loaded ✓"
            }
            app.liteRtEngine.isModelDownloaded() -> {
                pbQwen.visibility = View.GONE
                btnQwen.isEnabled = true
                btnQwen.text = "Downloaded ✓ (Tap to Load)"
            }
        }

        if (ModelDownloadService.activeDownloadKey == ModelDownloadService.KEY_HINDI_STT) {
            pbHindi.visibility = View.VISIBLE
            pbHindi.progress = ModelDownloadService.lastProgress
            btnHindi.isEnabled = false
            btnHindi.text = ModelDownloadService.lastStatus.ifEmpty { "Downloading in background..." }
        } else if (VoskModelManager.isHindiDownloaded(this)) {
            pbHindi.visibility = View.GONE
            btnHindi.isEnabled = false
            btnHindi.text = "Offline Hindi STT Active ✓"
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(ModelDownloadService.ACTION_PROGRESS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        syncButtonStates()
    }

    override fun onStop() {
        try { unregisterReceiver(receiver) } catch (_: Exception) {}
        super.onStop()
    }
}
