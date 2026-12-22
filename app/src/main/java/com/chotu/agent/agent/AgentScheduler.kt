package com.chotu.agent.agent

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ScheduledTaskItem(
    val id: Int,
    val commandText: String,
    val triggerAtMs: Long,
    val repeatDaily: Boolean
) {
    fun formattedTime(): String =
        SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date(triggerAtMs))
}

/**
 * Agentic Task Scheduler: schedules reminders, delayed WhatsApp messages, or delayed app launches.
 */
object AgentScheduler {

    private const val PREF_NAME = "nova_scheduled_tasks"
    private const val KEY_TASKS = "tasks_json"

    fun scheduleTask(
        context: Context,
        commandText: String,
        delaySeconds: Long? = null,
        exactHour: Int? = null,
        exactMinute: Int? = null,
        repeatDaily: Boolean = false
    ): ScheduledTaskItem {
        val now = System.currentTimeMillis()
        val triggerMs = when {
            delaySeconds != null && delaySeconds > 0 -> now + delaySeconds * 1000L
            exactHour != null -> {
                val cal = java.util.Calendar.getInstance().apply {
                    set(java.util.Calendar.HOUR_OF_DAY, exactHour)
                    set(java.util.Calendar.MINUTE, exactMinute ?: 0)
                    set(java.util.Calendar.SECOND, 0)
                    if (timeInMillis <= now) add(java.util.Calendar.DAY_OF_YEAR, 1)
                }
                cal.timeInMillis
            }
            else -> now + 60_000L
        }

        val id = ((now / 1000L) % 100000).toInt()
        val item = ScheduledTaskItem(id, commandText.trim(), triggerMs, repeatDaily)

        val list = getTasks(context).toMutableList()
        list.add(0, item)
        saveTasks(context, list)

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScheduledTaskReceiver::class.java).apply {
            putExtra("task_id", id)
            putExtra("command_text", item.commandText)
            putExtra("repeat_daily", repeatDaily)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (repeatDaily) {
            am.setRepeating(AlarmManager.RTC_WAKEUP, triggerMs, AlarmManager.INTERVAL_DAY, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        }

        return item
    }

    fun getTasks(context: Context): List<ScheduledTaskItem> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TASKS, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val out = ArrayList<ScheduledTaskItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                ScheduledTaskItem(
                    id = o.getInt("id"),
                    commandText = o.getString("commandText"),
                    triggerAtMs = o.getLong("triggerAtMs"),
                    repeatDaily = o.optBoolean("repeatDaily", false)
                )
            )
        }
        return out
    }

    fun removeTask(context: Context, id: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            id,
            Intent(context, ScheduledTaskReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am.cancel(pi)
        saveTasks(context, getTasks(context).filterNot { it.id == id })
    }

    private fun saveTasks(context: Context, list: List<ScheduledTaskItem>) {
        val arr = JSONArray()
        for (t in list) {
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("commandText", t.commandText)
                put("triggerAtMs", t.triggerAtMs)
                put("repeatDaily", t.repeatDaily)
            })
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_TASKS, arr.toString()).apply()
    }
}
