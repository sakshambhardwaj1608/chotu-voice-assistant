package com.chotu.agent.agent

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * AccessibilityService enabling:
 * - Hands-free WhatsApp Auto-Send when queued by Chotu AI
 * - Global navigation actions (Back, Home, Recents, Screenshot)
 * - Reading visible screen text on demand
 */
class ChotuAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var instance: ChotuAccessibilityService? = null

        @Volatile
        private var pendingMessage: String? = null

        @Volatile
        private var pendingTimestampMs: Long = 0L

        private const val PENDING_TTL_MS = 20_000L

        fun isEnabled(): Boolean = instance != null

        fun queuePendingWhatsAppSend(message: String) {
            pendingMessage = message
            pendingTimestampMs = System.currentTimeMillis()
        }

        fun clearPending() {
            pendingMessage = null
            pendingTimestampMs = 0L
        }

        fun performGlobalActionSafe(actionId: Int): Boolean {
            val svc = instance ?: return false
            return svc.performGlobalAction(actionId)
        }

        fun readVisibleScreenText(): String? {
            val svc = instance ?: return null
            val root = svc.rootInActiveWindow ?: return null
            val sb = StringBuilder()
            collectText(root, sb, 0)
            return sb.toString().trim().take(600).ifEmpty { null }
        }

        private fun collectText(node: AccessibilityNodeInfo, sb: StringBuilder, depth: Int) {
            if (depth > 15 || sb.length > 600) return
            val txt = node.text?.toString()?.trim()
            if (!txt.isNullOrEmpty() && txt.length > 1) {
                if (sb.isNotEmpty()) sb.append(". ")
                sb.append(txt)
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                collectText(child, sb, depth + 1)
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastAutoClickMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i("ChotuAccessibility", "Accessibility agent connected")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pending = pendingMessage ?: return
        if (System.currentTimeMillis() - pendingTimestampMs > PENDING_TTL_MS) {
            clearPending()
            return
        }

        val pkg = event?.packageName?.toString() ?: return
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") return

        val root = rootInActiveWindow ?: return
        tryAutoSend(root, pkg, pending)
    }

    private fun tryAutoSend(root: AccessibilityNodeInfo, pkg: String, expectedMessage: String) {
        val now = System.currentTimeMillis()
        if (now - lastAutoClickMs < 1200L) return

        val entryNodes = root.findAccessibilityNodeInfosByViewId("$pkg:id/entry")
        val hasDraftText = entryNodes.any { node ->
            val txt = node.text?.toString()?.trim().orEmpty()
            txt.isNotEmpty() && (txt.contains(expectedMessage.take(12), ignoreCase = true) || txt.length >= 2)
        }

        if (!hasDraftText) return

        val sendNodes = root.findAccessibilityNodeInfosByViewId("$pkg:id/send")
        val sendBtn = sendNodes.firstOrNull { it.isClickable && it.isEnabled }
            ?: findSendByDescription(root)

        if (sendBtn != null) {
            lastAutoClickMs = now
            handler.postDelayed({
                val clicked = sendBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (clicked) {
                    Log.i("ChotuAccessibility", "Auto-clicked WhatsApp Send button")
                    clearPending()
                }
            }, 350L)
        }
    }

    private fun findSendByDescription(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val desc = node.contentDescription?.toString()?.lowercase()
        if ((desc == "send" || desc == "भेजें") && node.isClickable && node.isEnabled) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findSendByDescription(child)
            if (found != null) return found
        }
        return null
    }
}
