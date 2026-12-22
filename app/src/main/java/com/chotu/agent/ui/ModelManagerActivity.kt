package com.chotu.agent.ui

import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.chotu.agent.R
import com.chotu.agent.data.PrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class ModelManagerActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_model_manager)
        prefs = PrefsManager(this)

        val tvRam = findViewById<TextView>(R.id.tvDeviceRamInfo)
        val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        val availGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0)
        tvRam.text = String.format("Device RAM: %.1f GB total (%.1f GB free)", totalGb, availGb)

        val modelsDir = File(filesDir, "models").apply { mkdirs() }
        val whisperFile = File(modelsDir, "whisper-tiny-encoder.int8.onnx")
        val gemmaFile = File(modelsDir, "functiongemma-270m-q4.gguf")

        val btnWhisper = findViewById<Button>(R.id.btnDownloadWhisper)
        val pbWhisper = findViewById<ProgressBar>(R.id.pbWhisper)
        val btnGemma = findViewById<Button>(R.id.btnDownloadGemma)
        val pbGemma = findViewById<ProgressBar>(R.id.pbGemma)

        if (whisperFile.exists() && whisperFile.length() > 1_000_000) {
            btnWhisper.text = "Whisper Tiny Downloaded ✓ (${whisperFile.length() / (1024 * 1024)} MB)"
        }
        if (gemmaFile.exists() && gemmaFile.length() > 10_000_000) {
            btnGemma.text = "FunctionGemma Downloaded ✓ (${gemmaFile.length() / (1024 * 1024)} MB)"
        }

        btnWhisper.setOnClickListener {
            downloadModel(
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/resolve/main/tiny-encoder.int8.onnx",
                dest = whisperFile,
                progressBar = pbWhisper,
                button = btnWhisper,
                doneLabel = "Whisper Tiny Downloaded ✓"
            ) {
                prefs.whisperModelDownloaded = true
            }
        }

        btnGemma.setOnClickListener {
            if (totalGb < 3.5) {
                Toast.makeText(
                    this,
                    "Notice: Your phone has <3.5 GB RAM. Built-in Chotu Intent Brain is recommended for best speed!",
                    Toast.LENGTH_LONG
                ).show()
            }
            downloadModel(
                url = "https://huggingface.co/unsloth/functiongemma-270m-it-GGUF/resolve/main/functiongemma-270m-it-Q4_K_M.gguf",
                dest = gemmaFile,
                progressBar = pbGemma,
                button = btnGemma,
                doneLabel = "FunctionGemma Downloaded ✓"
            ) {
                prefs.llmModelDownloaded = true
            }
        }

        findViewById<Button>(R.id.btnOpenAndroidOfflinePacks).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
    }

    private fun downloadModel(
        url: String,
        dest: File,
        progressBar: ProgressBar,
        button: Button,
        doneLabel: String,
        onSuccess: () -> Unit
    ) {
        button.isEnabled = false
        progressBar.visibility = View.VISIBLE
        progressBar.isIndeterminate = false
        progressBar.progress = 0

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val tmp = File(dest.parentFile, "${dest.name}.part")
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 15_000
                        readTimeout = 30_000
                    }
                    conn.connect()
                    if (conn.responseCode !in 200..299) {
                        return@withContext Result.failure<Unit>(RuntimeException("HTTP ${conn.responseCode}"))
                    }
                    val total = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(16 * 1024)
                            var downloaded = 0L
                            var read = input.read(buf)
                            while (read != -1) {
                                out.write(buf, 0, read)
                                downloaded += read
                                if (total > 0) {
                                    val pct = ((downloaded * 100L) / total).toInt()
                                    withContext(Dispatchers.Main) {
                                        progressBar.progress = pct
                                        button.text = "Downloading... $pct%"
                                    }
                                }
                                read = input.read(buf)
                            }
                        }
                    }
                    tmp.renameTo(dest)
                    Result.success(Unit)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            progressBar.visibility = View.GONE
            if (result.isSuccess) {
                onSuccess()
                button.text = "$doneLabel (${dest.length() / (1024 * 1024)} MB)"
                Toast.makeText(this@ModelManagerActivity, "$doneLabel!", Toast.LENGTH_SHORT).show()
            } else {
                button.isEnabled = true
                button.text = "Retry Download"
                Toast.makeText(
                    this@ModelManagerActivity,
                    "Download failed: ${result.exceptionOrNull()?.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
