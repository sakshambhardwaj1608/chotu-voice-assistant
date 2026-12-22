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
import com.chotu.agent.llm.LiteRtAgentEngine
import com.chotu.agent.stt.VoskModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

class ModelManagerActivity : AppCompatActivity() {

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

        val liteRt = LiteRtAgentEngine(this)
        val btnQwen = findViewById<Button>(R.id.btnDownloadQwen)
        val pbQwen = findViewById<ProgressBar>(R.id.pbQwen)

        if (liteRt.isModelDownloaded()) {
            btnQwen.text = "Qwen3-0.6B Downloaded ✓"
        }

        btnQwen.setOnClickListener {
            downloadFile(
                url = LiteRtAgentEngine.QWEN3_URL,
                dest = liteRt.modelFile(),
                button = btnQwen,
                progressBar = pbQwen,
                doneLabel = "Qwen3-0.6B Downloaded ✓"
            )
        }

        val btnHindi = findViewById<Button>(R.id.btnDownloadWhisper)
        val pbHindi = findViewById<ProgressBar>(R.id.pbWhisper)
        if (VoskModelManager.isHindiDownloaded(this)) {
            btnHindi.text = "Offline Hindi STT Active ✓"
        }
        btnHindi.setOnClickListener {
            downloadAndUnzipVoskHindi(btnHindi, pbHindi)
        }

        findViewById<Button>(R.id.btnOpenAndroidOfflinePacks).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
    }

    private fun downloadFile(
        url: String,
        dest: File,
        button: Button,
        progressBar: ProgressBar,
        doneLabel: String
    ) {
        button.isEnabled = false
        progressBar.visibility = View.VISIBLE
        progressBar.isIndeterminate = false
        progressBar.progress = 0

        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                try {
                    val tmp = File(dest.parentFile, "${dest.name}.part")
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 20_000
                        readTimeout = 45_000
                    }
                    conn.connect()
                    if (conn.responseCode !in 200..299) {
                        return@withContext Result.failure<Unit>(RuntimeException("HTTP ${conn.responseCode}"))
                    }
                    val total = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(32 * 1024)
                            var downloaded = 0L
                            var read = input.read(buf)
                            while (read != -1) {
                                out.write(buf, 0, read)
                                downloaded += read
                                if (total > 0) {
                                    val pct = ((downloaded * 100L) / total).toInt()
                                    withContext(Dispatchers.Main) {
                                        progressBar.progress = pct
                                        button.text = "Downloading... $pct% (${downloaded / (1024 * 1024)} MB)"
                                    }
                                }
                                read = input.read(buf)
                            }
                        }
                    }
                    if (dest.exists()) dest.delete()
                    tmp.renameTo(dest)
                    Result.success(Unit)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            progressBar.visibility = View.GONE
            if (res.isSuccess) {
                button.text = doneLabel
                Toast.makeText(this@ModelManagerActivity, "$doneLabel!", Toast.LENGTH_SHORT).show()
            } else {
                button.isEnabled = true
                button.text = "Retry Download"
                Toast.makeText(
                    this@ModelManagerActivity,
                    "Failed: ${res.exceptionOrNull()?.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun downloadAndUnzipVoskHindi(button: Button, progressBar: ProgressBar) {
        button.isEnabled = false
        progressBar.visibility = View.VISIBLE
        progressBar.isIndeterminate = false
        progressBar.progress = 0

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val zipFile = File(cacheDir, "vosk-hi.zip")
                    val conn = (URL("https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip")
                        .openConnection() as HttpURLConnection).apply {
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
                        zipFile.outputStream().use { out ->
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

                    withContext(Dispatchers.Main) {
                        progressBar.isIndeterminate = true
                        button.text = "Extracting Hindi model..."
                    }

                    val targetDir = File(filesDir, "vosk_models/hi")
                    targetDir.deleteRecursively()
                    targetDir.mkdirs()

                    ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val name = entry.name.substringAfter("/", entry.name)
                            if (name.isNotEmpty()) {
                                val outFile = File(targetDir, name)
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    outFile.outputStream().use { out -> zis.copyTo(out) }
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                    zipFile.delete()
                    File(targetDir, ".ready").writeText("ok")
                    Result.success(Unit)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            progressBar.visibility = View.GONE
            if (result.isSuccess) {
                button.text = "Offline Hindi STT Active ✓"
                Toast.makeText(this@ModelManagerActivity, "Offline Hindi STT ready!", Toast.LENGTH_SHORT).show()
            } else {
                button.isEnabled = true
                button.text = "Retry Hindi Download"
                Toast.makeText(
                    this@ModelManagerActivity,
                    "Failed: ${result.exceptionOrNull()?.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
