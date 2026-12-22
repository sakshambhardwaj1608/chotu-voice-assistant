package com.chotu.agent.agent

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.ui.MainActivity

class ScheduledTaskReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getIntExtra("task_id", 0)
        val cmd = intent.getStringExtra("command_text").orEmpty()
        val repeatDaily = intent.getBooleanExtra("repeat_daily", false)
        if (cmd.isEmpty()) return

        if (!repeatDaily && taskId != 0) {
            AgentScheduler.removeTask(context, taskId)
        }

        val prefs = PrefsManager(context)
        val executor = AgentExecutor(context)
        val result = ChotuAgentBrain.process(cmd)

        // Execute scheduled action if it's not just a spoken reminder
        if (result.action !is AgentAction.SpeakReply) {
            executor.execute(result.action, prefs.whatsappAutoSend)
        }

        val notifyText = if (result.action is AgentAction.SpeakReply) "Reminder: $cmd" else "${result.replyText} ($cmd)"
        showNotification(context, taskId, notifyText)

        val app = context.applicationContext as? ChotuApplication
        app?.ttsManager?.speak(notifyText, prefs.selectedVoice, result.replyIsHindi)
    }

    private fun showNotification(context: Context, id: Int, text: String) {
        val channelId = "nova_tasks_channel"
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Nova Scheduled Tasks", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val pi = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(context, channelId)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context)
        }
        val notif = builder
            .setContentTitle("Nova AI Scheduled Task")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_mic)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(400 + id, notif)
    }
}
