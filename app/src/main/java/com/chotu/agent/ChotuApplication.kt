package com.chotu.agent

import android.app.Application
import android.util.Log
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.llm.LiteRtAgentEngine
import com.chotu.agent.tts.HybridTtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class ChotuApplication : Application() {

    lateinit var ttsManager: HybridTtsManager
        private set

    lateinit var liteRtEngine: LiteRtAgentEngine
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        ttsManager = HybridTtsManager(this)
        liteRtEngine = LiteRtAgentEngine(this)

        // Crash-loop guard: if previous Edge LLM auto-load crashed natively, skip auto-load
        val guardFile = File(filesDir, ".llm_autoload_guard")
        if (liteRtEngine.isModelDownloaded() && !liteRtEngine.isInitialized() && !guardFile.exists()) {
            appScope.launch {
                try {
                    guardFile.writeText("loading")
                    val prefs = PrefsManager(this@ChotuApplication)
                    val res = liteRtEngine.initialize(AgentExecutor(this@ChotuApplication), prefs.whatsappAutoSend)
                    if (res.isSuccess) {
                        guardFile.delete()
                    }
                } catch (t: Throwable) {
                    Log.e("ChotuApplication", "LLM auto-load failed", t)
                }
            }
        }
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
