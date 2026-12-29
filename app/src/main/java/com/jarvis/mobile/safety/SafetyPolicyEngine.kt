package com.jarvis.mobile.safety

import android.content.Context
import com.jarvis.mobile.model.ActionCategory
import com.jarvis.mobile.model.JarvisTool
import com.jarvis.mobile.model.PlannedAction
import com.jarvis.mobile.model.PolicyDecision
import com.jarvis.mobile.model.RiskLevel
import com.jarvis.mobile.model.SafetyAssessment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Policy & Guardrail Engine (v2.0).
 * Every planned action — whether from Gemini AI, WakeWord, Routines, or the offline brain —
 * MUST pass through [assess] before anything runs on the device.
 */
class SafetyPolicyEngine(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _policies = MutableStateFlow(loadPolicies())
    val policies: StateFlow<Map<ActionCategory, PolicyDecision>> = _policies.asStateFlow()

    private val _requireBiometricForSensitive = MutableStateFlow(
        prefs.getBoolean(KEY_BIOMETRIC, true)
    )
    val requireBiometricForSensitive: StateFlow<Boolean> =
        _requireBiometricForSensitive.asStateFlow()

    private val oneTimeApprovals = ConcurrentHashMap<String, Long>()

    private fun loadPolicies(): Map<ActionCategory, PolicyDecision> {
        return ActionCategory.entries.associateWith { category ->
            val saved = prefs.getString("policy_${category.name}", null)
            saved?.let {
                runCatching { PolicyDecision.valueOf(it) }.getOrNull()
            } ?: category.defaultDecision
        }
    }

    fun updatePolicy(category: ActionCategory, decision: PolicyDecision) {
        prefs.edit().putString("policy_${category.name}", decision.name).apply()
        _policies.value = _policies.value.toMutableMap().apply {
            put(category, decision)
        }
    }

    fun setRequireBiometric(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC, enabled).apply()
        _requireBiometricForSensitive.value = enabled
    }

    fun assess(action: PlannedAction): SafetyAssessment {
        val combinedText = buildString {
            append(action.rawUtterance.lowercase())
            append(' ')
            append(action.summary.lowercase())
            append(' ')
            action.params.values.forEach { append(it.lowercase()).append(' ') }
        }

        val sensitiveHit = SENSITIVE_KEYWORDS.firstOrNull { keyword ->
            Regex("\\b${Regex.escape(keyword)}\\b").containsMatchIn(combinedText)
        }

        val effectiveCategory = when {
            action.tool == JarvisTool.INITIATE_UPI_PAYMENT -> ActionCategory.FINANCIAL_UPI

            action.tool in setOf(
                JarvisTool.DELETE_USER_DATA,
                JarvisTool.CLEAR_NOTES,
                JarvisTool.FACTORY_RESET_REQUEST
            ) -> ActionCategory.DATA_DESTRUCTION

            action.tool in setOf(
                JarvisTool.UNINSTALL_APP,
                JarvisTool.SHARE_SENSITIVE_INFO,
                JarvisTool.EMERGENCY_SOS
            ) -> ActionCategory.APP_SECURITY

            sensitiveHit != null && sensitiveHit in PAYMENT_KEYWORDS &&
                action.tool != JarvisTool.OPEN_APP -> ActionCategory.FINANCIAL_UPI

            sensitiveHit != null && sensitiveHit in DELETE_KEYWORDS ->
                ActionCategory.DATA_DESTRUCTION

            sensitiveHit != null && sensitiveHit in SECURITY_KEYWORDS ->
                ActionCategory.APP_SECURITY

            else -> action.category
        }

        val isHighRisk = effectiveCategory.defaultRisk == RiskLevel.SENSITIVE ||
            (sensitiveHit != null && effectiveCategory != ActionCategory.APP_NAVIGATION)

        val configuredDecision = _policies.value[effectiveCategory]
            ?: effectiveCategory.defaultDecision

        val finalDecision = if (
            configuredDecision == PolicyDecision.AUTO_EXECUTE &&
            (action.tool in ALWAYS_CONFIRM_TOOLS ||
                (sensitiveHit != null && sensitiveHit in HARD_GUARD_KEYWORDS))
        ) {
            PolicyDecision.REQUIRE_CONFIRM
        } else {
            configuredDecision
        }

        val riskLevel = when {
            isHighRisk -> RiskLevel.SENSITIVE
            effectiveCategory.defaultRisk == RiskLevel.MEDIUM -> RiskLevel.MEDIUM
            else -> RiskLevel.LOW
        }

        val reason = when {
            action.tool == JarvisTool.INITIATE_UPI_PAYMENT ->
                "Financial / UPI payment action detected. Money cannot be sent without your approval."
            action.tool == JarvisTool.EMERGENCY_SOS ->
                "Emergency SOS call (112) requires confirmation to prevent accidental dialing."
            action.tool == JarvisTool.CLEAR_NOTES ->
                "Clearing all saved notes is permanent. Confirm before deleting."
            action.tool == JarvisTool.DELETE_USER_DATA ->
                "Permanent deletion requested. Jarvis paused to protect your files and photos."
            action.tool == JarvisTool.FACTORY_RESET_REQUEST ->
                "Factory reset is irreversible and strictly requires manual approval."
            action.tool == JarvisTool.UNINSTALL_APP ->
                "App removal changes your phone. Confirm before opening uninstall dialog."
            action.tool == JarvisTool.SHARE_SENSITIVE_INFO ->
                "Sensitive personal data (OTP / PIN / password) detected in command."
            sensitiveHit != null ->
                "Sensitive keyword '$sensitiveHit' detected — safety gate escalated this command."
            finalDecision == PolicyDecision.REQUIRE_CONFIRM ->
                "Your permission rule for '${effectiveCategory.title}' requires confirmation."
            finalDecision == PolicyDecision.BLOCKED ->
                "Your safety policy blocks '${effectiveCategory.title}' actions."
            else ->
                "Safe routine task — auto-executing under '${effectiveCategory.title}' policy."
        }

        return SafetyAssessment(
            riskLevel = riskLevel,
            decision = finalDecision,
            reason = reason,
            requiresBiometric = riskLevel == RiskLevel.SENSITIVE &&
                _requireBiometricForSensitive.value
        )
    }

    fun issueOneTimeApproval(targetKey: String, ttlMs: Long = 15_000L) {
        oneTimeApprovals[targetKey.lowercase()] = System.currentTimeMillis() + ttlMs
    }

    fun consumeOneTimeApproval(targetKey: String): Boolean {
        val now = System.currentTimeMillis()
        val key = targetKey.lowercase()
        val expiry = oneTimeApprovals[key] ?: return false
        oneTimeApprovals.remove(key)
        return now <= expiry
    }

    fun isSensitiveAccessibilityLabel(label: String): Boolean {
        val lower = label.lowercase()
        return ACCESSIBILITY_BLOCKED_LABELS.any { lower.contains(it) }
    }

    companion object {
        private const val PREFS_NAME = "jarvis_safety_prefs"
        private const val KEY_BIOMETRIC = "require_biometric_sensitive"

        private val ALWAYS_CONFIRM_TOOLS = setOf(
            JarvisTool.FACTORY_RESET_REQUEST,
            JarvisTool.SHARE_SENSITIVE_INFO,
            JarvisTool.EMERGENCY_SOS
        )

        private val PAYMENT_KEYWORDS = setOf(
            "pay", "payment", "upi", "gpay", "google pay", "phonepe", "paytm",
            "paisa", "paise", "rupees", "rupaye", "transfer", "bank", "send money"
        )
        private val DELETE_KEYWORDS = setOf(
            "delete", "hatao", "mita", "mitao", "wipe", "erase", "format",
            "factory reset", "clear all", "saare photos", "sab delete"
        )
        private val SECURITY_KEYWORDS = setOf(
            "otp", "pin", "password", "passcode", "cvv", "aadhaar", "pan card",
            "uninstall", "remove app", "disable lock", "turn off lock", "sos"
        )
        private val HARD_GUARD_KEYWORDS = setOf(
            "otp", "pin", "password", "cvv", "factory reset", "erase", "wipe",
            "upi", "send money", "transfer"
        )
        private val SENSITIVE_KEYWORDS = PAYMENT_KEYWORDS + DELETE_KEYWORDS + SECURITY_KEYWORDS

        private val ACCESSIBILITY_BLOCKED_LABELS = listOf(
            "pay now", "send money", "proceed to pay", "confirm payment",
            "enter upi pin", "delete forever", "permanently delete",
            "erase all data", "factory data reset", "uninstall"
        )
    }
}
