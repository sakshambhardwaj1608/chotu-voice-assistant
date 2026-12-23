package com.chotu.agent

import android.app.Application
import android.util.Log
import com.chotu.agent.tts.HybridTtsManager
import java.io.File

class ChotuApplication : Application() {

    lateinit var ttsManager: HybridTtsManager
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        ttsManager = HybridTtsManager(this)

        // Clean up any leftover heavy Qwen3 / LiteRT models from previous versions
        try {
            File(filesDir, "litert_models").deleteRecursively()
            File(filesDir, ".llm_autoload_guard").delete()
        } catch (_: Exception) {}
    }

    private fun installCrashRecorder() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val trace = Log.getStackTraceString(throwable)
                File(filesDir, "last_crash.txt").writeText(trace)
            } catch (_: Exception) {}
            prev?.uncaughtException(thread, throwable)
        }
    }
}
