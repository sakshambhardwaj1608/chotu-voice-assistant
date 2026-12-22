package com.chotu.agent.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.agent.AgentExecutor
import com.chotu.agent.agent.ChotuAgentBrain
import com.chotu.agent.data.PrefsManager
import com.chotu.agent.stt.OfflineSpeechManager
import kotlin.math.abs

class AssistantOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var prefs: PrefsManager
    private lateinit var executor: AgentExecutor
    private var speechManager: OfflineSpeechManager? = null

    private var tvStatus: TextView? = null
    private var ivMic: ImageView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        executor = AgentExecutor(this)
        startForegroundNotification()

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_bubble, null)
        tvStatus = overlayView.findViewById(R.id.tvBubbleStatus)
        ivMic = overlayView.findViewById(R.id.ivBubbleMic)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 320
        }

        speechManager = OfflineSpeechManager(
            context = this,
            onPartial = { p ->
                tvStatus?.visibility = View.VISIBLE
                tvStatus?.text = p
            },
            onFinal = { raw ->
                val res = ChotuAgentBrain.process(raw)
                val execInfo = executor.execute(res.action, prefs.whatsappAutoSend)
                tvStatus?.visibility = View.VISIBLE
                tvStatus?.text = execInfo ?: res.replyText
                if (prefs.autoSpeakReplies) {
                    (application as ChotuApplication).ttsManager.speak(
                        res.replyText,
                        prefs.selectedVoice,
                        res.replyIsHindi
                    )
                }
                overlayView.postDelayed({ tvStatus?.visibility = View.GONE }, 3500)
            },
            onRmsChanged = {},
            onError = { err ->
                tvStatus?.visibility = View.VISIBLE
                tvStatus?.text = err
                overlayView.postDelayed({ tvStatus?.visibility = View.GONE }, 2500)
            },
            onStateChanged = { listening ->
                if (listening) {
                    tvStatus?.visibility = View.VISIBLE
                    tvStatus?.text = "Listening..."
                    ivMic?.alpha = 0.7f
                } else {
                    ivMic?.alpha = 1.0f
                }
            }
        )

        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        overlayView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = initX + dx
                    params.y = initY + dy
                    windowManager.updateViewLayout(overlayView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val sm = speechManager
                        if (sm != null) {
                            if (sm.isListening) sm.stopListening() else sm.startListening(prefs.speechLang)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        windowManager.addView(overlayView, params)
    }

    private fun startForegroundNotification() {
        val channelId = "chotu_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Chotu AI Quick Bubble",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("Nova AI Quick Bubble")
            .setContentText("Tap floating mic bubble anytime to talk.")
            .setSmallIcon(R.drawable.ic_mic)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(101, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(101, notification)
        }
    }

    override fun onDestroy() {
        speechManager?.destroy()
        try {
            windowManager.removeView(overlayView)
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
