package com.jarvis.mobile.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.mobile.safety.SafetyPolicyEngine

/**
 * Screen automation engine inspired by Jarvis (v2.0).
 * Supports Back, Home, Recents, Notifications, Quick Settings, Scroll,
 * Lock Screen (API 28+), Screenshot (API 30+), Read Screen (with OTP masking),
 * Type into focused field, and guarded Click-by-Text.
 */
class JarvisAccessibilityService : AccessibilityService() {

    private lateinit var safetyGuard: SafetyPolicyEngine

    override fun onServiceConnected() {
        super.onServiceConnected()
        safetyGuard = SafetyPolicyEngine(applicationContext)
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    fun performScreenAction(action: String): Boolean {
        return when (action.lowercase()) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "split_screen" -> performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            "lock_screen" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                } else {
                    false
                }
            }
            "screenshot" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                screenshot.hardwareBuffer.close()
                            }
                            override fun onFailure(errorCode: Int) = Unit
                        }
                    )
                    true
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                } else {
                    false
                }
            }
            "scroll_down" -> dispatchSwipe(startYFraction = 0.75f, endYFraction = 0.25f)
            "scroll_up" -> dispatchSwipe(startYFraction = 0.25f, endYFraction = 0.75f)
            else -> false
        }
    }

    fun readScreenText(maxChars: Int = 500): String {
        val root = rootInActiveWindow ?: return ""
        val collected = mutableListOf<String>()
        collectVisibleText(root, collected, maxItems = 40)
        val joined = collected.joinToString(". ")
            .replace(Regex("""\b\d{4,8}\b""")) { "[digits hidden]" }
        return joined.take(maxChars)
    }

    private fun collectVisibleText(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        maxItems: Int
    ) {
        if (node == null || out.size >= maxItems) return
        val txt = node.text?.toString()?.trim().orEmpty()
        if (txt.isNotBlank() && txt.length in 2..120 && !node.isPassword) {
            if (!out.contains(txt)) out.add(txt)
        }
        for (i in 0 until node.childCount) {
            collectVisibleText(node.getChild(i), out, maxItems)
        }
    }

    fun clickNodeByText(targetText: String, approvedSensitive: Boolean = false): Boolean {
        if (!approvedSensitive && safetyGuard.isSensitiveAccessibilityLabel(targetText)) {
            return false
        }
        val root = rootInActiveWindow ?: return false
        val match = findNode(root, targetText.lowercase()) ?: return false
        return if (match.isClickable) {
            match.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            match.parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
        }
    }

    fun typeIntoFocusedField(text: String): Boolean {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findNode(node: AccessibilityNodeInfo?, lowerQuery: String): AccessibilityNodeInfo? {
        if (node == null) return null
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (text.contains(lowerQuery) || desc.contains(lowerQuery)) return node
        for (i in 0 until node.childCount) {
            val found = findNode(node.getChild(i), lowerQuery)
            if (found != null) return found
        }
        return null
    }

    private fun dispatchSwipe(startYFraction: Float, endYFraction: Float): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val path = Path().apply {
            moveTo(x, metrics.heightPixels * startYFraction)
            lineTo(x, metrics.heightPixels * endYFraction)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 280))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile
        var instance: JarvisAccessibilityService? = null
            private set
    }
}
