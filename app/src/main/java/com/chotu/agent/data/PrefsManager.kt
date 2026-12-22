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

    /** "auto" (Google/System with offline Vosk fallback), "vosk" (100% offline), "google" (system) */
    var sttMode: String
        get() = prefs.getString("stt_mode", "auto") ?: "auto"
        set(value) = prefs.edit().putString("stt_mode", value).apply()

    var wakeWordEnabled: Boolean
        get() = prefs.getBoolean("wake_word_enabled", false)
        set(value) = prefs.edit().putBoolean("wake_word_enabled", value).apply()

    var wakeNickname: String
        get() = prefs.getString("wake_nickname", "hey chotu") ?: "hey chotu"
        set(value) = prefs.edit().putString("wake_nickname", value).apply()

    var whatsappAutoSend: Boolean
        get() = prefs.getBoolean("whatsapp_auto_send", true)
        set(value) = prefs.edit().putBoolean("whatsapp_auto_send", value).apply()

    var wisprCleanupEnabled: Boolean
        get() = prefs.getBoolean("wispr_cleanup_enabled", true)
        set(value) = prefs.edit().putBoolean("wispr_cleanup_enabled", value).apply()

    var autoSpeakReplies: Boolean
        get() = prefs.getBoolean("auto_speak_replies", true)
        set(value) = prefs.edit().putBoolean("auto_speak_replies", value).apply()
}
