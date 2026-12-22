package com.chotu.agent.data

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("chotu_prefs", Context.MODE_PRIVATE)

    var selectedVoice: String
        get() = prefs.getString("selected_voice", "af_heart") ?: "af_heart"
        set(value) = prefs.edit().putString("selected_voice", value).apply()

    var speechLang: String
        get() = prefs.getString("speech_lang", "en-IN") ?: "en-IN"
        set(value) = prefs.edit().putString("speech_lang", value).apply()

    var useSystemSpeech: Boolean
        get() = prefs.getBoolean("use_system_speech", false)
        set(value) = prefs.edit().putBoolean("use_system_speech", value).apply()

    var whatsappAutoSend: Boolean
        get() = prefs.getBoolean("whatsapp_auto_send", true)
        set(value) = prefs.edit().putBoolean("whatsapp_auto_send", value).apply()

    var wisprCleanupEnabled: Boolean
        get() = prefs.getBoolean("wispr_cleanup_enabled", true)
        set(value) = prefs.edit().putBoolean("wispr_cleanup_enabled", value).apply()

    var autoSpeakReplies: Boolean
        get() = prefs.getBoolean("auto_speak_replies", true)
        set(value) = prefs.edit().putBoolean("auto_speak_replies", value).apply()

    var whisperModelDownloaded: Boolean
        get() = prefs.getBoolean("whisper_model_downloaded", false)
        set(value) = prefs.edit().putBoolean("whisper_model_downloaded", value).apply()

    var llmModelDownloaded: Boolean
        get() = prefs.getBoolean("llm_model_downloaded", false)
        set(value) = prefs.edit().putBoolean("llm_model_downloaded", value).apply()
}
