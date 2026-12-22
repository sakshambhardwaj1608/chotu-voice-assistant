package com.chotu.agent.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class VoiceNote(
    val id: Long,
    val text: String,
    val timestamp: String
)

object NotesStorage {
    private const val PREF_NAME = "chotu_notes"
    private const val KEY_NOTES = "notes_json"

    fun addNote(context: Context, text: String): VoiceNote {
        val list = getNotes(context).toMutableList()
        val now = SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date())
        val note = VoiceNote(System.currentTimeMillis(), text.trim(), now)
        list.add(0, note)
        save(context, list)
        return note
    }

    fun getNotes(context: Context): List<VoiceNote> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_NOTES, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val result = ArrayList<VoiceNote>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            result.add(
                VoiceNote(
                    id = obj.getLong("id"),
                    text = obj.getString("text"),
                    timestamp = obj.getString("timestamp")
                )
            )
        }
        return result
    }

    fun deleteNote(context: Context, id: Long) {
        val list = getNotes(context).filterNot { it.id == id }
        save(context, list)
    }

    private fun save(context: Context, list: List<VoiceNote>) {
        val arr = JSONArray()
        for (n in list) {
            arr.put(JSONObject().apply {
                put("id", n.id)
                put("text", n.text)
                put("timestamp", n.timestamp)
            })
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_NOTES, arr.toString()).apply()
    }
}
