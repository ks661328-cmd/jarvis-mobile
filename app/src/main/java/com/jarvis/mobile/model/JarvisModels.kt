package com.jarvis.mobile.model

import java.util.UUID

enum class RiskLevel(val label: String) {
    LOW("Low Risk"),
    MEDIUM("Medium Risk"),
    SENSITIVE("Sensitive")
}

enum class PolicyDecision(val label: String) {
    AUTO_EXECUTE("Auto"),
    REQUIRE_CONFIRM("Ask Permission"),
    BLOCKED("Blocked")
}

enum class ActionCategory(
    val title: String,
    val description: String,
    val defaultDecision: PolicyDecision,
    val defaultRisk: RiskLevel
) {
    DEVICE_UTILITY(
        title = "Device Controls",
        description = "Torch, brightness, volume, ringer, alarms, timers, media, battery, storage & calculator",
        defaultDecision = PolicyDecision.AUTO_EXECUTE,
        defaultRisk = RiskLevel.LOW
    ),
    APP_NAVIGATION(
        title = "Apps & Screen",
        description = "Open 50+ apps, YouTube, Maps, Google, screen reader, scroll, screenshot & lock",
        defaultDecision = PolicyDecision.AUTO_EXECUTE,
        defaultRisk = RiskLevel.LOW
    ),
    NOTIFICATIONS_READ(
        title = "Notifications & Clipboard",
        description = "Reads alerts & clipboard (OTPs & PINs stay masked)",
        defaultDecision = PolicyDecision.AUTO_EXECUTE,
        defaultRisk = RiskLevel.LOW
    ),
    NOTES_ROUTINES(
        title = "Notes, Memory & Routines",
        description = "Save/read quick notes, calendar events, and run smart routines",
        defaultDecision = PolicyDecision.AUTO_EXECUTE,
        defaultRisk = RiskLevel.LOW
    ),
    COMMUNICATION(
        title = "Calls, SMS, WhatsApp & Mail",
        description = "Phone calls, SMS, WhatsApp, email drafts",
        defaultDecision = PolicyDecision.AUTO_EXECUTE,
        defaultRisk = RiskLevel.MEDIUM
    ),
    FINANCIAL_UPI(
        title = "Payments & UPI",
        description = "Money transfers, GPay, PhonePe, Paytm, banking",
        defaultDecision = PolicyDecision.REQUIRE_CONFIRM,
        defaultRisk = RiskLevel.SENSITIVE
    ),
    DATA_DESTRUCTION(
        title = "Delete, Clear & Reset",
        description = "Deleting photos, files, contacts, notes, or factory reset",
        defaultDecision = PolicyDecision.REQUIRE_CONFIRM,
        defaultRisk = RiskLevel.SENSITIVE
    ),
    APP_SECURITY(
        title = "Uninstall, SOS & Security",
        description = "Uninstall apps, emergency call, passwords, OTP sharing",
        defaultDecision = PolicyDecision.REQUIRE_CONFIRM,
        defaultRisk = RiskLevel.SENSITIVE
    )
}

enum class JarvisTool(val toolName: String) {
    // Hardware & System
    SET_TORCH("set_torch"),
    SET_ALARM("set_alarm"),
    SET_TIMER("set_timer"),
    SET_VOLUME("set_volume"),
    SET_BRIGHTNESS("set_brightness"),
    SET_RINGER_MODE("set_ringer_mode"),
    MEDIA_CONTROL("media_control"),
    CHECK_BATTERY("check_battery"),
    DEVICE_STATUS("device_status"),
    GET_TIME("get_time"),
    CALCULATE_MATH("calculate_math"),
    OPEN_SETTINGS("open_settings"),

    // Apps, Web & Camera
    OPEN_APP("open_app"),
    OPEN_CAMERA("open_camera"),
    SEARCH_YOUTUBE("search_youtube"),
    SEARCH_GOOGLE("search_google"),
    OPEN_MAPS("open_maps"),

    // Accessibility / Screen control
    ACCESSIBILITY_GLOBAL("accessibility_global"),
    ACCESSIBILITY_CLICK("accessibility_click"),
    ACCESSIBILITY_TYPE("accessibility_type"),
    READ_SCREEN("read_screen"),
    TAKE_SCREENSHOT("take_screenshot"),
    LOCK_SCREEN("lock_screen"),

    // Notifications & Clipboard
    READ_NOTIFICATIONS("read_notifications"),
    CLIPBOARD_READ("clipboard_read"),
    CLIPBOARD_COPY("clipboard_copy"),

    // Notes, Memory, Calendar & Routines
    SAVE_NOTE("save_note"),
    READ_NOTES("read_notes"),
    CLEAR_NOTES("clear_notes"),
    REMEMBER_FACT("remember_fact"),
    RECALL_FACT("recall_fact"),
    CREATE_CALENDAR_EVENT("create_calendar_event"),
    RUN_ROUTINE("run_routine"),

    // Communication
    MAKE_CALL("make_call"),
    SEND_SMS("send_sms"),
    SEND_WHATSAPP("send_whatsapp"),
    SEND_EMAIL("send_email"),

    // Sensitive / Gated
    INITIATE_UPI_PAYMENT("initiate_upi_payment"),
    DELETE_USER_DATA("delete_user_data"),
    UNINSTALL_APP("uninstall_app"),
    SHARE_SENSITIVE_INFO("share_sensitive_info"),
    EMERGENCY_SOS("emergency_sos"),
    FACTORY_RESET_REQUEST("factory_reset_request"),

    // Fallback
    SPEAK_ONLY("speak_only")
}

data class PlannedAction(
    val id: String = UUID.randomUUID().toString(),
    val tool: JarvisTool,
    val category: ActionCategory,
    val params: Map<String, String> = emptyMap(),
    val summary: String,
    val spokenReply: String,
    val source: String = "Offline Brain",
    val rawUtterance: String = ""
)

data class SafetyAssessment(
    val riskLevel: RiskLevel,
    val decision: PolicyDecision,
    val reason: String,
    val requiresBiometric: Boolean
)

data class PendingConfirmation(
    val action: PlannedAction,
    val assessment: SafetyAssessment
)

enum class LogStatus {
    AUTO_EXECUTE,
    AUTO_EXECUTED,
    AWAITING_APPROVAL,
    APPROVED_AND_EXECUTED,
    CANCELLED_BY_USER,
    BLOCKED_BY_POLICY,
    FAILED
}

data class ExecutionLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val utterance: String,
    val actionSummary: String,
    val toolName: String,
    val riskLevel: RiskLevel,
    val status: LogStatus,
    val detail: String,
    val source: String
)

data class JarvisNote(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class JarvisRoutine(
    val id: String = UUID.randomUUID().toString(),
    val triggerPhrase: String,
    val title: String,
    val description: String,
    val commands: List<String>,
    val isBuiltIn: Boolean = false
)

enum class AssistantPhase {
    IDLE,
    WAKE_LISTENING,
    LISTENING,
    THINKING,
    AWAITING_PERMISSION,
    EXECUTING,
    SPEAKING
}
