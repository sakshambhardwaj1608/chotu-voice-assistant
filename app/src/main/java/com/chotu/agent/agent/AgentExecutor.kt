package com.chotu.agent.agent

import android.accessibilityservice.AccessibilityService
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import com.chotu.agent.data.NotesStorage
import com.chotu.agent.ui.NotesActivity
import java.net.URLEncoder
import java.util.Locale

class AgentExecutor(private val context: Context) {

    fun execute(action: AgentAction, whatsappAutoSend: Boolean): String? {
        return when (action) {
            is AgentAction.SendWhatsApp -> executeWhatsApp(action.contactName, action.message, whatsappAutoSend)
            is AgentAction.SendSms -> executeSms(action.contactName, action.message)
            is AgentAction.SendEmail -> executeSendEmail(action.recipient, action.subject, action.body)
            is AgentAction.OpenEmail -> executeOpenEmail()
            is AgentAction.OpenApp -> executeOpenApp(action.appQuery)
            is AgentAction.WebSearch -> executeWebSearch(action.query)
            is AgentAction.YouTubeSearch -> executeYouTubeSearch(action.query)
            is AgentAction.MapsNavigate -> executeMaps(action.destination)
            is AgentAction.OpenUrl -> executeOpenUrl(action.url)
            is AgentAction.MakeCall -> executeCall(action.contactName)
            is AgentAction.SetAlarm -> executeAlarm(action.hour, action.minute, action.label)
            is AgentAction.SetTimer -> executeTimer(action.seconds, action.label)
            is AgentAction.ScheduleTask -> {
                val item = AgentScheduler.scheduleTask(
                    context,
                    action.commandText,
                    action.delaySeconds,
                    action.exactHour,
                    action.exactMinute,
                    action.repeatDaily
                )
                "Task #${item.id} scheduled for ${item.formattedTime()}"
            }
            is AgentAction.ListScheduledTasks -> {
                val tasks = AgentScheduler.getTasks(context)
                if (tasks.isEmpty()) "No scheduled tasks."
                else tasks.joinToString("\n") { "• ${it.formattedTime()}: ${it.commandText}" }
            }
            is AgentAction.ToggleFlashlight -> executeFlashlight(action.enable)
            is AgentAction.AdjustVolume -> executeVolume(action.direction)
            is AgentAction.MediaControl -> executeMedia(action.command)
            is AgentAction.OpenCamera -> executeCamera(action.selfie)
            is AgentAction.SaveNote -> {
                NotesStorage.addNote(context, action.text)
                "Saved to Offline Notes."
            }
            is AgentAction.OpenNotes -> {
                context.startActivity(Intent(context, NotesActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                "Opened Notes."
            }
            is AgentAction.CheckBattery -> executeBatteryCheck()
            is AgentAction.ScreenAction -> executeScreenAction(action.type)
            is AgentAction.OpenSettings -> executeSettings(action.section)
            is AgentAction.SpeakReply -> null
        }
    }

    private fun executeWhatsApp(contactName: String, message: String, autoSend: Boolean): String {
        val phone = lookupContactPhone(contactName)
        if (autoSend) {
            ChotuAccessibilityService.queuePendingWhatsAppSend(message)
        }

        return try {
            if (phone != null) {
                val digits = normalizePhoneForWhatsApp(phone)
                val encoded = URLEncoder.encode(message, "UTF-8")
                val uri = Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=$encoded")
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    setPackage(resolveWhatsAppPackage() ?: "com.whatsapp")
                }
                context.startActivity(intent)
                if (autoSend && !ChotuAccessibilityService.isEnabled()) {
                    "Opened WhatsApp chat with $contactName. Enable Accessibility Service for instant auto-send."
                } else {
                    "WhatsApp message queued for $contactName."
                }
            } else {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                    setPackage(resolveWhatsAppPackage() ?: "com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "Contact '$contactName' not found in phonebook. Opened WhatsApp picker."
            }
        } catch (e: Exception) {
            Log.e("AgentExecutor", "WhatsApp launch error", e)
            "Could not open WhatsApp: ${e.message}"
        }
    }

    private fun executeSms(contactName: String, message: String): String {
        val phone = lookupContactPhone(contactName).orEmpty()
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened SMS to $contactName."
        } catch (e: Exception) {
            "Could not open SMS app: ${e.message}"
        }
    }

    private fun executeSendEmail(recipient: String, subject: String, body: String): String {
        val emailAddr = when {
            recipient.contains("@") -> recipient
            recipient.isNotBlank() -> lookupContactEmail(recipient).orEmpty()
            else -> ""
        }
        return try {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:")
                if (emailAddr.isNotEmpty()) putExtra(Intent.EXTRA_EMAIL, arrayOf(emailAddr))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            if (emailAddr.isNotEmpty()) "Email compose opened for $emailAddr."
            else "Email compose opened."
        } catch (e: Exception) {
            "Could not open Email app: ${e.message}"
        }
    }

    private fun executeOpenEmail(): String {
        return try {
            val gmail = context.packageManager.getLaunchIntentForPackage("com.google.android.gm")
            if (gmail != null) {
                gmail.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(gmail)
                "Opened Gmail."
            } else {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_EMAIL)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "Opened Email inbox."
            }
        } catch (e: Exception) {
            "Could not open Email app: ${e.message}"
        }
    }

    private fun lookupContactEmail(nameQuery: String): String? {
        return try {
            val cr = context.contentResolver
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Email.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Email.ADDRESS
            )
            val cursor = cr.query(ContactsContract.CommonDataKinds.Email.CONTENT_URI, projection, null, null, null)
                ?: return null
            val target = nameQuery.lowercase(Locale.ROOT).trim()
            var bestMatch: String? = null
            var bestScore = 0
            cursor.use { c ->
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Email.DISPLAY_NAME)
                val emailIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
                while (c.moveToNext()) {
                    val name = c.getString(nameIdx)?.lowercase(Locale.ROOT)?.trim() ?: continue
                    val email = c.getString(emailIdx)?.trim() ?: continue
                    val score = when {
                        name == target -> 100
                        name.startsWith(target) -> 80
                        name.contains(target) -> 60
                        else -> 0
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bestMatch = email
                    }
                }
            }
            bestMatch
        } catch (_: Exception) {
            null
        }
    }

    private fun executeYouTubeSearch(query: String): String {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Searching YouTube for $query."
        } catch (e: Exception) {
            "Could not open YouTube: ${e.message}"
        }
    }

    private fun executeMaps(destination: String): String {
        return try {
            val encoded = URLEncoder.encode(destination, "UTF-8")
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$encoded")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Navigating to $destination."
        } catch (_: Exception) {
            val encoded = URLEncoder.encode(destination, "UTF-8")
            executeOpenUrl("https://maps.google.com/?q=$encoded")
        }
    }

    private fun executeVolume(direction: String): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        when (direction) {
            "up" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "down" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "mute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
        }
        return "Volume updated ($direction)."
    }

    private fun executeMedia(command: String): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val code = when (command) {
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return "Media $command sent."
    }

    private fun executeCamera(selfie: Boolean): String {
        return try {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                if (selfie) putExtra("android.intent.extras.CAMERA_FACING", 1)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Camera opened."
        } catch (e: Exception) {
            "Could not open camera: ${e.message}"
        }
    }

    private fun executeBatteryCheck(): String {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return "Battery is at $pct%."
    }

    private fun executeScreenAction(type: String): String {
        if (!ChotuAccessibilityService.isEnabled()) {
            return "Enable Chotu Accessibility Service first for screen actions."
        }
        return when (type) {
            "back" -> {
                ChotuAccessibilityService.performGlobalActionSafe(AccessibilityService.GLOBAL_ACTION_BACK)
                "Went back."
            }
            "home" -> {
                ChotuAccessibilityService.performGlobalActionSafe(AccessibilityService.GLOBAL_ACTION_HOME)
                "Went home."
            }
            "recents" -> {
                ChotuAccessibilityService.performGlobalActionSafe(AccessibilityService.GLOBAL_ACTION_RECENTS)
                "Opened recent apps."
            }
            "screenshot" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ChotuAccessibilityService.performGlobalActionSafe(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                    "Screenshot taken."
                } else {
                    "Screenshot requires Android 9+."
                }
            }
            "read" -> ChotuAccessibilityService.readVisibleScreenText() ?: "No readable text on screen."
            else -> "Done."
        }
    }

    private fun resolveWhatsAppPackage(): String? {
        val pm = context.packageManager
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                pm.getPackageInfo(pkg, 0)
                return pkg
            } catch (_: Exception) {}
        }
        return null
    }

    private fun lookupContactPhone(nameQuery: String): String? {
        return try {
            val cr = context.contentResolver
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val cursor = cr.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null, null)
                ?: return null

            val target = nameQuery.lowercase(Locale.ROOT).trim()
            var bestMatch: String? = null
            var bestScore = 0

            cursor.use { c ->
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext()) {
                    val name = c.getString(nameIdx)?.lowercase(Locale.ROOT)?.trim() ?: continue
                    val number = c.getString(numIdx)?.trim() ?: continue
                    val score = when {
                        name == target -> 100
                        name.startsWith(target) -> 80
                        name.contains(target) -> 60
                        target.contains(name) -> 40
                        else -> 0
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bestMatch = number
                    }
                }
            }
            bestMatch
        } catch (_: Exception) {
            null
        }
    }

    private fun normalizePhoneForWhatsApp(raw: String): String {
        val cleaned = raw.replace(Regex("""[^\d+]"""), "")
        return when {
            cleaned.startsWith("+") -> cleaned.substring(1)
            cleaned.length == 10 -> "91$cleaned"
            else -> cleaned
        }
    }

    private fun executeOpenApp(appQuery: String): String {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val apps = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        val target = appQuery.lowercase(Locale.ROOT).trim()

        val alias = when (target) {
            "insta" -> "instagram"
            "yt" -> "youtube"
            "wa" -> "whatsapp"
            "fb" -> "facebook"
            "browser", "internet" -> "chrome"
            "dialer", "phone" -> "phone"
            else -> target
        }

        var bestPkg: String? = null
        var bestScore = 0
        var bestLabel = appQuery

        for (info in apps) {
            val label = info.loadLabel(pm).toString()
            val lowerLabel = label.lowercase(Locale.ROOT)
            val score = when {
                lowerLabel == alias -> 100
                lowerLabel.startsWith(alias) -> 80
                lowerLabel.contains(alias) -> 60
                else -> 0
            }
            if (score > bestScore) {
                bestScore = score
                bestPkg = info.activityInfo.packageName
                bestLabel = label
            }
        }

        return if (bestPkg != null) {
            val launch = pm.getLaunchIntentForPackage(bestPkg)?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            if (launch != null) {
                context.startActivity(launch)
                "Opened $bestLabel."
            } else "Could not launch $bestLabel."
        } else "App '$appQuery' not found."
    }

    private fun executeWebSearch(query: String): String {
        return try {
            val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
                putExtra(SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Searching for $query."
        } catch (_: Exception) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            executeOpenUrl("https://www.google.com/search?q=$encoded")
        }
    }

    private fun executeOpenUrl(url: String): String {
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            "Opened $url."
        } catch (e: Exception) {
            "Could not open URL: ${e.message}"
        }
    }

    private fun executeCall(contactName: String): String {
        val phone = lookupContactPhone(contactName)
        return try {
            val uri = if (phone != null) Uri.parse("tel:$phone") else Uri.parse("tel:")
            context.startActivity(Intent(Intent.ACTION_DIAL, uri).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            if (phone != null) "Dialing $contactName." else "Opened dialer."
        } catch (e: Exception) {
            "Failed to open dialer: ${e.message}"
        }
    }

    private fun executeAlarm(hour: Int, minute: Int, label: String): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Alarm set."
        } catch (e: Exception) {
            "Could not set alarm: ${e.message}"
        }
    }

    private fun executeTimer(seconds: Int, label: String): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Timer set."
        } catch (e: Exception) {
            "Could not set timer: ${e.message}"
        }
    }

    private fun executeFlashlight(enable: Boolean): String {
        return try {
            val camManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = camManager.cameraIdList.firstOrNull() ?: return "No flash found."
            camManager.setTorchMode(cameraId, enable)
            if (enable) "Flashlight is on." else "Flashlight is off."
        } catch (e: Exception) {
            "Could not toggle flashlight: ${e.message}"
        }
    }

    private fun executeSettings(section: String): String {
        val action = when (section) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "wireless" -> Settings.ACTION_WIRELESS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        context.startActivity(Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        return "Opened $section settings."
    }
}
