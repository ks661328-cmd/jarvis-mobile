package com.jarvis.mobile.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Caches recent notifications so Jarvis can summarize them on voice command.
 * OTP / verification codes are automatically redacted for privacy & safety.
 */
class JarvisNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        val maskedText = maskSensitiveCodes(text)
        val entry = if (title.isNotBlank()) "$title: $maskedText" else maskedText
        recentMessages.add(0, entry)
        while (recentMessages.size > MAX_ITEMS) {
            recentMessages.removeAt(recentMessages.lastIndex)
        }
    }

    private fun maskSensitiveCodes(text: String): String {
        val lower = text.lowercase()
        val looksSensitive = lower.contains("otp") ||
            lower.contains("verification code") ||
            lower.contains("one time password") ||
            lower.contains("cvv") ||
            lower.contains("upi pin")
        return if (looksSensitive) {
            "[Sensitive OTP/code hidden by Jarvis Safety Gate]"
        } else {
            text.replace(Regex("""\b\d{4,8}\b""")) { "[digits hidden]" }
        }
    }

    companion object {
        private const val MAX_ITEMS = 12
        private val recentMessages = CopyOnWriteArrayList<String>()

        fun getRecentSafeSummary(): List<String> = recentMessages.toList()
    }
}
