package com.chotu.agent.llm

import android.content.Context
import android.util.Log
import com.chotu.agent.agent.AgentAction
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.data.NotesStorage
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Google AI Edge Gallery Mobile Actions ToolSet exposed to LiteRT-LM on-device LLMs.
 */
class ChotuMobileActionsToolSet(
    private val context: Context,
    private val executor: AgentExecutor,
    private val autoSendWhatsApp: Boolean
) : ToolSet {

    @Tool(description = "Open any installed Android application by name such as WhatsApp, YouTube, Instagram, Chrome, or Settings")
    fun openApp(@ToolParam(description = "Application name, e.g. WhatsApp or YouTube") appName: String): String {
        return executor.execute(AgentAction.OpenApp(appName), autoSendWhatsApp) ?: "Opened $appName"
    }

    @Tool(description = "Turn the phone flashlight or torch on or off")
    fun toggleFlashlight(@ToolParam(description = "true to turn on, false to turn off") enable: Boolean): String {
        return executor.execute(AgentAction.ToggleFlashlight(enable), autoSendWhatsApp) ?: "Done"
    }

    @Tool(description = "Send a WhatsApp message to a contact name")
    fun sendWhatsAppMessage(
        @ToolParam(description = "Contact name in phonebook") contactName: String,
        @ToolParam(description = "Message body to send") message: String
    ): String {
        return executor.execute(AgentAction.SendWhatsApp(contactName, message), autoSendWhatsApp) ?: "Queued WhatsApp"
    }

    @Tool(description = "Search the web on Google")
    fun webSearch(@ToolParam(description = "Search query") query: String): String {
        return executor.execute(AgentAction.WebSearch(query), autoSendWhatsApp) ?: "Searching"
    }

    @Tool(description = "Save a short offline note or reminder")
    fun saveNote(@ToolParam(description = "Note content") content: String): String {
        NotesStorage.addNote(context, content)
        return "Saved note: $content"
    }

    @Tool(description = "Get current device battery percentage")
    fun getBatteryLevel(): String {
        return executor.execute(AgentAction.CheckBattery, autoSendWhatsApp) ?: "Unknown"
    }
}

/**
 * Google AI Edge LiteRT-LM on-device LLM runtime (same engine powering Google AI Edge Gallery).
 */
class LiteRtAgentEngine(private val context: Context) {

    companion object {
        const val QWEN3_FILENAME = "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm"
        const val QWEN3_URL = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm"
    }

    private var engine: Engine? = null
    private var conversation: Conversation? = null

    fun modelFile(): File {
        val dir = File(context.filesDir, "litert_models").apply { mkdirs() }
        return File(dir, QWEN3_FILENAME)
    }

    fun isModelDownloaded(): Boolean {
        val f = modelFile()
        return f.exists() && f.length() > 50_000_000L
    }

    fun isInitialized(): Boolean = engine != null && conversation != null

    suspend fun initialize(executor: AgentExecutor, autoSendWhatsApp: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                if (isInitialized()) return@withContext Result.success(Unit)
                val f = modelFile()
                if (!isModelDownloaded()) {
                    return@withContext Result.failure(IllegalStateException("Qwen3-0.6B model not downloaded yet"))
                }
                Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
                val config = EngineConfig(
                    modelPath = f.absolutePath,
                    backend = Backend.CPU(),
                    cacheDir = context.cacheDir.absolutePath
                )
                val eng = Engine(config)
                eng.initialize()
                val conv = eng.createConversation(
                    ConversationConfig(
                        tools = listOf(tool(ChotuMobileActionsToolSet(context, executor, autoSendWhatsApp))),
                        samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.7)
                    )
                )
                engine = eng
                conversation = conv
                Result.success(Unit)
            } catch (t: Throwable) {
                Log.e("LiteRtAgentEngine", "LiteRT-LM init failed", t)
                Result.failure(t)
            }
        }

    fun streamPrompt(prompt: String): Flow<String> = flow {
        val conv = conversation ?: throw IllegalStateException("LiteRT-LM not initialized")
        conv.sendMessageAsync(prompt).collect { msg ->
            val chunk = msg.toString()
            if (chunk.isNotEmpty()) {
                emit(chunk)
            }
        }
    }

    fun close() {
        try { conversation?.close() } catch (_: Exception) {}
        try { engine?.close() } catch (_: Exception) {}
        conversation = null
        engine = null
    }
}
