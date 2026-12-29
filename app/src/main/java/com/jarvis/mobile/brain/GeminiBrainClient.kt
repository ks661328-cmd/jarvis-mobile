package com.jarvis.mobile.brain

import com.jarvis.mobile.model.ActionCategory
import com.jarvis.mobile.model.JarvisTool
import com.jarvis.mobile.model.PlannedAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Connects to the Gemini Interactions API (`gemini-helium`) with structured
 * function calling across all v2.0 Jarvis tools.
 * Falls back gracefully to [OfflineHinglishBrain] if no API key is set or offline.
 */
class GeminiBrainClient {

    suspend fun planAction(
        utterance: String,
        apiKey: String,
        model: String = DEFAULT_MODEL
    ): PlannedAction = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext OfflineHinglishBrain.parse(utterance)
        }

        runCatching {
            val endpoint = URL("https://generativelanguage.googleapis.com/v1/interactions")
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }

            val payload = JSONObject().apply {
                put("model", model.ifBlank { DEFAULT_MODEL })
                put("system_instruction", SYSTEM_INSTRUCTION)
                put("input", utterance)
                put("tools", buildToolsJson())
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                it.write(payload.toString())
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            if (code !in 200..299) {
                throw IllegalStateException("Gemini API HTTP $code: ${body.take(180)}")
            }

            parseInteractionResponse(body, utterance, model)
        }.getOrElse {
            OfflineHinglishBrain.parse(utterance).copy(
                source = "Offline Fallback (${it.message?.take(36) ?: "Network"})"
            )
        }
    }

    private fun parseInteractionResponse(
        jsonText: String,
        utterance: String,
        model: String
    ): PlannedAction {
        val root = JSONObject(jsonText)
        val steps = root.optJSONArray("steps") ?: JSONArray()

        var textReply: String? = null
        for (i in 0 until steps.length()) {
            val step = steps.optJSONObject(i) ?: continue
            when (step.optString("type")) {
                "function_call" -> {
                    val fnName = step.optString("name")
                    val argsObj = step.optJSONObject("arguments") ?: JSONObject()
                    val params = mutableMapOf<String, String>()
                    argsObj.keys().forEach { key ->
                        params[key] = argsObj.opt(key)?.toString().orEmpty()
                    }
                    val tool = JarvisTool.entries.firstOrNull { it.toolName == fnName }
                        ?: JarvisTool.SPEAK_ONLY
                    val category = categoryForTool(tool)
                    val summary = params["summary"]
                        ?: "${tool.toolName.replace('_', ' ')} ${params.values.joinToString(" ")}".trim()
                    val spoken = params["spoken_reply"]
                        ?: "Samajh gaya sir, '$summary' kar raha hoon."

                    return PlannedAction(
                        tool = tool,
                        category = category,
                        params = params,
                        summary = summary,
                        spokenReply = spoken,
                        source = "Gemini ($model)",
                        rawUtterance = utterance
                    )
                }

                "model_output" -> {
                    val content = step.optJSONArray("content") ?: continue
                    val sb = StringBuilder()
                    for (j in 0 until content.length()) {
                        val item = content.optJSONObject(j) ?: continue
                        if (item.optString("type") == "text") {
                            sb.append(item.optString("text"))
                        }
                    }
                    if (sb.isNotBlank()) textReply = sb.toString().trim()
                }
            }
        }

        return PlannedAction(
            tool = JarvisTool.SPEAK_ONLY,
            category = ActionCategory.DEVICE_UTILITY,
            summary = "Voice reply",
            spokenReply = textReply ?: "Ji sir, bataiye kya karna hai?",
            source = "Gemini ($model)",
            rawUtterance = utterance
        )
    }

    private fun categoryForTool(tool: JarvisTool): ActionCategory = when (tool) {
        JarvisTool.SET_TORCH, JarvisTool.SET_ALARM, JarvisTool.SET_TIMER,
        JarvisTool.SET_VOLUME, JarvisTool.SET_BRIGHTNESS, JarvisTool.SET_RINGER_MODE,
        JarvisTool.MEDIA_CONTROL, JarvisTool.OPEN_SETTINGS, JarvisTool.CHECK_BATTERY,
        JarvisTool.DEVICE_STATUS, JarvisTool.GET_TIME, JarvisTool.CALCULATE_MATH,
        JarvisTool.SPEAK_ONLY -> ActionCategory.DEVICE_UTILITY

        JarvisTool.OPEN_APP, JarvisTool.OPEN_CAMERA, JarvisTool.SEARCH_YOUTUBE,
        JarvisTool.SEARCH_GOOGLE, JarvisTool.OPEN_MAPS, JarvisTool.ACCESSIBILITY_GLOBAL,
        JarvisTool.ACCESSIBILITY_CLICK, JarvisTool.ACCESSIBILITY_TYPE,
        JarvisTool.READ_SCREEN, JarvisTool.TAKE_SCREENSHOT,
        JarvisTool.LOCK_SCREEN -> ActionCategory.APP_NAVIGATION

        JarvisTool.READ_NOTIFICATIONS, JarvisTool.CLIPBOARD_READ,
        JarvisTool.CLIPBOARD_COPY -> ActionCategory.NOTIFICATIONS_READ

        JarvisTool.SAVE_NOTE, JarvisTool.READ_NOTES, JarvisTool.REMEMBER_FACT,
        JarvisTool.RECALL_FACT, JarvisTool.CREATE_CALENDAR_EVENT,
        JarvisTool.RUN_ROUTINE -> ActionCategory.NOTES_ROUTINES

        JarvisTool.MAKE_CALL, JarvisTool.SEND_SMS, JarvisTool.SEND_WHATSAPP,
        JarvisTool.SEND_EMAIL -> ActionCategory.COMMUNICATION

        JarvisTool.INITIATE_UPI_PAYMENT -> ActionCategory.FINANCIAL_UPI
        JarvisTool.DELETE_USER_DATA, JarvisTool.CLEAR_NOTES,
        JarvisTool.FACTORY_RESET_REQUEST -> ActionCategory.DATA_DESTRUCTION

        JarvisTool.UNINSTALL_APP, JarvisTool.SHARE_SENSITIVE_INFO,
        JarvisTool.EMERGENCY_SOS -> ActionCategory.APP_SECURITY
    }

    private fun buildToolsJson(): JSONArray {
        val defs = listOf(
            toolDef("set_torch", "Turn flashlight on/off.", mapOf("enabled" to "true or false")),
            toolDef("set_alarm", "Set an alarm clock.", mapOf("hour" to "0-23", "minute" to "0-59", "time" to "HH:MM")),
            toolDef("set_timer", "Start countdown timer.", mapOf("seconds" to "duration seconds", "label" to "label")),
            toolDef("set_volume", "Adjust volume.", mapOf("mode" to "up, down, max, or mute")),
            toolDef("set_brightness", "Adjust screen brightness.", mapOf("mode" to "low, medium, max, or up")),
            toolDef("set_ringer_mode", "Change ringer mode.", mapOf("mode" to "silent, vibrate, or normal")),
            toolDef("media_control", "Control music playback.", mapOf("action" to "play, pause, next, or previous")),
            toolDef("calculate_math", "Solve arithmetic or percentage.", mapOf("expression" to "math expr", "result" to "numeric answer")),
            toolDef("open_app", "Launch installed app.", mapOf("app" to "App name")),
            toolDef("open_camera", "Open camera or selfie.", mapOf("front" to "true or false")),
            toolDef("open_settings", "Open settings panel.", mapOf("panel" to "wifi, bluetooth, display, sound, airplane, or main")),
            toolDef("search_youtube", "Search/play on YouTube.", mapOf("query" to "Query")),
            toolDef("search_google", "Search Google.", mapOf("query" to "Query")),
            toolDef("open_maps", "Navigate in Google Maps.", mapOf("destination" to "Place")),
            toolDef("accessibility_global", "Screen navigation.", mapOf("action" to "back, home, recents, quick_settings, split_screen, scroll_down, scroll_up")),
            toolDef("accessibility_click", "Tap a button by visible label.", mapOf("label" to "Button text")),
            toolDef("accessibility_type", "Type into focused input field.", mapOf("text" to "Text to type")),
            toolDef("read_screen", "Read active screen text safely.", emptyMap()),
            toolDef("take_screenshot", "Capture screen screenshot.", emptyMap()),
            toolDef("lock_screen", "Lock the device screen.", emptyMap()),
            toolDef("read_notifications", "Read recent notifications safely.", emptyMap()),
            toolDef("clipboard_read", "Read clipboard text safely.", emptyMap()),
            toolDef("clipboard_copy", "Copy text to clipboard.", mapOf("text" to "Text to copy")),
            toolDef("save_note", "Save a quick note.", mapOf("text" to "Note text")),
            toolDef("read_notes", "Read saved notes.", emptyMap()),
            toolDef("remember_fact", "Remember a personal key/value fact.", mapOf("key" to "Short key", "value" to "Value")),
            toolDef("recall_fact", "Recall a remembered fact.", mapOf("query" to "Question")),
            toolDef("create_calendar_event", "Draft a calendar event.", mapOf("title" to "Event title")),
            toolDef("run_routine", "Run a saved routine.", mapOf("routine" to "good morning, night mode, study mode, or driving mode")),
            toolDef("make_call", "Call a contact or number.", mapOf("target" to "Name or number")),
            toolDef("send_sms", "Compose SMS.", mapOf("contact" to "Recipient", "message" to "Message")),
            toolDef("send_whatsapp", "Open WhatsApp draft.", mapOf("contact" to "Recipient", "message" to "Message")),
            toolDef("send_email", "Draft email.", mapOf("subject" to "Subject", "body" to "Body")),
            toolDef("check_battery", "Check battery level.", emptyMap()),
            toolDef("device_status", "Check battery, storage, and network.", emptyMap()),
            toolDef("get_time", "Get current time and date.", emptyMap()),
            toolDef("initiate_upi_payment", "SENSITIVE: Request UPI money transfer.", mapOf("payee" to "Recipient", "amount" to "₹amount", "app" to "Google Pay/PhonePe/Paytm")),
            toolDef("delete_user_data", "SENSITIVE: Request deleting photos/files/contacts.", mapOf("target" to "Target")),
            toolDef("clear_notes", "SENSITIVE: Request deleting all saved notes.", mapOf("target" to "All notes")),
            toolDef("uninstall_app", "SENSITIVE: Request uninstalling an app.", mapOf("app" to "App name")),
            toolDef("share_sensitive_info", "SENSITIVE: Request sharing OTP/PIN/passwords.", mapOf("info_type" to "Type")),
            toolDef("emergency_sos", "SENSITIVE: Request emergency call 112/100/108.", mapOf("number" to "Number")),
            toolDef("factory_reset_request", "SENSITIVE: Request device wipe/reset.", mapOf("target" to "entire device"))
        )
        return JSONArray().apply { defs.forEach { put(it) } }
    }

    private fun toolDef(name: String, description: String, properties: Map<String, String>): JSONObject {
        val props = JSONObject().apply {
            properties.forEach { (k, desc) ->
                put(k, JSONObject().put("type", "string").put("description", desc))
            }
            put("summary", JSONObject().put("type", "string").put("description", "Short 3-7 word summary"))
            put("spoken_reply", JSONObject().put("type", "string").put("description", "Short Hinglish/English reply"))
        }
        return JSONObject().apply {
            put("type", "function")
            put("name", name)
            put("description", description)
            put("parameters", JSONObject().put("type", "object").put("properties", props))
        }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-helium"
        private const val SYSTEM_INSTRUCTION = """
You are Jarvis, an advanced Android voice assistant who understands English, Hindi, and Hinglish.
Pick the single best tool function to fulfill the user's command.
Never disguise payments, UPI transfers, OTP/password sharing, deletion, clearing notes, uninstall, emergency SOS, or factory resets as safe tools — always invoke the dedicated SENSITIVE tool functions so the device's SafetyPolicyEngine can ask permission.
Reply naturally and briefly in Hinglish/English.
"""
    }
}
