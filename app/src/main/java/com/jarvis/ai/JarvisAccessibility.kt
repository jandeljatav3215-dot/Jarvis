package com.jarvis.ai

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Short-lived permission slip: JARVIS "arms" it for 30 seconds right after it opens a WhatsApp chat with a prepared message. */
object AutoSend {
    @Volatile var until = 0L

    fun arm() { until = System.currentTimeMillis() + 30_000 }
    fun armed(): Boolean = System.currentTimeMillis() < until

    fun serviceEnabled(ctx: Context): Boolean {
        val s: String = (try {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (e: Exception) {
            null
        }) ?: return false
        val cls = JarvisAccessibility::class.java.name
        return s.split(':').any { it.equals("${ctx.packageName}/$cls", true) || it.equals("${ctx.packageName}/.JarvisAccessibility", true) }
    }
}

/**
 * Optional helper (user switches it on in Accessibility settings). It only listens to WhatsApp windows
 * and does exactly one thing: tap the Send button after JARVIS prepared a message. No boot receiver,
 * no foreground service, nothing runs unless the user enabled it, and it is off by default.
 */
class JarvisAccessibility : AccessibilityService() {
    private var lastTry = 0L

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        try {
            if (e == null || !AutoSend.armed()) return
            val pkg = e.packageName?.toString() ?: return
            if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") return
            val now = System.currentTimeMillis()
            if (now - lastTry < 500) return
            lastTry = now
            val root = rootInActiveWindow ?: return
            val node = findSend(root) ?: return
            if (clickUp(node)) {
                AutoSend.until = 0
                Jarvis.status.value = "WhatsApp में भेजने का बटन दबा दिया। चैट में जाँच लीजिए।"
            }
        } catch (_: Throwable) {
        }
    }

    private fun findSend(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        for (id in listOf("com.whatsapp:id/send", "com.whatsapp.w4b:id/send")) {
            root.findAccessibilityNodeInfosByViewId(id)?.firstOrNull()?.let { return it }
        }
        for (label in listOf("Send", "भेजें", "भेजे")) {
            root.findAccessibilityNodeInfosByText(label)?.firstOrNull { it.isEnabled }?.let { return it }
        }
        return null
    }

    private fun clickUp(start: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = start
        var depth = 0
        while (x != null && depth < 4) {
            if (x.isClickable) return x.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            x = x.parent
            depth++
        }
        return false
    }

    override fun onInterrupt() {}
}
