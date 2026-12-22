package com.chotu.agent.agent

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.util.Log
import java.net.URLEncoder
import java.util.Locale

/**
 * Executes AgentActions on Android:
 * - Resolves contacts and launches WhatsApp (with Accessibility auto-send queue)
 * - Fuzzy matches installed app names and launches them
 * - Opens URLs / Web Searches
 * - Calls, Alarms, Timers, Settings, Flashlight
 */
class AgentExecutor(private val context: Context) {

    fun execute(action: AgentAction, whatsappAutoSend: Boolean): String? {
        return when (action) {
            is AgentAction.SendWhatsApp -> executeWhatsApp(action.contactName, action.message, whatsappAutoSend)
            is AgentAction.OpenApp -> executeOpenApp(action.appQuery)
            is AgentAction.WebSearch -> executeWebSearch(action.query)
            is AgentAction.OpenUrl -> executeOpenUrl(action.url)
            is AgentAction.MakeCall -> executeCall(action.contactName)
            is AgentAction.SetAlarm -> executeAlarm(action.hour, action.minute, action.label)
            is AgentAction.SetTimer -> executeTimer(action.seconds, action.label)
            is AgentAction.ToggleFlashlight -> executeFlashlight(action.enable)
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
                // Fallback: share text to WhatsApp picker if contact number wasn't found
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                    setPackage(resolveWhatsAppPackage() ?: "com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                "Contact '$contactName' not found in phonebook. Opened WhatsApp picker so you can select them."
            }
        } catch (e: Exception) {
            Log.e("AgentExecutor", "WhatsApp launch error", e)
            "Could not open WhatsApp: ${e.message}"
        }
    }

    private fun resolveWhatsAppPackage(): String? {
        val pm = context.packageManager
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                pm.getPackageInfo(pkg, 0)
                return pkg
            } catch (_: Exception) {
            }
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
            val cursor = cr.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            ) ?: return null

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
        } catch (e: SecurityException) {
            Log.w("AgentExecutor", "Contacts permission missing", e)
            null
        } catch (e: Exception) {
            Log.e("AgentExecutor", "Contact lookup failed", e)
            null
        }
    }

    private fun normalizePhoneForWhatsApp(raw: String): String {
        val cleaned = raw.replace(Regex("""[^\d+]"""), "")
        return when {
            cleaned.startsWith("+") -> cleaned.substring(1)
            cleaned.length == 10 -> "91$cleaned" // Default India country code if 10 digits
            else -> cleaned
        }
    }

    private fun executeOpenApp(appQuery: String): String {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        val target = appQuery.lowercase(Locale.ROOT).trim()

        // Common Hinglish/alias map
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
            val launch = pm.getLaunchIntentForPackage(bestPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launch != null) {
                context.startActivity(launch)
                "Opened $bestLabel."
            } else {
                "Could not launch $bestLabel."
            }
        } else {
            "App '$appQuery' was not found on this phone."
        }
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
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened $url."
        } catch (e: Exception) {
            "Could not open URL: ${e.message}"
        }
    }

    private fun executeCall(contactName: String): String {
        val phone = lookupContactPhone(contactName)
        return try {
            val uri = if (phone != null) Uri.parse("tel:$phone") else Uri.parse("tel:")
            val intent = Intent(Intent.ACTION_DIAL, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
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
            val cameraId = camManager.cameraIdList.firstOrNull()
                ?: return "No camera flash found."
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
            else -> Settings.ACTION_SETTINGS
        }
        context.startActivity(Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        return "Opened $section settings."
    }
}
