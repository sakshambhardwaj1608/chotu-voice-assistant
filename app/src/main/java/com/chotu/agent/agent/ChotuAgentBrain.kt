package com.chotu.agent.agent

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

sealed class AgentAction {
    data class SendWhatsApp(val contactName: String, val message: String) : AgentAction()
    data class SendSms(val contactName: String, val message: String) : AgentAction()
    data class SendEmail(val recipient: String, val subject: String, val body: String) : AgentAction()
    object OpenEmail : AgentAction()
    data class OpenApp(val appQuery: String) : AgentAction()
    data class WebSearch(val query: String) : AgentAction()
    data class YouTubeSearch(val query: String) : AgentAction()
    data class MapsNavigate(val destination: String) : AgentAction()
    data class OpenUrl(val url: String) : AgentAction()
    data class MakeCall(val contactName: String) : AgentAction()
    data class SetAlarm(val hour: Int, val minute: Int, val label: String = "Nova Alarm") : AgentAction()
    data class SetTimer(val seconds: Int, val label: String = "Nova Timer") : AgentAction()
    data class ScheduleTask(
        val commandText: String,
        val delaySeconds: Long? = null,
        val exactHour: Int? = null,
        val exactMinute: Int? = null,
        val repeatDaily: Boolean = false
    ) : AgentAction()
    object ListScheduledTasks : AgentAction()
    data class ToggleFlashlight(val enable: Boolean) : AgentAction()
    data class AdjustVolume(val direction: String) : AgentAction()
    data class MediaControl(val command: String) : AgentAction()
    data class OpenCamera(val selfie: Boolean = false) : AgentAction()
    data class SaveNote(val text: String) : AgentAction()
    object OpenNotes : AgentAction()
    object CheckBattery : AgentAction()
    data class ScreenAction(val type: String) : AgentAction()
    data class OpenSettings(val section: String) : AgentAction()
    data class SpeakReply(val replyText: String, val isHindi: Boolean = false) : AgentAction()
}

data class AgentResult(
    val action: AgentAction,
    val replyText: String,
    val replyIsHindi: Boolean = false
)

/**
 * Nova AI Bilingual Agent Brain with:
 * - Multi-step Agentic Chaining ("open flashlight and open WhatsApp")
 * - Task Scheduling ("remind me in 10 minutes...", "5 minute baad Manu ko message bhej...")
 * - STT Phonetic Normalizer & Wake-word stripping ("hello nova", "okay nova", "nova")
 */
object ChotuAgentBrain {

    private val devanagariRegex = Regex("""[\u0900-\u097F]""")

    fun normalizeSpeechTranscript(raw: String): String {
        var s = raw.trim()
        s = s.replace(
            Regex("""^(?:hello\s+nova|okay\s+nova|ok\s+nova|hey\s+nova|nova|hey\s+chotu|ok\s+chotu|chotu)[,:\s]+""", RegexOption.IGNORE_CASE),
            ""
        ).trim()

        val fixes = listOf(
            Regex("""\bflash\s+light\b""", RegexOption.IGNORE_CASE) to "flashlight",
            Regex("""\btorch\s+light\b""", RegexOption.IGNORE_CASE) to "torch",
            Regex("""\b(?:what's\s+up|whats\s+app|what\s+app|wats\s*app)\b""", RegexOption.IGNORE_CASE) to "WhatsApp",
            Regex("""\byou\s+tube\b""", RegexOption.IGNORE_CASE) to "YouTube",
            Regex("""\binsta\s+gram\b""", RegexOption.IGNORE_CASE) to "Instagram",
            Regex("""\bface\s+book\b""", RegexOption.IGNORE_CASE) to "Facebook",
            Regex("""\bwi\s+fi\b""", RegexOption.IGNORE_CASE) to "wifi",
            Regex("""\bblue\s+tooth\b""", RegexOption.IGNORE_CASE) to "bluetooth",
            Regex("""\bscreen\s+shot\b""", RegexOption.IGNORE_CASE) to "screenshot"
        )
        for ((pat, rep) in fixes) {
            s = s.replace(pat, rep)
        }
        return s.trim()
    }

    /**
     * Multi-step agentic planner: splits chained commands ("... and ...", "... aur ...", "... then ...")
     * only when both parts resolve to concrete actions.
     */
    fun processPlan(rawInput: String): List<AgentResult> {
        val normalized = normalizeSpeechTranscript(rawInput)
        val splitters = listOf(" and then ", " aur phir ", " then ", " phir ", " and ", " aur ")
        for (sep in splitters) {
            val idx = normalized.indexOf(sep, ignoreCase = true)
            if (idx > 3 && idx + sep.length < normalized.length - 3) {
                val left = normalized.substring(0, idx).trim()
                val right = normalized.substring(idx + sep.length).trim()
                val r1 = process(left)
                val r2 = process(right)
                if (r1.action !is AgentAction.SpeakReply && r2.action !is AgentAction.SpeakReply) {
                    return listOf(r1, r2)
                }
            }
        }
        return listOf(process(normalized))
    }

    fun process(rawInput: String): AgentResult {
        val text = normalizeSpeechTranscript(rawInput)
        if (text.isEmpty()) {
            return AgentResult(
                action = AgentAction.SpeakReply("Yes, I am Nova. How can I help?"),
                replyText = "Yes, I am Nova. How can I help?"
            )
        }

        val lower = text.lowercase(Locale.ROOT)
        val hasDevanagari = devanagariRegex.containsMatchIn(text)

        // 0. List / Schedule Tasks (Agentic Scheduler)
        if (lower.contains("scheduled task") || lower.contains("show tasks") || lower.contains("my reminders") || lower.contains("tasks dikhao")) {
            return AgentResult(AgentAction.ListScheduledTasks, "Checking your scheduled tasks.")
        }
        parseScheduleTask(text, lower)?.let { scheduled ->
            val whenDesc = when {
                scheduled.delaySeconds != null && scheduled.delaySeconds >= 60 -> "${scheduled.delaySeconds / 60} minutes"
                scheduled.delaySeconds != null -> "${scheduled.delaySeconds} seconds"
                scheduled.exactHour != null -> String.format(Locale.US, "%02d:%02d", scheduled.exactHour, scheduled.exactMinute ?: 0)
                else -> "1 minute"
            }
            val repeatTag = if (scheduled.repeatDaily) " daily" else ""
            return AgentResult(scheduled, "Scheduled$repeatTag for $whenDesc: ${scheduled.commandText}")
        }

        // 1. Flashlight / Torch
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("टॉर्च") || lower.contains("फ्लैशलाइट") || lower.contains("फ्लैश")) {
            val turnOff = lower.contains("off") || lower.contains("band") || lower.contains("बंद") || lower.contains("close") || lower.contains("stop")
            val enable = !turnOff
            return AgentResult(
                AgentAction.ToggleFlashlight(enable),
                if (enable) "Flashlight turned on." else "Flashlight turned off."
            )
        }

        // 2. WhatsApp Message
        parseWhatsApp(text, lower)?.let { (contact, msg) ->
            val reply = if (hasDevanagari) "$contact को WhatsApp पर मैसेज भेज रहा हूँ।" else "Sending WhatsApp message to $contact."
            return AgentResult(AgentAction.SendWhatsApp(contact, msg), reply, replyIsHindi = hasDevanagari)
        }

        // 3. SMS Message
        parseSms(text, lower)?.let { (contact, msg) ->
            return AgentResult(AgentAction.SendSms(contact, msg), "Preparing SMS to $contact.")
        }

        // 3b. Email / Gmail (Send or Check Inbox)
        parseEmail(text, lower)?.let { action ->
            val reply = when (action) {
                is AgentAction.SendEmail -> "Opening email to ${action.recipient}."
                is AgentAction.OpenEmail -> "Opening your email inbox."
                else -> "Opening email."
            }
            return AgentResult(action, reply)
        }

        // 4. Offline Notes
        if (lower.contains("show notes") || lower.contains("open notes") || lower.contains("mere notes") || lower.contains("नोट्स दिखाओ")) {
            return AgentResult(AgentAction.OpenNotes, "Opening your offline notes.")
        }
        parseNote(text)?.let { noteContent ->
            return AgentResult(AgentAction.SaveNote(noteContent), "Saved note: $noteContent")
        }

        // 5. YouTube Search / Play
        parseYouTube(text, lower)?.let { query ->
            return AgentResult(AgentAction.YouTubeSearch(query), "Playing $query on YouTube.")
        }

        // 6. Google Maps / Navigation
        parseMaps(text, lower)?.let { dest ->
            return AgentResult(AgentAction.MapsNavigate(dest), "Opening navigation to $dest in Maps.")
        }

        // 7. Phone Call
        parseCall(text, lower)?.let { contact ->
            val reply = if (hasDevanagari) "$contact को कॉल लगा रहा हूँ।" else "Calling $contact."
            return AgentResult(AgentAction.MakeCall(contact), reply, replyIsHindi = hasDevanagari)
        }

        // 8. Volume & Media Control
        if (lower.contains("volume") || lower.contains("awaz") || lower.contains("आवाज़") || lower.contains("mute") || lower.contains("म्यूट")) {
            return when {
                lower.contains("mute") || lower.contains("silent") || lower.contains("म्यूट") ->
                    AgentResult(AgentAction.AdjustVolume("mute"), "Muting media volume.")
                lower.contains("up") || lower.contains("badha") || lower.contains("tez") || lower.contains("increase") || lower.contains("बढ़ा") ->
                    AgentResult(AgentAction.AdjustVolume("up"), "Increasing volume.")
                else ->
                    AgentResult(AgentAction.AdjustVolume("down"), "Lowering volume.")
            }
        }
        if (lower.contains("pause music") || lower.contains("stop music") || lower.contains("gaana roko")) {
            return AgentResult(AgentAction.MediaControl("pause"), "Pausing media.")
        }
        if (lower.contains("play music") || lower.contains("resume music")) {
            return AgentResult(AgentAction.MediaControl("play"), "Resuming media.")
        }
        if (lower.contains("next song") || lower.contains("agla gaana")) {
            return AgentResult(AgentAction.MediaControl("next"), "Skipping to next track.")
        }

        // 9. Camera / Selfie
        if (lower.contains("selfie") || lower.contains("take photo") || lower.contains("photo khicho") || lower.contains("camera kholo") || lower.contains("open camera") || lower == "camera") {
            val selfie = lower.contains("selfie")
            return AgentResult(AgentAction.OpenCamera(selfie), if (selfie) "Opening selfie camera." else "Opening camera.")
        }

        // 10. Screen & Navigation Actions
        if (lower == "go back" || lower == "back jao" || lower == "पीछे जाओ") {
            return AgentResult(AgentAction.ScreenAction("back"), "Going back.")
        }
        if (lower == "go home" || lower == "home jao" || lower == "होम जाओ") {
            return AgentResult(AgentAction.ScreenAction("home"), "Going to home screen.")
        }
        if (lower.contains("screenshot") || lower.contains("स्क्रीनशॉट")) {
            return AgentResult(AgentAction.ScreenAction("screenshot"), "Taking screenshot.")
        }
        if (lower.contains("read screen") || lower.contains("screen padho") || lower.contains("स्क्रीन पढ़ो")) {
            return AgentResult(AgentAction.ScreenAction("read"), "Reading screen.")
        }

        // 11. Battery check
        if (lower.contains("battery") || lower.contains("बैटरी")) {
            return AgentResult(AgentAction.CheckBattery, "Checking battery level.")
        }

        // 12. Web URL / Browse / Search
        parseUrlOrSearch(text, lower)?.let { action ->
            val reply = when (action) {
                is AgentAction.OpenUrl -> "Opening ${action.url}"
                is AgentAction.WebSearch -> if (hasDevanagari) "${action.query} सर्च कर रहा हूँ।" else "Searching for ${action.query}."
                else -> "Opening browser."
            }
            return AgentResult(action, reply, replyIsHindi = hasDevanagari && action is AgentAction.WebSearch)
        }

        // 13. Alarm & Timer
        parseTimer(lower)?.let { seconds ->
            val mins = seconds / 60
            val reply = if (mins > 0) "Setting a timer for $mins minutes." else "Setting a timer for $seconds seconds."
            return AgentResult(AgentAction.SetTimer(seconds), reply)
        }
        parseAlarm(lower)?.let { (h, m) ->
            return AgentResult(AgentAction.SetAlarm(h, m), String.format(Locale.US, "Setting an alarm for %02d:%02d.", h, m))
        }

        // 14. System Settings
        if (lower.contains("wifi") || lower.contains("वाईफाई")) {
            return AgentResult(AgentAction.OpenSettings("wifi"), "Opening Wi-Fi settings.")
        }
        if (lower.contains("bluetooth") || lower.contains("ब्लूटूथ")) {
            return AgentResult(AgentAction.OpenSettings("bluetooth"), "Opening Bluetooth settings.")
        }
        if (lower.contains("hotspot") || lower.contains("network settings") || lower == "settings" || lower == "open settings") {
            return AgentResult(AgentAction.OpenSettings("settings"), "Opening settings.")
        }

        // 15. Open App
        parseOpenApp(text, lower)?.let { appName ->
            val reply = if (hasDevanagari) "$appName खोल रहा हूँ।" else "Opening $appName."
            return AgentResult(AgentAction.OpenApp(appName), reply, replyIsHindi = hasDevanagari)
        }
        if (lower in setOf("whatsapp", "youtube", "instagram", "chrome", "telegram", "spotify", "gmail", "maps", "facebook", "snapchat", "calculator", "gallery")) {
            return AgentResult(AgentAction.OpenApp(lower), "Opening $text.")
        }

        // 16. Math & Percentage
        evalQuickMath(lower)?.let { answer ->
            return AgentResult(AgentAction.SpeakReply("The answer is $answer."), "The answer is $answer.")
        }

        // 17. Time / Date / Conversation
        if (lower.contains("time") || lower.contains("samay") || lower.contains("baje") || lower.contains("टाइम") || lower.contains("समय")) {
            val now = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Calendar.getInstance().time)
            return AgentResult(AgentAction.SpeakReply("It is $now."), "It is $now.")
        }
        if (lower.contains("date") || lower.contains("tarikh") || lower.contains("तारीख") || lower.contains("today")) {
            val today = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Calendar.getInstance().time)
            return AgentResult(AgentAction.SpeakReply("Today is $today."), "Today is $today.")
        }
        if (lower.contains("who are you") || lower.contains("tum kaun") || lower.contains("तुम कौन") || lower.contains("naam kya")) {
            val reply = "I am Nova, your fast offline Android AI agent powered by Chotu TTS."
            return AgentResult(AgentAction.SpeakReply(reply), reply)
        }
        if (lower.contains("hello") || lower.contains("hi ") || lower == "hi" || lower.contains("namaste") || lower.contains("नमस्ते")) {
            val reply = "Hello! I am Nova. Ask me to open apps, toggle flashlight, schedule tasks, or send WhatsApp messages."
            return AgentResult(AgentAction.SpeakReply(reply), reply)
        }

        val fallback = if (hasDevanagari) {
            "मैंने सुना: $text।"
        } else {
            "I heard: $text."
        }
        return AgentResult(AgentAction.SpeakReply(fallback, isHindi = hasDevanagari), fallback, replyIsHindi = hasDevanagari)
    }

    private fun parseScheduleTask(text: String, lower: String): AgentAction.ScheduleTask? {
        val hasRemindOrSchedule = lower.contains("remind") || lower.contains("schedule") ||
            lower.contains("yaad dila") || lower.contains("baad") || lower.contains("रोज़") ||
            lower.contains("roz") || lower.contains("daily") || lower.contains("every day")
        if (!hasRemindOrSchedule) return null

        val repeatDaily = lower.contains("roz") || lower.contains("daily") || lower.contains("every day") || lower.contains("रोज")

        // Relative delay: "in 10 minutes", "10 minute baad", "30 seconds baad"
        val relEn = Regex("""(?:remind\s+me\s+)?in\s+(\d+)\s*(min|minute|minutes|sec|second|seconds|hour|hours)\s+(?:to\s+)?(.+)""", RegexOption.IGNORE_CASE)
        relEn.find(text)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: 1L
            val unit = m.groupValues[2].lowercase()
            val sec = when {
                unit.startsWith("hour") -> n * 3600L
                unit.startsWith("min") -> n * 60L
                else -> n
            }
            val cmd = m.groupValues[3].trim()
            if (cmd.isNotEmpty()) return AgentAction.ScheduleTask(cmd, delaySeconds = sec, repeatDaily = repeatDaily)
        }

        val relHi = Regex("""(\d+)\s*(min|minute|minutes|sec|second|seconds|मिनट|सेकंड)\s*(?:baad|बाद)\s*(?:yaad\s+dilana\s+(?:ki\s+)?)?(.+)""", RegexOption.IGNORE_CASE)
        relHi.find(text)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: 1L
            val unit = m.groupValues[2].lowercase()
            val sec = if (unit.startsWith("sec") || unit.startsWith("सेक")) n else n * 60L
            val cmd = m.groupValues[3].replace(Regex("""^(yaad dilana|yaad dila dena|ki)\s+""", RegexOption.IGNORE_CASE), "").trim()
            if (cmd.isNotEmpty()) return AgentAction.ScheduleTask(cmd, delaySeconds = sec, repeatDaily = repeatDaily)
        }

        // Clock time: "at 8 am remind me...", "subah 8 baje ..."
        val atTime = Regex("""(?:at|baje|बजे)\s*(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\s*(?:to|yaad\s+dilana|remind\s+me\s+to)?\s*(.+)""", RegexOption.IGNORE_CASE)
        val bajeHi = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm|baje|बजे)\s*(.+)$""", RegexOption.IGNORE_CASE)
        val match = if (lower.contains("baje") || lower.contains("बजे")) bajeHi.find(text) else atTime.find(text)
        match?.let { m ->
            var hr = m.groupValues[1].toIntOrNull() ?: return@let
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val suffix = m.groupValues[3].lowercase()
            if (suffix == "pm" && hr in 1..11) hr += 12
            if (suffix == "am" && hr == 12) hr = 0
            if (lower.contains("shaam") || lower.contains("raat")) {
                if (hr in 1..11) hr += 12
            }
            val cmd = m.groupValues[4].replace(Regex("""^(yaad dilana|remind me to|to|ki)\s+""", RegexOption.IGNORE_CASE), "").trim()
            if (hr in 0..23 && min in 0..59 && cmd.isNotEmpty()) {
                return AgentAction.ScheduleTask(cmd, exactHour = hr, exactMinute = min, repeatDaily = repeatDaily)
            }
        }
        return null
    }

    private fun parseWhatsApp(text: String, lower: String): Pair<String, String>? {
        val mentionsWhatsApp = lower.contains("whatsapp") || lower.contains("व्हाट्सएप") || lower.contains("वॉट्सएप")
        val mentionsSendMsg = lower.contains("message") || lower.contains("msg") || lower.contains("bhej") || lower.contains("send") || lower.contains("मैसेज") || lower.contains("भेज")

        if (!mentionsWhatsApp && !mentionsSendMsg) return null
        if (lower.contains("sms")) return null
        if (!mentionsWhatsApp && !(lower.contains("bhej") || lower.contains("भेज") || lower.contains("message to"))) return null

        val hiRegex = Regex(
            """([a-zA-Z0-9\u0900-\u097F_ ]+?)\s+(?:ko|pe|par|को|पे|पर)\s+(?:(?:whatsapp|व्हाट्सएप|वॉट्सएप)\s+(?:pe|par|पे|पर)\s+)?(?:ek\s+|एक\s+)?(?:message|msg|मैसेज)\s+(?:bhej|bhejo|bhejna|send\s+kar|send\s+karo|कर|भेज|भेजो)\s*(?:ki|that|saying|कि|:)?\s*(.+)""",
            RegexOption.IGNORE_CASE
        )
        hiRegex.find(text)?.let { m ->
            val name = cleanEntity(m.groupValues[1])
            val msg = m.groupValues[2].trim()
            if (name.isNotEmpty() && msg.isNotEmpty()) return name to msg
        }

        val waFirstRegex = Regex(
            """(?:whatsapp|व्हाट्सएप)\s+(?:pe|par|पे|पर)?\s*([a-zA-Z0-9\u0900-\u097F_ ]+?)\s+(?:ko|pe|को|पे)\s+(?:ek\s+|एक\s+)?(?:message|msg|मैसेज)\s+(?:bhej|bhejo|send|भेज|भेजो)\s*(?:ki|कि)?\s*(.+)""",
            RegexOption.IGNORE_CASE
        )
        waFirstRegex.find(text)?.let { m ->
            val name = cleanEntity(m.groupValues[1])
            val msg = m.groupValues[2].trim()
            if (name.isNotEmpty() && msg.isNotEmpty()) return name to msg
        }

        val enRegex = Regex(
            """(?:send\s+(?:a\s+)?(?:whatsapp\s+)?(?:message|msg)\s+to|whatsapp\s+(?:message\s+)?to|message\s+to)\s+([a-zA-Z0-9\u0900-\u097F_ ]+?)\s+(?:saying|that|on\s+whatsapp\s+saying|on\s+whatsapp\s+that|ki|likho|:)\s+(.+)""",
            RegexOption.IGNORE_CASE
        )
        enRegex.find(text)?.let { m ->
            val name = cleanEntity(m.groupValues[1])
            val msg = m.groupValues[2].trim()
            if (name.isNotEmpty() && msg.isNotEmpty()) return name to msg
        }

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

    private fun parseSms(text: String, lower: String): Pair<String, String>? {
        if (!lower.contains("sms")) return null
        val m1 = Regex("""(.+?)\s+(?:ko|pe)\s+sms\s+(?:bhej|bhejo|karo)\s+(?:ki\s+)?(.+)""", RegexOption.IGNORE_CASE).find(text)
        if (m1 != null) return cleanEntity(m1.groupValues[1]) to m1.groupValues[2].trim()
        val m2 = Regex("""send\s+sms\s+to\s+(.+?)\s+(?:saying|that|:)?\s*(.+)""", RegexOption.IGNORE_CASE).find(text)
        if (m2 != null) return cleanEntity(m2.groupValues[1]) to m2.groupValues[2].trim()
        return null
    }

    private fun parseEmail(text: String, lower: String): AgentAction? {
        val mentionsMail = lower.contains("email") || lower.contains("e-mail") || lower.contains("gmail") ||
            lower.contains("mail") || lower.contains("ईमेल") || lower.contains("मेल")
        if (!mentionsMail) return null

        // Check / Open inbox
        if (lower.contains("check") || lower.contains("dekho") || lower.contains("dekh") ||
            lower.contains("inbox") || lower.contains("kholo") || lower.contains("open") ||
            lower.contains("dikhao") || lower.contains("देख") || lower.contains("खोल")
        ) {
            if (!lower.contains("bhej") && !lower.contains("send") && !lower.contains("write") && !lower.contains("likh")) {
                return AgentAction.OpenEmail
            }
        }

        // Direct email address anywhere in text: "send email to abc@gmail.com saying hello"
        val emailAddrRegex = Regex("""([a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,})""")
        val addrMatch = emailAddrRegex.find(text)
        if (addrMatch != null) {
            val addr = addrMatch.groupValues[1]
            val body = text.substring(addrMatch.range.last + 1)
                .replace(Regex("""^\s*(?:saying|that|ki|likho|:)\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
            return AgentAction.SendEmail(addr, "Message from Nova AI", body.ifEmpty { "" })
        }

        // Hinglish: "<name> ko email/mail bhej [ki] <body>"
        val hiMail = Regex(
            """([a-zA-Z0-9\u0900-\u097F_ ]+?)\s+(?:ko|pe|को|पे)\s+(?:ek\s+|एक\s+)?(?:email|e-mail|gmail|mail|ईमेल|मेल)\s+(?:bhej|bhejo|karo|send\s+karo|भेज|भेजो)\s*(?:ki|that|saying|कि|:)?\s*(.+)""",
            RegexOption.IGNORE_CASE
        ).find(text)
        if (hiMail != null) {
            return AgentAction.SendEmail(cleanEntity(hiMail.groupValues[1]), "Message from Nova AI", hiMail.groupValues[2].trim())
        }

        // English: "send [an] email to <name> [saying|that] <body>"
        val enMail = Regex(
            """(?:send|write)\s+(?:an?\s+)?(?:email|e-mail|gmail|mail)\s+to\s+([a-zA-Z0-9\u0900-\u097F_ ]+?)\s+(?:saying|that|about|:)\s+(.+)""",
            RegexOption.IGNORE_CASE
        ).find(text)
        if (enMail != null) {
            return AgentAction.SendEmail(cleanEntity(enMail.groupValues[1]), "Message from Nova AI", enMail.groupValues[2].trim())
        }

        // Fallback: "send email" without body -> open compose
        if (lower.contains("send") || lower.contains("bhej") || lower.contains("compose")) {
            return AgentAction.SendEmail("", "Message from Nova AI", "")
        }
        return AgentAction.OpenEmail
    }

    private fun parseNote(text: String): String? {
        val p = Regex("""^(?:save\s+(?:a\s+)?note|take\s+(?:a\s+)?note|note\s+(?:likho|likh|karo)|नोट\s+लिखो)\s*(?:ki|that|:)?\s*(.+)$""", RegexOption.IGNORE_CASE)
        p.find(text)?.let { m ->
            val content = m.groupValues[1].trim()
            if (content.isNotEmpty()) return content
        }
        return null
    }

    private fun parseYouTube(text: String, lower: String): String? {
        if (!lower.contains("youtube") && !lower.contains("यूट्यूब")) return null
        if (lower == "open youtube" || lower == "youtube kholo" || lower == "youtube") return null
        val p1 = Regex("""(?:youtube|यूट्यूब)\s+(?:pe|par|mein|on|पे|पर|में)\s+(.+?)\s+(?:chalao|play|search|dekho|चलाओ|सर्च)""", RegexOption.IGNORE_CASE).find(text)
        if (p1 != null) return p1.groupValues[1].trim()
        val p2 = Regex("""(?:play|search)\s+(.+?)\s+on\s+youtube""", RegexOption.IGNORE_CASE).find(text)
        if (p2 != null) return p2.groupValues[1].trim()
        return null
    }

    private fun parseMaps(text: String, lower: String): String? {
        if (!lower.contains("map") && !lower.contains("navigate") && !lower.contains("raasta") && !lower.contains("रास्ता")) return null
        val p1 = Regex("""(?:navigate\s+to|directions\s+to|maps\s+pe|map\s+pe)\s+(.+?)(?:\s+dikhao|\s+chalo)?$""", RegexOption.IGNORE_CASE).find(text)
        if (p1 != null) {
            val dest = p1.groupValues[1].replace(Regex("""\b(dikhao|open|kholo)\b""", RegexOption.IGNORE_CASE), "").trim()
            if (dest.isNotEmpty()) return dest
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
        val enOpen = Regex("""^(?:please\s+)?(?:open|launch|start|turn\s+on|switch\s+on)\s+(.+)$""", RegexOption.IGNORE_CASE).find(text)
        if (enOpen != null) {
            val app = enOpen.groupValues[1].replace(Regex("""\b(the|app|application)\b""", RegexOption.IGNORE_CASE), "").trim()
            if (app.isNotEmpty()) return app
        }
        val hiOpen = Regex("""^(.+?)\s+(?:khol|kholo|kholna|chalao|chalu\s+karo|open\s+karo|खोल|खोलो|चलाओ)$""", RegexOption.IGNORE_CASE).find(text)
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
        val pctHi = Regex("""(\d+(?:\.\d+)?)\s+(?:ka|का)\s+(\d+(?:\.\d+)?)\s*(?:%|percent|प्रतिशत)""").find(lower)
        if (pctHi != null) {
            val base = pctHi.groupValues[1].toDoubleOrNull()
            val pct = pctHi.groupValues[2].toDoubleOrNull()
            if (base != null && pct != null) {
                val res = (base * pct) / 100.0
                return if (res == res.toLong().toDouble()) res.toLong().toString() else String.format(Locale.US, "%.2f", res)
            }
        }
        val pctEn = Regex("""(\d+(?:\.\d+)?)\s*(?:%|percent)\s+of\s+(\d+(?:\.\d+)?)""").find(lower)
        if (pctEn != null) {
            val pct = pctEn.groupValues[1].toDoubleOrNull()
            val base = pctEn.groupValues[2].toDoubleOrNull()
            if (pct != null && base != null) {
                val res = (base * pct) / 100.0
                return if (res == res.toLong().toDouble()) res.toLong().toString() else String.format(Locale.US, "%.2f", res)
            }
        }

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
