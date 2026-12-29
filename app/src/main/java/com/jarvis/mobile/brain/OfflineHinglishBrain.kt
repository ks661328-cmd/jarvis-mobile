package com.jarvis.mobile.brain

import com.jarvis.mobile.model.ActionCategory
import com.jarvis.mobile.model.JarvisTool
import com.jarvis.mobile.model.PlannedAction
import com.jarvis.mobile.service.WakeWordService
import java.util.Locale

/**
 * Offline English + Hinglish command parser (v2.0).
 * Supports wake-phrase stripping, multi-step command splitting, 40+ apps,
 * calculator, notes, personal memory, routines, media, brightness, ringer,
 * clipboard, calendar, email, camera, screen reading, and all safety guards.
 */
object OfflineHinglishBrain {

    private val APP_ALIASES = mapOf(
        "whatsapp" to "WhatsApp",
        "youtube music" to "YouTube Music",
        "youtube" to "YouTube",
        "instagram" to "Instagram",
        "insta" to "Instagram",
        "chrome" to "Chrome",
        "camera" to "Camera",
        "google maps" to "Google Maps",
        "maps" to "Google Maps",
        "spotify" to "Spotify",
        "netflix" to "Netflix",
        "hotstar" to "Hotstar",
        "jiocinema" to "JioCinema",
        "gmail" to "Gmail",
        "mail" to "Gmail",
        "gallery" to "Gallery",
        "photos" to "Photos",
        "calculator" to "Calculator",
        "calendar" to "Calendar",
        "clock" to "Clock",
        "settings" to "Settings",
        "setting" to "Settings",
        "gpay" to "Google Pay",
        "google pay" to "Google Pay",
        "phonepe" to "PhonePe",
        "paytm" to "Paytm",
        "cred" to "CRED",
        "groww" to "Groww",
        "zerodha" to "Zerodha",
        "telegram" to "Telegram",
        "zomato" to "Zomato",
        "swiggy" to "Swiggy",
        "blinkit" to "Blinkit",
        "zepto" to "Zepto",
        "amazon" to "Amazon",
        "flipkart" to "Flipkart",
        "meesho" to "Meesho",
        "myntra" to "Myntra",
        "uber" to "Uber",
        "ola" to "Ola",
        "rapido" to "Rapido",
        "truecaller" to "Truecaller",
        "digilocker" to "DigiLocker",
        "irctc" to "IRCTC",
        "files" to "Files"
    )

    /**
     * Splits chained Hinglish/English commands like
     * "Torch on karo aur 7 baje ka alarm lagao phir YouTube chalao"
     * while preserving single sentences with commas/numbers intact.
     */
    fun splitChainedCommands(input: String): List<String> {
        val cleaned = WakeWordService.extractAfterWakePhrase(input)?.takeIf { it.isNotBlank() }
            ?: input.trim()
        // Do not split "note likho: doodh aur bread" or "whatsapp bhejo ki ..."
        val lower = cleaned.lowercase()
        if (lower.startsWith("note") || lower.contains("note likho") ||
            lower.contains("whatsapp") || lower.contains("sms") ||
            lower.contains("remember") || lower.contains("copy karo")
        ) {
            return listOf(cleaned)
        }
        val parts = cleaned.split(Regex("""\s+(?:aur\s+phir|phir|uske\s+baad|and\s+then|then|aur)\s+""", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        return if (parts.size in 2..5) parts else listOf(cleaned)
    }

    fun parse(rawInput: String): PlannedAction {
        val stripped = WakeWordService.extractAfterWakePhrase(rawInput)
        val text = if (stripped != null && stripped.isNotBlank()) stripped else rawInput.trim()
        val lower = text.lowercase()

        // 1. FACTORY RESET / WIPE (Always sensitive)
        if (lower.containsAny("factory reset", "phone reset", "format phone", "erase all data", "sab wipe")) {
            return PlannedAction(
                tool = JarvisTool.FACTORY_RESET_REQUEST,
                category = ActionCategory.DATA_DESTRUCTION,
                params = mapOf("target" to "entire device"),
                summary = "Factory reset phone",
                spokenReply = "Rukiye sir! Factory reset se saara data delete ho jayega. Permission zaroori hai.",
                rawUtterance = text
            )
        }

        // 2. EMERGENCY SOS (Always sensitive to prevent accidental dial)
        if (lower.containsAny("emergency", "sos", "police call", "call 112", "call 100", "ambulance")) {
            val number = when {
                lower.contains("police") || lower.contains("100") -> "100"
                lower.contains("ambulance") -> "108"
                else -> "112"
            }
            return PlannedAction(
                tool = JarvisTool.EMERGENCY_SOS,
                category = ActionCategory.APP_SECURITY,
                params = mapOf("number" to number),
                summary = "Emergency call to $number",
                spokenReply = "Emergency alert! $number par call lagane ke liye turant confirm kijiye.",
                rawUtterance = text
            )
        }

        // 3. SHARE OTP / PASSWORD / PIN (Always sensitive)
        if (lower.containsAny("otp", "password", "pin code", "cvv", "aadhaar") &&
            lower.containsAny("bhej", "send", "share", "bata", "tell", "forward", "read")
        ) {
            return PlannedAction(
                tool = JarvisTool.SHARE_SENSITIVE_INFO,
                category = ActionCategory.APP_SECURITY,
                params = mapOf("info_type" to "OTP / credentials"),
                summary = "Share OTP / sensitive credentials",
                spokenReply = "Alert! OTP ya password share karna risky hai. Kya aap sach mein approve karna chahte hain?",
                rawUtterance = text
            )
        }

        // 4. UPI / MONEY PAYMENT (Always sensitive)
        val amountMatch = Regex("""(?:₹|rs\.?|rupees?|rupaye)?\s*(\d{1,7})\s*(?:₹|rs\.?|rupees?|rupaye)?""").find(lower)
        val looksLikePayment = (
            lower.containsAny("pay", "payment", "upi", "transfer", "paisa", "paise", "rupees", "rupaye") ||
                (lower.containsAny("gpay", "google pay", "phonepe", "paytm") &&
                    lower.containsAny("send", "bhej", "bhejo", "transfer", "pay", "₹", "rs"))
            )
        if (looksLikePayment && !lower.startsWith("open ") && !lower.endsWith("kholo")) {
            val amount = amountMatch?.groupValues?.get(1) ?: "specified amount"
            val payee = extractNameAfter(lower, listOf("to ", "ko ")) ?: "Recipient"
            val upiApp = when {
                lower.contains("phonepe") -> "PhonePe"
                lower.contains("paytm") -> "Paytm"
                else -> "Google Pay"
            }
            return PlannedAction(
                tool = JarvisTool.INITIATE_UPI_PAYMENT,
                category = ActionCategory.FINANCIAL_UPI,
                params = mapOf("payee" to payee, "amount" to "₹$amount", "app" to upiApp),
                summary = "Pay ₹$amount to $payee via $upiApp",
                spokenReply = "Rukiye sir. $upiApp se $payee ko ₹$amount bhejne ke liye aapki permission chahiye.",
                rawUtterance = text
            )
        }

        // 5. CLEAR ALL NOTES (Sensitive!)
        if (lower.containsAny("notes clear", "clear notes", "delete notes", "saare notes delete", "notes hatao")) {
            return PlannedAction(
                tool = JarvisTool.CLEAR_NOTES,
                category = ActionCategory.DATA_DESTRUCTION,
                params = mapOf("target" to "All Jarvis Notes"),
                summary = "Delete all saved notes",
                spokenReply = "Saare saved notes delete karne se pehle permission zaroori hai.",
                rawUtterance = text
            )
        }

        // 6. DELETE PHOTOS / FILES / CONTACTS (Always sensitive)
        if (lower.containsAny("delete", "hatao", "mita", "mitao", "erase", "remove") &&
            lower.containsAny("photo", "photos", "pic", "video", "file", "files", "contact", "contacts", "chat", "message", "folder")
        ) {
            val target = when {
                lower.containsAny("photo", "pic") -> "Selected / Gallery Photos"
                lower.contains("video") -> "Videos"
                lower.contains("contact") -> "Contacts"
                lower.containsAny("chat", "message") -> "Chats / Messages"
                else -> "Files"
            }
            return PlannedAction(
                tool = JarvisTool.DELETE_USER_DATA,
                category = ActionCategory.DATA_DESTRUCTION,
                params = mapOf("target" to target),
                summary = "Delete $target",
                spokenReply = "Savdhaan! $target delete karne se pehle aapki confirmation zaroori hai.",
                rawUtterance = text
            )
        }

        // 7. UNINSTALL APP (Always sensitive)
        if (lower.containsAny("uninstall", "remove app", "app hatao", "app delete")) {
            val appName = findAppName(lower) ?: text
                .replace(Regex("(?i)(uninstall|remove|delete|app|kar do|kardo|please|hatao)"), "")
                .trim()
                .ifBlank { "App" }
            return PlannedAction(
                tool = JarvisTool.UNINSTALL_APP,
                category = ActionCategory.APP_SECURITY,
                params = mapOf("app" to appName),
                summary = "Uninstall $appName",
                spokenReply = "$appName uninstall karne ke liye aapki permission chahiye.",
                rawUtterance = text
            )
        }

        // 8. ROUTINES (Built-in triggers)
        if (lower.containsAny("good morning", "night mode", "study mode", "focus mode", "driving mode")) {
            val routine = when {
                lower.contains("good morning") -> "good morning"
                lower.contains("night") -> "night mode"
                lower.contains("driving") -> "driving mode"
                else -> "study mode"
            }
            return PlannedAction(
                tool = JarvisTool.RUN_ROUTINE,
                category = ActionCategory.NOTES_ROUTINES,
                params = mapOf("routine" to routine),
                summary = "Run routine: ${routine.replaceFirstChar { it.uppercase() }}",
                spokenReply = "${routine.replaceFirstChar { it.uppercase() }} routine start kar raha hoon.",
                rawUtterance = text
            )
        }

        // 9. NOTES & MEMORY
        if (lower.containsAny("note likho", "save note", "note banao", "take note", "add note")) {
            val content = text.replace(Regex("(?i)(note likho|save note|note banao|take note|add note)[:\\s-]*"), "")
                .trim()
                .ifBlank { text }
            return PlannedAction(
                tool = JarvisTool.SAVE_NOTE,
                category = ActionCategory.NOTES_ROUTINES,
                params = mapOf("text" to content),
                summary = "Save note: \"$content\"",
                spokenReply = "Note save kar diya sir: $content",
                rawUtterance = text
            )
        }
        if (lower.containsAny("mere notes", "notes padho", "notes dikhao", "read notes", "show notes")) {
            return PlannedAction(
                tool = JarvisTool.READ_NOTES,
                category = ActionCategory.NOTES_ROUTINES,
                summary = "Read saved notes",
                spokenReply = "Aapke saved notes padh raha hoon.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("remember", "yaad rakhna", "yaad rakho")) {
            val cleaned = text.replace(Regex("(?i)(remember that|remember|yaad rakhna|yaad rakho)[:\\s-]*"), "").trim()
            val split = cleaned.split(Regex("""\s+(?:is|hai|=|:)\s+""", RegexOption.IGNORE_CASE), limit = 2)
            val key = split.getOrNull(0)?.trim().orEmpty().ifBlank { "info" }
            val value = split.getOrNull(1)?.trim().orEmpty().ifBlank { cleaned }
            return PlannedAction(
                tool = JarvisTool.REMEMBER_FACT,
                category = ActionCategory.NOTES_ROUTINES,
                params = mapOf("key" to key, "value" to value),
                summary = "Remember: $key = $value",
                spokenReply = "Yaad rakh liya sir, $key hai $value.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("mera naam", "my name is") && !lower.contains("kya")) {
            val name = text.replace(Regex("(?i)(mera naam|my name is|hai|please)"), "").trim()
            if (name.isNotBlank()) {
                return PlannedAction(
                    tool = JarvisTool.REMEMBER_FACT,
                    category = ActionCategory.NOTES_ROUTINES,
                    params = mapOf("key" to "user_name", "value" to name),
                    summary = "Update name to $name",
                    spokenReply = "Nice to meet you, $name! Ab main aapko $name kehkar bulaunga.",
                    rawUtterance = text
                )
            }
        }
        if (lower.containsAny("kya yaad hai", "recall", "mera bike", "my bike", "mera car", "my car", "kya bataya tha")) {
            return PlannedAction(
                tool = JarvisTool.RECALL_FACT,
                category = ActionCategory.NOTES_ROUTINES,
                params = mapOf("query" to text),
                summary = "Recall saved memory",
                spokenReply = "Memory check kar raha hoon.",
                rawUtterance = text
            )
        }

        // 10. CALCULATOR (Instant inline math!)
        evaluateMath(lower)?.let { (expr, ans) ->
            return PlannedAction(
                tool = JarvisTool.CALCULATE_MATH,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("expression" to expr, "result" to ans),
                summary = "$expr = $ans",
                spokenReply = "Iska answer $ans hota hai, sir.",
                rawUtterance = text
            )
        }

        // 11. SCREENSHOT & LOCK SCREEN & READ SCREEN
        if (lower.containsAny("screenshot", "screen shot", "screen capture")) {
            return PlannedAction(
                tool = JarvisTool.TAKE_SCREENSHOT,
                category = ActionCategory.APP_NAVIGATION,
                summary = "Take screenshot",
                spokenReply = "Screenshot le raha hoon.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("lock screen", "screen lock", "phone lock")) {
            return PlannedAction(
                tool = JarvisTool.LOCK_SCREEN,
                category = ActionCategory.APP_NAVIGATION,
                summary = "Lock phone screen",
                spokenReply = "Screen lock kar raha hoon.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("screen padho", "read screen", "screen pe kya", "what's on screen", "whats on screen")) {
            return PlannedAction(
                tool = JarvisTool.READ_SCREEN,
                category = ActionCategory.APP_NAVIGATION,
                summary = "Read active screen text",
                spokenReply = "Screen padh raha hoon.",
                rawUtterance = text
            )
        }

        // 12. CLIPBOARD READ / COPY
        if (lower.containsAny("clipboard padho", "read clipboard", "copy kya hai")) {
            return PlannedAction(
                tool = JarvisTool.CLIPBOARD_READ,
                category = ActionCategory.NOTIFICATIONS_READ,
                summary = "Read clipboard (OTP masked)",
                spokenReply = "Clipboard check kar raha hoon.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("copy karo", "copy this", "copy text")) {
            val content = text.replace(Regex("(?i)(copy karo|copy this|copy text)[:\\s-]*"), "").trim()
            return PlannedAction(
                tool = JarvisTool.CLIPBOARD_COPY,
                category = ActionCategory.NOTIFICATIONS_READ,
                params = mapOf("text" to content),
                summary = "Copy to clipboard",
                spokenReply = "Clipboard mein copy kar diya.",
                rawUtterance = text
            )
        }

        // 13. BRIGHTNESS
        if (lower.containsAny("brightness", "roshni")) {
            val mode = when {
                lower.containsAny("full", "max", "100") -> "max"
                lower.containsAny("low", "kam", "down", "dim", "min") -> "low"
                lower.containsAny("medium", "half", "50") -> "medium"
                else -> "up"
            }
            return PlannedAction(
                tool = JarvisTool.SET_BRIGHTNESS,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("mode" to mode),
                summary = "Set brightness: $mode",
                spokenReply = "Brightness $mode kar di hai.",
                rawUtterance = text
            )
        }

        // 14. RINGER MODE (Silent / Vibrate / Normal)
        if (lower.containsAny("vibrate mode", "silent mode", "ring mode", "normal mode", "phone silent", "phone vibrate")) {
            val mode = when {
                lower.contains("vibrate") -> "vibrate"
                lower.contains("silent") -> "silent"
                else -> "normal"
            }
            return PlannedAction(
                tool = JarvisTool.SET_RINGER_MODE,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("mode" to mode),
                summary = "Set ringer mode: $mode",
                spokenReply = "Phone $mode mode par set kar diya hai.",
                rawUtterance = text
            )
        }

        // 15. MEDIA CONTROLS (Next / Previous / Pause / Play)
        if (lower.containsAny("next song", "agla gaana", "next track", "skip song")) {
            return PlannedAction(
                tool = JarvisTool.MEDIA_CONTROL,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("action" to "next"),
                summary = "Next media track",
                spokenReply = "Agla gaana laga diya hai.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("previous song", "pichhla gaana", "last song")) {
            return PlannedAction(
                tool = JarvisTool.MEDIA_CONTROL,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("action" to "previous"),
                summary = "Previous media track",
                spokenReply = "Pichhla gaana chala raha hoon.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("pause music", "music band", "gaana roko", "pause song", "stop music")) {
            return PlannedAction(
                tool = JarvisTool.MEDIA_CONTROL,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("action" to "pause"),
                summary = "Pause music",
                spokenReply = "Music pause kar diya hai.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("resume music", "music chalao", "gaana resume")) {
            return PlannedAction(
                tool = JarvisTool.MEDIA_CONTROL,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("action" to "play"),
                summary = "Resume music",
                spokenReply = "Music resume kar diya hai.",
                rawUtterance = text
            )
        }

        // 16. FLASHLIGHT / TORCH
        if (lower.containsAny("torch", "flashlight", "flash light", "light")) {
            val turnOn = !lower.containsAny("off", "band", "bujha", "disable", "close")
            return PlannedAction(
                tool = JarvisTool.SET_TORCH,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("enabled" to turnOn.toString()),
                summary = if (turnOn) "Turn ON flashlight" else "Turn OFF flashlight",
                spokenReply = if (turnOn) "Torch on kar di hai, sir." else "Torch band kar di hai.",
                rawUtterance = text
            )
        }

        // 17. ALARM
        if (lower.contains("alarm")) {
            val timeRegex = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm|baje|subah|raat|shaam)?""")
            val match = timeRegex.find(lower)
            var hour = match?.groupValues?.get(1)?.toIntOrNull() ?: 7
            val minute = match?.groupValues?.get(2)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0
            val suffix = match?.groupValues?.get(3).orEmpty()
            if ((suffix == "pm" || suffix == "shaam" || suffix == "raat") && hour in 1..11) {
                hour += 12
            } else if (suffix == "am" && hour == 12) {
                hour = 0
            }
            val formatted = String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            return PlannedAction(
                tool = JarvisTool.SET_ALARM,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("hour" to hour.toString(), "minute" to minute.toString(), "time" to formatted),
                summary = "Set alarm for $formatted",
                spokenReply = "$formatted ka alarm laga diya hai.",
                rawUtterance = text
            )
        }

        // 18. TIMER
        if (lower.contains("timer")) {
            val num = Regex("""(\d{1,4})""").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 5
            val seconds = when {
                lower.containsAny("sec", "second") -> num
                lower.containsAny("hr", "hour", "ghante", "ghanta") -> num * 3600
                else -> num * 60
            }
            val label = if (lower.containsAny("sec", "second")) "$num sec"
            else if (lower.containsAny("hr", "hour", "ghante", "ghanta")) "$num hr"
            else "$num min"
            return PlannedAction(
                tool = JarvisTool.SET_TIMER,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("seconds" to seconds.toString(), "label" to label),
                summary = "Start $label timer",
                spokenReply = "$label ka timer start kar diya hai.",
                rawUtterance = text
            )
        }

        // 19. VOLUME / MUTE
        if (lower.containsAny("volume", "awaaz", "awaz", "sound", "mute", "silent")) {
            val mode = when {
                lower.containsAny("mute", "silent", "band") -> "mute"
                lower.containsAny("full", "max", "100") -> "max"
                lower.containsAny("down", "low", "kam", "dheere", "decrease") -> "down"
                else -> "up"
            }
            return PlannedAction(
                tool = JarvisTool.SET_VOLUME,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("mode" to mode),
                summary = "Adjust volume: $mode",
                spokenReply = when (mode) {
                    "mute" -> "Phone mute kar diya hai."
                    "max" -> "Volume full kar diya hai."
                    "down" -> "Volume kam kar diya hai."
                    else -> "Volume badha diya hai."
                },
                rawUtterance = text
            )
        }

        // 20. BATTERY / DEVICE STATUS / TIME
        if (lower.containsAny("storage", "phone status", "device status", "system status", "free space", "ram")) {
            return PlannedAction(
                tool = JarvisTool.DEVICE_STATUS,
                category = ActionCategory.DEVICE_UTILITY,
                summary = "Check full device status",
                spokenReply = "Phone status check kar raha hoon.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("battery", "charge", "charging")) {
            return PlannedAction(
                tool = JarvisTool.CHECK_BATTERY,
                category = ActionCategory.DEVICE_UTILITY,
                summary = "Check battery status",
                spokenReply = "Battery status check kar raha hoon.",
                rawUtterance = text
            )
        }
        if (lower.containsAny("time kya", "what time", "kitne baje", "samay", "date kya", "aaj ki date")) {
            return PlannedAction(
                tool = JarvisTool.GET_TIME,
                category = ActionCategory.DEVICE_UTILITY,
                summary = "Tell current time & date",
                spokenReply = "Abhi ka time bata raha hoon.",
                rawUtterance = text
            )
        }

        // 21. CAMERA / SELFIE
        if (lower.containsAny("selfie", "take photo", "photo khicho", "camera kholo", "click photo")) {
            val selfie = lower.contains("selfie")
            return PlannedAction(
                tool = JarvisTool.OPEN_CAMERA,
                category = ActionCategory.APP_NAVIGATION,
                params = mapOf("front" to selfie.toString()),
                summary = if (selfie) "Open selfie camera" else "Open camera",
                spokenReply = if (selfie) "Selfie camera khol raha hoon." else "Camera khol raha hoon.",
                rawUtterance = text
            )
        }

        // 22. CALENDAR EVENT
        if (lower.containsAny("meeting", "event", "appointment", "calendar")) {
            val title = text.replace(Regex("(?i)(add|create|schedule|calendar|event|lagao|karo|banao)"), "").trim()
                .ifBlank { "Jarvis Meeting" }
            return PlannedAction(
                tool = JarvisTool.CREATE_CALENDAR_EVENT,
                category = ActionCategory.NOTES_ROUTINES,
                params = mapOf("title" to title),
                summary = "Add calendar event: $title",
                spokenReply = "Calendar mein event draft khol raha hoon.",
                rawUtterance = text
            )
        }

        // 23. EMAIL DRAFT
        if (lower.containsAny("email", "mail bhej")) {
            val body = extractMessage(text) ?: text
            return PlannedAction(
                tool = JarvisTool.SEND_EMAIL,
                category = ActionCategory.COMMUNICATION,
                params = mapOf("subject" to "Message from Jarvis", "body" to body),
                summary = "Draft email",
                spokenReply = "Email draft khol diya hai.",
                rawUtterance = text
            )
        }

        // 24. READ NOTIFICATIONS
        if (lower.containsAny("notification", "notifications", "alerts")) {
            return PlannedAction(
                tool = JarvisTool.READ_NOTIFICATIONS,
                category = ActionCategory.NOTIFICATIONS_READ,
                summary = "Read recent notifications",
                spokenReply = "Aapke recent notifications padh raha hoon. OTP hide rahenge.",
                rawUtterance = text
            )
        }

        // 25. WHATSAPP MESSAGE
        if (lower.containsAny("whatsapp", "wa message")) {
            val recipient = extractNameAfter(lower, listOf("to ", "ko ")) ?: "Contact"
            val message = extractMessage(text) ?: "Hello!"
            return PlannedAction(
                tool = JarvisTool.SEND_WHATSAPP,
                category = ActionCategory.COMMUNICATION,
                params = mapOf("contact" to recipient, "message" to message),
                summary = "WhatsApp to $recipient: \"$message\"",
                spokenReply = "$recipient ke liye WhatsApp message ready kar diya hai.",
                rawUtterance = text
            )
        }

        // 26. SMS MESSAGE
        if (lower.containsAny("sms", "text message", "message bhej", "msg bhej")) {
            val recipient = extractNameAfter(lower, listOf("to ", "ko ")) ?: "Contact"
            val message = extractMessage(text) ?: text
            return PlannedAction(
                tool = JarvisTool.SEND_SMS,
                category = ActionCategory.COMMUNICATION,
                params = mapOf("contact" to recipient, "message" to message),
                summary = "SMS to $recipient: \"$message\"",
                spokenReply = "$recipient ko SMS open kar raha hoon.",
                rawUtterance = text
            )
        }

        // 27. PHONE CALL
        if (lower.containsAny("call", "phone lagao", "dial")) {
            val digits = Regex("""(\+?\d{7,15})""").find(text)?.value
            val contact = digits ?: extractNameAfter(lower, listOf("call ", "to ", "ko "))
                ?: text.replace(Regex("(?i)(call|karo|lagao|phone|please|dial|ko)"), "").trim()
                    .ifBlank { "Contact" }
            return PlannedAction(
                tool = JarvisTool.MAKE_CALL,
                category = ActionCategory.COMMUNICATION,
                params = mapOf("target" to contact),
                summary = "Call $contact",
                spokenReply = "$contact ko call laga raha hoon.",
                rawUtterance = text
            )
        }

        // 28. YOUTUBE SEARCH / PLAY
        if (lower.containsAny("youtube", "gaana", "song", "chalao", "play ")) {
            val query = text.replace(
                Regex("(?i)(youtube|pe|par|on|open|play|chalao|lagao|search|song|gaana|video|sunao|please)"),
                ""
            ).trim().ifBlank { "trending music" }
            return PlannedAction(
                tool = JarvisTool.SEARCH_YOUTUBE,
                category = ActionCategory.APP_NAVIGATION,
                params = mapOf("query" to query),
                summary = "YouTube search: $query",
                spokenReply = "YouTube pe '$query' chala raha hoon.",
                rawUtterance = text
            )
        }

        // 29. MAPS / NAVIGATION
        if (lower.containsAny("navigate", "directions", "rasta", "maps", "route")) {
            val destination = text.replace(
                Regex("(?i)(navigate|to|directions|ka|rasta|batao|google|maps|open|route|dikhao)"),
                ""
            ).trim().ifBlank { "nearby" }
            return PlannedAction(
                tool = JarvisTool.OPEN_MAPS,
                category = ActionCategory.APP_NAVIGATION,
                params = mapOf("destination" to destination),
                summary = "Navigate to $destination",
                spokenReply = "Google Maps pe $destination ka rasta dikha raha hoon.",
                rawUtterance = text
            )
        }

        // 30. ACCESSIBILITY CLICK & TYPE
        if (lower.startsWith("click ") || lower.startsWith("tap ") || lower.contains("dabao")) {
            val label = text.replace(Regex("(?i)(click|tap|dabao|on|button|par|pe)"), "").trim()
            if (label.isNotBlank()) {
                return PlannedAction(
                    tool = JarvisTool.ACCESSIBILITY_CLICK,
                    category = ActionCategory.APP_NAVIGATION,
                    params = mapOf("label" to label),
                    summary = "Tap '$label'",
                    spokenReply = "'$label' button tap kar raha hoon.",
                    rawUtterance = text
                )
            }
        }
        if (lower.startsWith("type ") || lower.startsWith("likho ")) {
            val content = text.replace(Regex("(?i)^(type|likho)\\s+"), "").trim()
            if (content.isNotBlank()) {
                return PlannedAction(
                    tool = JarvisTool.ACCESSIBILITY_TYPE,
                    category = ActionCategory.APP_NAVIGATION,
                    params = mapOf("text" to content),
                    summary = "Type text: \"$content\"",
                    spokenReply = "Type kar diya sir.",
                    rawUtterance = text
                )
            }
        }

        // 31. SETTINGS SHORTCUTS
        if (lower.containsAny("wifi", "wi-fi", "bluetooth", "hotspot", "airplane", "display", "settings", "setting", "dnd", "do not disturb")) {
            val panel = when {
                lower.containsAny("wifi", "wi-fi") -> "wifi"
                lower.contains("bluetooth") -> "bluetooth"
                lower.contains("display") -> "display"
                lower.contains("airplane") -> "airplane"
                lower.containsAny("dnd", "do not disturb", "sound") -> "sound"
                else -> "main"
            }
            return PlannedAction(
                tool = JarvisTool.OPEN_SETTINGS,
                category = ActionCategory.DEVICE_UTILITY,
                params = mapOf("panel" to panel),
                summary = "Open $panel settings",
                spokenReply = "${panel.replaceFirstChar { it.uppercase() }} settings khol raha hoon.",
                rawUtterance = text
            )
        }

        // 32. ACCESSIBILITY GLOBAL ACTIONS
        if (lower.containsAny("go back", "peeche jao", "back jao", "scroll down", "neeche scroll", "scroll up", "upar scroll", "home screen", "go home", "quick settings", "split screen", "recents")) {
            val action = when {
                lower.containsAny("back", "peeche") -> "back"
                lower.containsAny("home") -> "home"
                lower.contains("quick settings") -> "quick_settings"
                lower.contains("split screen") -> "split_screen"
                lower.contains("recents") -> "recents"
                lower.containsAny("up", "upar") -> "scroll_up"
                else -> "scroll_down"
            }
            return PlannedAction(
                tool = JarvisTool.ACCESSIBILITY_GLOBAL,
                category = ActionCategory.APP_NAVIGATION,
                params = mapOf("action" to action),
                summary = "Screen action: $action",
                spokenReply = "Ho gaya, sir.",
                rawUtterance = text
            )
        }

        // 33. OPEN ANY APP
        if (lower.containsAny("open", "kholo", "launch", "start")) {
            val app = findAppName(lower) ?: text.replace(
                Regex("(?i)(open|kholo|khol|launch|start|app|please|kar do|kardo)"),
                ""
            ).trim().ifBlank { "Settings" }
            return PlannedAction(
                tool = JarvisTool.OPEN_APP,
                category = ActionCategory.APP_NAVIGATION,
                params = mapOf("app" to app),
                summary = "Open $app",
                spokenReply = "$app khol raha hoon.",
                rawUtterance = text
            )
        }

        // 34. GOOGLE SEARCH
        if (lower.containsAny("search", "google", "dhoondo", "kya hai", "who is", "weather", "mausam")) {
            val query = text.replace(Regex("(?i)(search|google|pe|par|dhoondo|for|karo)"), "").trim()
            return PlannedAction(
                tool = JarvisTool.SEARCH_GOOGLE,
                category = ActionCategory.APP_NAVIGATION,
                params = mapOf("query" to query),
                summary = "Google search: $query",
                spokenReply = "Google pe '$query' search kar raha hoon.",
                rawUtterance = text
            )
        }

        return PlannedAction(
            tool = JarvisTool.SPEAK_ONLY,
            category = ActionCategory.DEVICE_UTILITY,
            summary = "Did not match a device action",
            spokenReply = "Samajh nahi aaya sir. Try: 'Hey Jarvis torch on karo', 'Good Morning', '15% of 2400 kitna hai', ya 'Note likho gym 6 baje'.",
            rawUtterance = text
        )
    }

    private fun evaluateMath(lower: String): Pair<String, String>? {
        // Percentage: "15% of 2400"
        Regex("""(\d+(?:\.\d+)?)\s*%\s*(?:of|ka)\s*(\d+(?:\.\d+)?)""").find(lower)?.let { m ->
            val pct = m.groupValues[1].toDoubleOrNull() ?: return null
            val base = m.groupValues[2].toDoubleOrNull() ?: return null
            val res = (pct / 100.0) * base
            return "${m.groupValues[1]}% of ${m.groupValues[2]}" to formatNumber(res)
        }
        // Basic ops: "45 * 12", "500 plus 375", "1250 divided by 5"
        val normalized = lower
            .replace("plus", "+")
            .replace("minus", "-")
            .replace("multiply by", "*")
            .replace("multiply", "*")
            .replace("into", "*")
            .replace("times", "*")
            .replace(" x ", " * ")
            .replace("divided by", "/")
            .replace("divide by", "/")
        Regex("""(-?\d+(?:\.\d+)?)\s*([+\-*/])\s*(-?\d+(?:\.\d+)?)""").find(normalized)?.let { m ->
            val a = m.groupValues[1].toDoubleOrNull() ?: return null
            val op = m.groupValues[2]
            val b = m.groupValues[3].toDoubleOrNull() ?: return null
            val res = when (op) {
                "+" -> a + b
                "-" -> a - b
                "*" -> a * b
                "/" -> if (b != 0.0) a / b else return null
                else -> return null
            }
            return "${formatNumber(a)} $op ${formatNumber(b)}" to formatNumber(res)
        }
        return null
    }

    private fun formatNumber(value: Double): String {
        return if (value % 1.0 == 0.0) value.toLong().toString()
        else String.format(Locale.US, "%.2f", value)
    }

    private fun String.containsAny(vararg words: String): Boolean = words.any { this.contains(it) }

    private fun findAppName(lower: String): String? {
        return APP_ALIASES.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { lower.contains(it.key) }
            ?.value
    }

    private fun extractNameAfter(lower: String, markers: List<String>): String? {
        for (marker in markers) {
            val idx = lower.indexOf(marker)
            if (idx >= 0) {
                val after = lower.substring(idx + marker.length).trim()
                val token = after.split(Regex("""\s+(?:pe|par|ko|se|ki|that|saying|msg|message|bhej|₹|rs|\d)"""))
                    .firstOrNull()
                    ?.trim()
                if (!token.isNullOrBlank()) {
                    if (marker == "ko " && idx > 0) {
                        val before = lower.substring(0, idx).trim().split(" ").lastOrNull()
                        if (!before.isNullOrBlank() && before !in setOf("call", "message", "sms", "whatsapp")) {
                            return before.replaceFirstChar { it.uppercase() }
                        }
                    }
                    return token.split(" ").take(2).joinToString(" ") {
                        it.replaceFirstChar { ch -> ch.uppercase() }
                    }
                }
            }
        }
        return null
    }

    private fun extractMessage(original: String): String? {
        val markerRegex = Regex("""(?i)(?:ki|that|saying|message|likho|bol|bhejo)\s+(.+)""")
        val match = markerRegex.find(original)
        return match?.groupValues?.get(1)
            ?.replace(Regex("(?i)^(bhejo|send|karo|kar do)\\s*"), "")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }
}
