package com.chotu.agent.llm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.data.PrefsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Background Foreground Service for downloading AI models (Qwen3-0.6B or Hindi Vosk).
 * Continues downloading even when the user leaves the screen or minimizes the app,
 * and automatically loads the Edge LLM as soon as download completes.
 */
class ModelDownloadService : Service() {

    companion object {
        const val ACTION_PROGRESS = "com.chotu.voiceai.MODEL_DOWNLOAD_PROGRESS"
        const val EXTRA_MODEL_KEY = "model_key"
        const val EXTRA_PROGRESS = "progress"
        const val EXTRA_STATUS = "status"
        const val EXTRA_DONE = "done"
        const val EXTRA_ERROR = "error"

        const val KEY_QWEN = "qwen3"
        const val KEY_HINDI_STT = "hindi_stt"

        @Volatile
        var activeDownloadKey: String? = null
            private set

        @Volatile
        var lastProgress: Int = 0
            private set

        @Volatile
        var lastStatus: String = ""
            private set

        fun startDownload(context: Context, key: String) {
            if (activeDownloadKey == key) return
            val i = Intent(context, ModelDownloadService::class.java).putExtra(EXTRA_MODEL_KEY, key)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channelId = "nova_download_channel"
    private val notifId = 303

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val key = intent?.getStringExtra(EXTRA_MODEL_KEY) ?: return START_NOT_STICKY
        if (activeDownloadKey == key) return START_NOT_STICKY

        activeDownloadKey = key
        lastProgress = 0
        lastStatus = "Starting download..."
        startForegroundSafe("Downloading AI Model...", 0, true)

        scope.launch {
            try {
                if (key == KEY_QWEN) {
                    downloadQwenAndAutoLoad()
                } else if (key == KEY_HINDI_STT) {
                    downloadHindiVosk()
                }
            } catch (t: Throwable) {
                Log.e("ModelDownloadService", "Download failed", t)
                broadcastState(key, 0, "Download failed: ${t.message}", done = false, error = t.message)
                updateNotification("Download failed: ${t.message}", 0, false)
            } finally {
                activeDownloadKey = null
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun downloadQwenAndAutoLoad() {
        val app = application as ChotuApplication
        val dest = app.liteRtEngine.modelFile()
        if (app.liteRtEngine.isModelDownloaded()) {
            broadcastState(KEY_QWEN, 100, "Loading Qwen3-0.6B...", done = false, error = null)
            val initRes = app.liteRtEngine.initialize(AgentExecutor(this), PrefsManager(this).whatsappAutoSend)
            val msg = if (initRes.isSuccess) "Qwen3-0.6B Downloaded & Loaded ✓" else "Downloaded (load failed: ${initRes.exceptionOrNull()?.message})"
            broadcastState(KEY_QWEN, 100, msg, done = true, error = null)
            updateNotification(msg, 100, false)
            return
        }

        streamToFile(LiteRtAgentEngine.QWEN3_URL, dest, KEY_QWEN, "Qwen3-0.6B")
        broadcastState(KEY_QWEN, 100, "Auto-loading Qwen3-0.6B...", done = false, error = null)
        updateNotification("Auto-loading Qwen3-0.6B...", 100, true)

        val initRes = app.liteRtEngine.initialize(AgentExecutor(this), PrefsManager(this).whatsappAutoSend)
        val finalMsg = if (initRes.isSuccess) {
            "Qwen3-0.6B Ready & Loaded ✓"
        } else {
            "Qwen3-0.6B Downloaded (load error: ${initRes.exceptionOrNull()?.message})"
        }
        broadcastState(KEY_QWEN, 100, finalMsg, done = true, error = null)
        updateNotification(finalMsg, 100, false)
    }

    private fun downloadHindiVosk() {
        val zipFile = File(cacheDir, "vosk-hi.zip")
        streamToFile(
            "https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip",
            zipFile,
            KEY_HINDI_STT,
            "Hindi Voice Model"
        )
        broadcastState(KEY_HINDI_STT, 100, "Extracting Hindi model...", done = false, error = null)
        updateNotification("Extracting Hindi model...", 100, true)

        val targetDir = File(filesDir, "vosk_models/hi")
        targetDir.deleteRecursively()
        targetDir.mkdirs()

        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.substringAfter("/", entry.name)
                if (name.isNotEmpty()) {
                    val outFile = File(targetDir, name)
                    if (entry.isDirectory) outFile.mkdirs()
                    else {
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
        broadcastState(KEY_HINDI_STT, 100, "Offline Hindi STT Active ✓", done = true, error = null)
        updateNotification("Offline Hindi STT Ready ✓", 100, false)
    }

    private fun streamToFile(urlStr: String, dest: File, key: String, label: String) {
        val tmp = File(dest.parentFile, "${dest.name}.part")
        dest.parentFile?.mkdirs()
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 45_000
        }
        conn.connect()
        if (conn.responseCode !in 200..299) {
            throw RuntimeException("HTTP ${conn.responseCode}")
        }
        val total = conn.contentLengthLong
        var lastUiUpdateMs = 0L
        conn.inputStream.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(32 * 1024)
                var downloaded = 0L
                var read = input.read(buf)
                while (read != -1) {
                    out.write(buf, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    if (now - lastUiUpdateMs > 350L) {
                        lastUiUpdateMs = now
                        val pct = if (total > 0) ((downloaded * 100L) / total).toInt() else 0
                        val mb = downloaded / (1024 * 1024)
                        val status = "Downloading $label... $pct% ($mb MB)"
                        lastProgress = pct
                        lastStatus = status
                        broadcastState(key, pct, status, done = false, error = null)
                        updateNotification(status, pct, total <= 0)
                    }
                    read = input.read(buf)
                }
            }
        }
        if (dest.exists()) dest.delete()
        tmp.renameTo(dest)
    }

    private fun broadcastState(key: String, progress: Int, status: String, done: Boolean, error: String?) {
        sendBroadcast(Intent(ACTION_PROGRESS).apply {
            setPackage(packageName)
            putExtra(EXTRA_MODEL_KEY, key)
            putExtra(EXTRA_PROGRESS, progress)
            putExtra(EXTRA_STATUS, status)
            putExtra(EXTRA_DONE, done)
            if (error != null) putExtra(EXTRA_ERROR, error)
        })
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Nova Model Downloads", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String, progress: Int, indeterminate: Boolean): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder.setContentTitle("Nova AI")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_mic)
        if (progress in 0..99 || indeterminate) {
            builder.setProgress(100, progress, indeterminate)
        }
        return builder.build()
    }

    private fun startForegroundSafe(text: String, progress: Int, indeterminate: Boolean) {
        val notif = buildNotification(text, progress, indeterminate)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(notifId, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(notifId, notif)
        }
    }

    private fun updateNotification(text: String, progress: Int, indeterminate: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(notifId, buildNotification(text, progress, indeterminate))
    }
}
