package com.chotu.agent.agent

import java.util.Calendar
import java.text.SimpleDateFormat
import java.util.Locale

sealed class AgentAction {
    data class SendWhatsApp(val contactName: String, val message: String) : AgentAction()
    data class OpenApp(val appQuery: String) : AgentAction()
    data class WebSearch(val query: String) : AgentAction()
    data class OpenUrl(val url: String) : AgentAction()
    data class MakeCall(val contactName: String) : AgentAction()
    data class SetAlarm(val hour: Int, val minute: Int, val label: String = "Chotu Alarm") : AgentAction()
    data class SetTimer(val seconds: Int, val label: String = "Chotu Timer") : AgentAction()
    data class ToggleFlashlight(val enable: Boolean) : AgentAction()
    data class OpenSettings(val section: String) : AgentAction()
    data class SpeakReply(val replyText: String, val isHindi: Boolean = false) : AgentAction()
}

data class AgentResult(
    val action: AgentAction,
    val replyText: String,
    val replyIsHindi: Boolean = false
)

/**
 * Lightweight, zero-latency bilingual (English + Hindi + Hinglish) Agent Brain.
 * Understands natural voice commands and translates them into executable Android intents & actions.
 */
object ChotuAgentBrain {

    private val devanagariRegex = Regex("""[\u0900-\u097F]""")

    fun process(rawInput: String): AgentResult {
        val text = rawInput.trim()
        if (text.isEmpty()) {
            return AgentResult(
                action = AgentAction.SpeakReply("I did not catch that. Please say it again."),
                replyText = "I did not catch that. Please say it again."
            )
        }

        val lower = text.lowercase(Locale.ROOT)
        val hasDevanagari = devanagariRegex.containsMatchIn(text)

        // 1. WhatsApp Message patterns (English + Hinglish + Hindi)
        parseWhatsApp(text, lower)?.let { (contact, msg) ->
            val reply = if (hasDevanagari) {
                "$contact को WhatsApp पर मैसेज भेज रहा हूँ।"
            } else {
                "Sending WhatsApp message to $contact."
            }
            return AgentResult(
                action = AgentAction.SendWhatsApp(contact, msg),
                replyText = reply,
                replyIsHindi = hasDevanagari
            )
        }

        // 2. Phone Call patterns
        parseCall(text, lower)?.let { contact ->
            val reply = if (hasDevanagari) {
                "$contact को कॉल लगा रहा हूँ।"
            } else {
                "Calling $contact."
            }
            return AgentResult(
                action = AgentAction.MakeCall(contact),
                replyText = reply,
                replyIsHindi = hasDevanagari
            )
        }

        // 3. Flashlight / Torch
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("टॉर्च") || lower.contains("फ्लैशलाइट")) {
            val turnOff = lower.contains("off") || lower.contains("band") || lower.contains("बंद") || lower.contains("stop")
            val enable = !turnOff
            val reply = if (enable) "Turning flashlight on." else "Turning flashlight off."
            return AgentResult(AgentAction.ToggleFlashlight(enable), reply)
        }

        // 4. Web URL / Browse / Search
        parseUrlOrSearch(text, lower)?.let { action ->
            val reply = when (action) {
                is AgentAction.OpenUrl -> "Opening ${action.url}"
                is AgentAction.WebSearch -> if (hasDevanagari) "${action.query} सर्च कर रहा हूँ।" else "Searching for ${action.query}."
                else -> "Opening browser."
            }
            return AgentResult(action, reply, replyIsHindi = hasDevanagari && action is AgentAction.WebSearch)
        }

        // 5. Alarm & Timer
        parseTimer(lower)?.let { seconds ->
            val mins = seconds / 60
            val reply = if (mins > 0) "Setting a timer for $mins minutes." else "Setting a timer for $seconds seconds."
            return AgentResult(AgentAction.SetTimer(seconds), reply)
        }
        parseAlarm(lower)?.let { (h, m) ->
            val reply = String.format(Locale.US, "Setting an alarm for %02d:%02d.", h, m)
            return AgentResult(AgentAction.SetAlarm(h, m), reply)
        }

        // 6. System Settings shortcuts
        if (lower.contains("wifi") || lower.contains("wi-fi") || lower.contains("वाईफाई")) {
            return AgentResult(AgentAction.OpenSettings("wifi"), "Opening Wi-Fi settings.")
        }
        if (lower.contains("bluetooth") || lower.contains("ब्लूटूथ")) {
            return AgentResult(AgentAction.OpenSettings("bluetooth"), "Opening Bluetooth settings.")
        }

        // 7. Open App
        parseOpenApp(text, lower)?.let { appName ->
            val reply = if (hasDevanagari) "$appName खोल रहा हूँ।" else "Opening $appName."
            return AgentResult(AgentAction.OpenApp(appName), reply, replyIsHindi = hasDevanagari)
        }

        // 8. Quick Math / Time / Date / Assistant Conversation
        evalQuickMath(lower)?.let { answer ->
            val reply = "The answer is $answer."
            return AgentResult(AgentAction.SpeakReply(reply), reply)
        }

        if (lower.contains("time") || lower.contains("samay") || lower.contains("baje") || lower.contains("टाइम") || lower.contains("समय")) {
            val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
            val now = fmt.format(Calendar.getInstance().time)
            val reply = "It is $now."
            return AgentResult(AgentAction.SpeakReply(reply), reply)
        }

        if (lower.contains("date") || lower.contains("tarikh") || lower.contains("तारीख") || lower.contains("today")) {
            val fmt = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault())
            val today = fmt.format(Calendar.getInstance().time)
            val reply = "Today is $today."
            return AgentResult(AgentAction.SpeakReply(reply), reply)
        }

        if (lower.contains("who are you") || lower.contains("tum kaun") || lower.contains("तुम कौन") || lower.contains("naam kya")) {
            val reply = "I am Chotu, your fast offline Android AI assistant powered by Chotu TTS."
            return AgentResult(AgentAction.SpeakReply(reply), reply)
        }

        if (lower.contains("hello") || lower.contains("hi ") || lower == "hi" || lower.contains("namaste") || lower.contains("नमस्ते")) {
            val reply = "Hello! I am Chotu. Ask me to open apps, send a WhatsApp message, or search the web."
            return AgentResult(AgentAction.SpeakReply(reply), reply)
        }

        // Default conversational response (or fallback)
        val fallback = if (hasDevanagari) {
            "मैंने सुना: $text। अगर आप कोई ऐप खोलना, व्हाट्सएप भेजना या सर्च करना चाहते हैं तो साफ़ बोलें।"
        } else {
            "I heard: $text. Say open an app, send WhatsApp to someone, or search the web."
        }
        return AgentResult(
            action = AgentAction.SpeakReply(fallback, isHindi = hasDevanagari),
            replyText = fallback,
            replyIsHindi = hasDevanagari
        )
    }

    private fun parseWhatsApp(text: String, lower: String): Pair<String, String>? {
        val mentionsWhatsApp = lower.contains("whatsapp") || lower.contains("what's app") || lower.contains("व्हाट्सएप") || lower.contains("वॉट्सएप")
        val mentionsSendMsg = lower.contains("message") || lower.contains("msg") || lower.contains("bhej") || lower.contains("send") || lower.contains("मैसेज") || lower.contains("भेज")

        if (!mentionsWhatsApp && !mentionsSendMsg) return null
        if (!mentionsWhatsApp && !(lower.contains("bhej") || lower.contains("भेज") || lower.contains("message to"))) return null

        // Pattern 1: Hinglish/Hindi "<name> ko/pe [whatsapp pe] [ek] message bhej [ki] <msg>"
        val hiRegex = Regex(
            """([a-zA-Z0-9\u0900-\u097F_ ]+?)\s+(?:ko|pe|par|को|पे|पर)\s+(?:(?:whatsapp|what's app|व्हाट्सएप|वॉट्सएप)\s+(?:pe|par|पे|पर)\s+)?(?:ek\s+|एक\s+)?(?:message|msg|मैसेज)\s+(?:bhej|bhejo|bhejna|send\s+kar|send\s+karo|कर|भेज|भेजो)\s*(?:ki|that|saying|कि|:)?\s*(.+)""",
            RegexOption.IGNORE_CASE
        )
        hiRegex.find(text)?.let { m ->
            val name = cleanEntity(m.groupValues[1])
            val msg = m.groupValues[2].trim()
            if (name.isNotEmpty() && msg.isNotEmpty()) return name to msg
        }

        // Pattern 2: "whatsapp pe <name> ko message bhej <msg>"
        val waFirstRegex = Regex(
            """(?:whatsapp|व्हाट्सएप)\s+(?:pe|par|पे|पर)?\s*([a-zA-Z0-9\u0900-\u097F_ ]+?)\s+(?:ko|pe|को|पे)\s+(?:ek\s+|एक\s+)?(?:message|msg|मैसेज)\s+(?:bhej|bhejo|send|भेज|भेजो)\s*(?:ki|कि)?\s*(.+)""",
            RegexOption.IGNORE_CASE
        )
        waFirstRegex.find(text)?.let { m ->
            val name = cleanEntity(m.groupValues[1])
            val msg = m.groupValues[2].trim()
            if (name.isNotEmpty() && msg.isNotEmpty()) return name to msg
        }

        // Pattern 3: English "send [a] [whatsapp] message to <name> [saying|that|ki|likho] <msg>"
        val enRegex = Regex(
            """(?:send\s+(?:a\s+)?(?:whatsapp\s+)?(?:message|msg)\s+to|whatsapp\s+(?:message\s+)?to|message\s+to)\s+([a-zA-Z0-9\u0900-\u097F_ ]+?)\s+(?:saying|that|on\s+whatsapp\s+saying|on\s+whatsapp\s+that|ki|likho|:)\s+(.+)""",
            RegexOption.IGNORE_CASE
        )
        enRegex.find(text)?.let { m ->
            val name = cleanEntity(m.groupValues[1])
            val msg = m.groupValues[2].trim()
            if (name.isNotEmpty() && msg.isNotEmpty()) return name to msg
        }

        // Pattern 4: Short "send whatsapp to <name> <msg>" or "whatsapp <name> <msg>"
        val shortRegex = Regex(
            """(?:send\s+whatsapp\s+to|whatsapp\s+to|message)\s+(\S+)\s+(.+)""",
            RegexOption.IGNORE_CASE
        )
        shortRegex.find(text)?.let { m ->
            val name = cleanEntity(m.groupValues[1])
            val msg = m.groupValues[2].replace(Regex("""^(on whatsapp|whatsapp pe)\s*""", RegexOption.IGNORE_CASE), "").trim()
            if (name.isNotEmpty() && msg.isNotEmpty()) return name to msg
        }

        return null
    }

    private fun parseCall(text: String, lower: String): String? {
        val enCall = Regex("""^(?:please\s+)?call\s+(.+)$""", RegexOption.IGNORE_CASE).find(text)
        if (enCall != null) return cleanEntity(enCall.groupValues[1])

        val hiCall = Regex("""(.+?)\s+(?:ko|को)\s+(?:call|phone|फोन|कॉल)\s+(?:kar|karo|lagao|लगाओ|करो)""", RegexOption.IGNORE_CASE).find(text)
        if (hiCall != null) return cleanEntity(hiCall.groupValues[1])

        return null
    }

    private fun parseUrlOrSearch(text: String, lower: String): AgentAction? {
        // Explicit domain e.g. "browse wikipedia.org" or "open youtube.com"
        val urlRegex = Regex("""(?:browse|open|go to|खोलो)\s+([a-zA-Z0-9.-]+\.(?:com|org|in|net|io|ai|dev|edu|gov)\S*)""", RegexOption.IGNORE_CASE)
        urlRegex.find(text)?.let { m ->
            val raw = m.groupValues[1].trim()
            val fullUrl = if (raw.startsWith("http")) raw else "https://$raw"
            return AgentAction.OpenUrl(fullUrl)
        }

        val searchPatterns = listOf(
            Regex("""(?:search(?:\s+for)?|google(?:\s+search)?|browse(?:\s+for)?|look\s+up)\s+(.+)""", RegexOption.IGNORE_CASE),
            Regex("""(?:google|chrome|browser|गूगल|ब्राउज़र)\s+(?:pe|par|mein|me|पे|पर|में)\s+(.+?)\s+(?:search|सर्च)\s*(?:kar|karo|करो)?""", RegexOption.IGNORE_CASE),
            Regex("""(.+?)\s+(?:search|सर्च)\s+(?:kar|karo|कर|करो)""", RegexOption.IGNORE_CASE)
        )
        for (p in searchPatterns) {
            p.find(text)?.let { m ->
                val q = m.groupValues[1]
                    .replace(Regex("""^(on google|on chrome|in browser|google pe)\s+""", RegexOption.IGNORE_CASE), "")
                    .trim()
                if (q.isNotEmpty()) return AgentAction.WebSearch(q)
            }
        }
        return null
    }

    private fun parseOpenApp(text: String, lower: String): String? {
        val enOpen = Regex("""^(?:please\s+)?(?:open|launch|start)\s+(.+)$""", RegexOption.IGNORE_CASE).find(text)
        if (enOpen != null) {
            val app = enOpen.groupValues[1].replace(Regex("""\b(app|application)\b""", RegexOption.IGNORE_CASE), "").trim()
            if (app.isNotEmpty()) return app
        }
        val hiOpen = Regex("""^(.+?)\s+(?:khol|kholo|chalao|open\s+karo|खोल|खोलो|चलाओ)$""", RegexOption.IGNORE_CASE).find(text)
        if (hiOpen != null) {
            val app = hiOpen.groupValues[1].replace(Regex("""\b(app|ऐप)\b""", RegexOption.IGNORE_CASE), "").trim()
            if (app.isNotEmpty()) return app
        }
        return null
    }

    private fun parseTimer(lower: String): Int? {
        if (!lower.contains("timer") && !lower.contains("टाइमर")) return null
        val minMatch = Regex("""(\d+)\s*(?:min|minute|minutes|मिनट)""").find(lower)
        if (minMatch != null) return minMatch.groupValues[1].toIntOrNull()?.times(60)
        val secMatch = Regex("""(\d+)\s*(?:sec|second|seconds|सेकंड)""").find(lower)
        if (secMatch != null) return secMatch.groupValues[1].toIntOrNull()
        return null
    }

    private fun parseAlarm(lower: String): Pair<Int, Int>? {
        if (!lower.contains("alarm") && !lower.contains("अलार्म")) return null
        val m = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm|baje|बजे)?""").find(lower) ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: 0
        val suffix = m.groupValues[3]
        if (suffix == "pm" && hour in 1..11) hour += 12
        if (suffix == "am" && hour == 12) hour = 0
        if (hour !in 0..23 || min !in 0..59) return null
        return hour to min
    }

    private fun evalQuickMath(lower: String): String? {
        val cleaned = lower
            .replace("into", "*")
            .replace("times", "*")
            .replace("multiplied by", "*")
            .replace("plus", "+")
            .replace("minus", "-")
            .replace("divided by", "/")
            .replace("x", "*")
        val m = Regex("""(-?\d+(?:\.\d+)?)\s*([+\-*/])\s*(-?\d+(?:\.\d+)?)""").find(cleaned) ?: return null
        val a = m.groupValues[1].toDoubleOrNull() ?: return null
        val op = m.groupValues[2]
        val b = m.groupValues[3].toDoubleOrNull() ?: return null
        val res = when (op) {
            "+" -> a + b
            "-" -> a - b
            "*" -> a * b
            "/" -> if (b != 0.0) a / b else return null
            else -> return null
        }
        return if (res == res.toLong().toDouble()) res.toLong().toString() else String.format(Locale.US, "%.2f", res)
    }

    private fun cleanEntity(raw: String): String {
        return raw.replace(Regex("""\b(whatsapp|pe|par|ko|please|bhai)\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }
}
