package com.jarvis.mobile.executor

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import com.jarvis.mobile.core.JarvisMemoryStore
import com.jarvis.mobile.model.JarvisTool
import com.jarvis.mobile.model.PlannedAction
import com.jarvis.mobile.service.JarvisAccessibilityService
import com.jarvis.mobile.service.JarvisNotificationListener
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExecutionResult(
    val success: Boolean,
    val message: String,
    val spokenFeedback: String? = null
)

/**
 * Executes approved Android Intents, hardware controls, Accessibility screen tools,
 * clipboard/notes/memory, media keys, brightness, ringer, device diagnostics, and
 * 40+ Indian/global app launches.
 */
class DeviceActionExecutor(
    private val context: Context,
    private val memoryStore: JarvisMemoryStore
) {

    fun execute(action: PlannedAction): ExecutionResult {
        return runCatching {
            when (action.tool) {
                JarvisTool.SET_TORCH -> setTorch(action.params["enabled"]?.toBooleanStrictOrNull() ?: true)
                JarvisTool.SET_ALARM -> setAlarm(
                    hour = action.params["hour"]?.toIntOrNull() ?: 7,
                    minute = action.params["minute"]?.toIntOrNull() ?: 0
                )
                JarvisTool.SET_TIMER -> setTimer(
                    seconds = action.params["seconds"]?.toIntOrNull() ?: 300,
                    label = action.params["label"] ?: "Jarvis Timer"
                )
                JarvisTool.SET_VOLUME -> adjustVolume(action.params["mode"] ?: "up")
                JarvisTool.SET_BRIGHTNESS -> setBrightness(action.params["mode"] ?: "medium")
                JarvisTool.SET_RINGER_MODE -> setRingerMode(action.params["mode"] ?: "normal")
                JarvisTool.MEDIA_CONTROL -> sendMediaKey(action.params["action"] ?: "play")
                JarvisTool.CALCULATE_MATH -> {
                    val expr = action.params["expression"].orEmpty()
                    val res = action.params["result"].orEmpty()
                    ExecutionResult(true, "$expr = $res", "Iska answer $res hai, sir.")
                }
                JarvisTool.OPEN_APP -> openApp(action.params["app"] ?: "Settings")
                JarvisTool.OPEN_CAMERA -> openCamera(action.params["front"]?.toBooleanStrictOrNull() ?: false)
                JarvisTool.OPEN_SETTINGS -> openSettings(action.params["panel"] ?: "main")
                JarvisTool.SEARCH_YOUTUBE -> searchYouTube(action.params["query"] ?: "music")
                JarvisTool.SEARCH_GOOGLE -> searchGoogle(action.params["query"] ?: "")
                JarvisTool.OPEN_MAPS -> openMaps(action.params["destination"] ?: "")
                JarvisTool.MAKE_CALL -> makeCall(action.params["target"] ?: "")
                JarvisTool.SEND_SMS -> openSms(action.params["contact"] ?: "", action.params["message"] ?: "")
                JarvisTool.SEND_WHATSAPP -> openWhatsApp(action.params["contact"] ?: "", action.params["message"] ?: "")
                JarvisTool.SEND_EMAIL -> openEmail(action.params["subject"] ?: "Message", action.params["body"] ?: "")
                JarvisTool.CREATE_CALENDAR_EVENT -> openCalendarEvent(action.params["title"] ?: "Jarvis Event")
                JarvisTool.READ_NOTIFICATIONS -> readNotifications()
                JarvisTool.CLIPBOARD_READ -> readClipboard()
                JarvisTool.CLIPBOARD_COPY -> copyClipboard(action.params["text"].orEmpty())
                JarvisTool.SAVE_NOTE -> {
                    val txt = action.params["text"].orEmpty()
                    memoryStore.addNote(txt)
                    ExecutionResult(true, "Saved note: \"$txt\"", "Note save kar diya sir.")
                }
                JarvisTool.READ_NOTES -> {
                    val notes = memoryStore.notes.value
                    if (notes.isEmpty()) {
                        ExecutionResult(true, "No saved notes yet.", "Abhi koi note save nahi hai, sir.")
                    } else {
                        val preview = notes.take(3).joinToString(". ") { it.text }
                        ExecutionResult(true, "Notes (${notes.size}): $preview", "Aapke latest notes: $preview")
                    }
                }
                JarvisTool.CLEAR_NOTES -> {
                    memoryStore.clearAllNotes()
                    ExecutionResult(true, "Approved: All saved notes cleared.", "Saare notes clear kar diye.")
                }
                JarvisTool.REMEMBER_FACT -> {
                    val k = action.params["key"].orEmpty()
                    val v = action.params["value"].orEmpty()
                    if (k == "user_name") {
                        memoryStore.setUserName(v)
                    } else {
                        memoryStore.rememberFact(k, v)
                    }
                    ExecutionResult(true, "Remembered $k = $v", action.spokenReply)
                }
                JarvisTool.RECALL_FACT -> {
                    val found = memoryStore.recallFact(action.params["query"].orEmpty())
                    if (found != null) {
                        ExecutionResult(true, "${found.first}: ${found.second}", "Aapka ${found.first} hai ${found.second}.")
                    } else {
                        val all = memoryStore.facts.value.entries.joinToString(", ") { "${it.key}: ${it.value}" }
                        if (all.isBlank()) ExecutionResult(true, "No saved memories yet.", "Memory abhi khaali hai.")
                        else ExecutionResult(true, all, "Mujhe yeh yaad hai: $all")
                    }
                }
                JarvisTool.CHECK_BATTERY -> checkBattery()
                JarvisTool.DEVICE_STATUS -> deviceStatus()
                JarvisTool.GET_TIME -> getCurrentTime()
                JarvisTool.ACCESSIBILITY_GLOBAL -> runAccessibilityGlobal(action.params["action"] ?: "back")
                JarvisTool.TAKE_SCREENSHOT -> runAccessibilityGlobal("screenshot")
                JarvisTool.LOCK_SCREEN -> runAccessibilityGlobal("lock_screen")
                JarvisTool.READ_SCREEN -> {
                    val svc = JarvisAccessibilityService.instance
                        ?: return ExecutionResult(false, "Enable Jarvis Accessibility Service first.")
                    val text = svc.readScreenText()
                    if (text.isBlank()) ExecutionResult(true, "Screen has no readable text.", "Screen par koi text nahi mila.")
                    else ExecutionResult(true, text, "Screen par likha hai: ${text.take(220)}")
                }
                JarvisTool.ACCESSIBILITY_CLICK -> {
                    val label = action.params["label"].orEmpty()
                    val ok = JarvisAccessibilityService.instance?.clickNodeByText(label, approvedSensitive = true) == true
                    if (ok) ExecutionResult(true, "Tapped '$label'")
                    else ExecutionResult(false, "Enable Accessibility or check if '$label' is on screen.")
                }
                JarvisTool.ACCESSIBILITY_TYPE -> {
                    val txt = action.params["text"].orEmpty()
                    val ok = JarvisAccessibilityService.instance?.typeIntoFocusedField(txt) == true
                    if (ok) ExecutionResult(true, "Typed \"$txt\"")
                    else ExecutionResult(false, "Focus a text box & enable Accessibility Service first.")
                }
                JarvisTool.RUN_ROUTINE -> ExecutionResult(true, "Routine queued: ${action.params["routine"]}")
                JarvisTool.INITIATE_UPI_PAYMENT -> {
                    val appName = action.params["app"] ?: "Google Pay"
                    openApp(appName)
                    ExecutionResult(
                        success = true,
                        message = "Approved: Opened $appName for ${action.params["amount"] ?: "payment"}. Complete PIN manually.",
                        spokenFeedback = "Approval mil gaya. $appName khol diya hai, ab apna UPI PIN khud enter kijiye."
                    )
                }
                JarvisTool.EMERGENCY_SOS -> {
                    val num = action.params["number"] ?: "112"
                    startActivitySafe(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$num")))
                    ExecutionResult(true, "Approved: Dialing emergency $num", "Emergency number $num dial kar raha hoon.")
                }
                JarvisTool.UNINSTALL_APP -> uninstallApp(action.params["app"].orEmpty())
                JarvisTool.DELETE_USER_DATA -> {
                    openApp("Files")
                    ExecutionResult(
                        success = true,
                        message = "Approved: Opening ${action.params["target"] ?: "Files"} for manual final deletion.",
                        spokenFeedback = "Approval mil gaya. File manager khol raha hoon, final delete khud select kijiye."
                    )
                }
                JarvisTool.SHARE_SENSITIVE_INFO -> ExecutionResult(
                    success = true,
                    message = "Approved once: Jarvis never transmits OTPs or passwords over the network."
                )
                JarvisTool.FACTORY_RESET_REQUEST -> {
                    startActivitySafe(Intent(Settings.ACTION_SETTINGS))
                    ExecutionResult(
                        success = true,
                        message = "Approved: Opened Settings for manual Reset confirmation.",
                        spokenFeedback = "Settings khol di hai. Factory reset ka aakhiri confirm khud kijiye."
                    )
                }
                JarvisTool.SPEAK_ONLY -> ExecutionResult(true, action.spokenReply, action.spokenReply)
            }
        }.getOrElse { err ->
            ExecutionResult(false, "Failed: ${err.localizedMessage ?: err.javaClass.simpleName}")
        }
    }

    private fun setTorch(enabled: Boolean): ExecutionResult {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return ExecutionResult(false, "No flashlight found on this device.")
        cm.setTorchMode(cameraId, enabled)
        return ExecutionResult(true, if (enabled) "Flashlight turned ON" else "Flashlight turned OFF")
    }

    private fun setAlarm(hour: Int, minute: Int): ExecutionResult {
        startActivitySafe(Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis Alarm")
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        })
        return ExecutionResult(true, String.format(Locale.US, "Alarm set for %02d:%02d", hour, minute))
    }

    private fun setTimer(seconds: Int, label: String): ExecutionResult {
        startActivitySafe(Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        })
        return ExecutionResult(true, "Timer started ($label)")
    }

    private fun adjustVolume(mode: String): ExecutionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        when (mode) {
            "mute" -> am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
            "max" -> am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
            "down" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            else -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
        }
        return ExecutionResult(true, "Media volume adjusted: $mode")
    }

    private fun setBrightness(mode: String): ExecutionResult {
        if (!Settings.System.canWrite(context)) {
            startActivitySafe(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")))
            return ExecutionResult(false, "Allow 'Modify system settings' to control brightness automatically.")
        }
        val value = when (mode.lowercase()) {
            "max" -> 255
            "low" -> 28
            "up" -> 190
            else -> 128
        }
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
        return ExecutionResult(true, "Screen brightness set to $mode ($value/255)")
    }

    private fun setRingerMode(mode: String): ExecutionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mode == "silent" && !nm.isNotificationPolicyAccessGranted) {
            startActivitySafe(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return ExecutionResult(false, "Allow Do Not Disturb access to switch Silent mode.")
        }
        am.ringerMode = when (mode) {
            "silent" -> AudioManager.RINGER_MODE_SILENT
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        return ExecutionResult(true, "Ringer set to $mode")
    }

    private fun sendMediaKey(action: String): ExecutionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val code = when (action) {
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            else -> KeyEvent.KEYCODE_MEDIA_PLAY
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return ExecutionResult(true, "Media command sent: $action")
    }

    private fun openCamera(front: Boolean): ExecutionResult {
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            if (front) {
                putExtra("android.intent.extras.CAMERA_FACING", 1)
                putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
            }
        }
        startActivitySafe(intent)
        return ExecutionResult(true, if (front) "Opened selfie camera" else "Opened camera")
    }

    private fun openApp(name: String): ExecutionResult {
        val lower = name.lowercase().trim()
        if (lower.contains("camera")) return openCamera(false)
        if (lower.contains("setting")) {
            startActivitySafe(Intent(Settings.ACTION_SETTINGS))
            return ExecutionResult(true, "Opened Settings")
        }

        val knownPkg = KNOWN_PACKAGES[lower]
        val pm = context.packageManager
        val launchIntent = knownPkg?.let { pm.getLaunchIntentForPackage(it) }
            ?: findPackageByLabel(pm, lower)?.let { pm.getLaunchIntentForPackage(it) }

        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            ExecutionResult(true, "Opened $name")
        } else {
            ExecutionResult(false, "App '$name' not found on device.")
        }
    }

    private fun openSettings(panel: String): ExecutionResult {
        val action = when (panel.lowercase()) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        startActivitySafe(Intent(action))
        return ExecutionResult(true, "Opened $panel settings")
    }

    private fun searchYouTube(query: String): ExecutionResult {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val appIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", query)
        }
        val launched = runCatching { startActivitySafe(appIntent) }.isSuccess
        if (!launched) {
            startActivitySafe(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")))
        }
        return ExecutionResult(true, "Searching YouTube for '$query'")
    }

    private fun searchGoogle(query: String): ExecutionResult {
        val encoded = URLEncoder.encode(query, "UTF-8")
        startActivitySafe(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded")))
        return ExecutionResult(true, "Searched Google for '$query'")
    }

    private fun openMaps(destination: String): ExecutionResult {
        val encoded = URLEncoder.encode(destination, "UTF-8")
        val uri = Uri.parse("google.navigation:q=$encoded")
        val ok = runCatching {
            startActivitySafe(Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps"))
        }.isSuccess
        if (!ok) {
            startActivitySafe(Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=$encoded")))
        }
        return ExecutionResult(true, "Opened Maps navigation to $destination")
    }

    private fun makeCall(target: String): ExecutionResult {
        val number = resolvePhoneNumber(target) ?: return ExecutionResult(
            false,
            "Could not find phone number for '$target'. Grant Contacts permission or speak the number."
        )
        val hasCallPerm = context.checkSelfPermission(android.Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val intentAction = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        startActivitySafe(Intent(intentAction, Uri.parse("tel:$number")))
        return ExecutionResult(true, if (hasCallPerm) "Calling $target ($number)" else "Opened dialer for $target ($number)")
    }

    private fun openSms(contact: String, message: String): ExecutionResult {
        val number = resolvePhoneNumber(contact).orEmpty()
        startActivitySafe(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
            putExtra("sms_body", message)
        })
        return ExecutionResult(true, "Opened SMS draft for $contact")
    }

    private fun openWhatsApp(contact: String, message: String): ExecutionResult {
        val encoded = URLEncoder.encode(message, "UTF-8")
        val rawNumber = resolvePhoneNumber(contact)?.replace(Regex("[^0-9]"), "")
        val uri = if (!rawNumber.isNullOrBlank()) {
            val withCountry = if (rawNumber.length == 10) "91$rawNumber" else rawNumber
            Uri.parse("https://api.whatsapp.com/send?phone=$withCountry&text=$encoded")
        } else {
            Uri.parse("https://api.whatsapp.com/send?text=$encoded")
        }
        val ok = runCatching { startActivitySafe(Intent(Intent.ACTION_VIEW, uri).setPackage("com.whatsapp")) }.isSuccess
        if (!ok) {
            startActivitySafe(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
            })
        }
        return ExecutionResult(true, "Opened WhatsApp message for $contact")
    }

    private fun openEmail(subject: String, body: String): ExecutionResult {
        startActivitySafe(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        })
        return ExecutionResult(true, "Opened email draft")
    }

    private fun openCalendarEvent(title: String): ExecutionResult {
        val start = System.currentTimeMillis() + 3_600_000L
        startActivitySafe(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3_600_000L)
        })
        return ExecutionResult(true, "Opened Calendar event: $title")
    }

    private fun readNotifications(): ExecutionResult {
        val recent = JarvisNotificationListener.getRecentSafeSummary()
        return if (recent.isEmpty()) {
            ExecutionResult(true, "No recent notifications (or Notification Access off).", "Abhi koi naya notification nahi hai, sir.")
        } else {
            val summary = recent.take(3).joinToString(". ")
            ExecutionResult(true, summary, "Latest notifications: $summary")
        }
    }

    private fun readClipboard(): ExecutionResult {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val txt = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        if (txt.isBlank()) return ExecutionResult(true, "Clipboard is empty.", "Clipboard khaali hai.")
        val masked = if (txt.lowercase().containsAny("otp", "password", "pin", "cvv")) {
            "[Sensitive text hidden by Jarvis Guard]"
        } else {
            txt.replace(Regex("""\b\d{4,8}\b""")) { "[digits hidden]" }
        }
        return ExecutionResult(true, "Clipboard: $masked", "Clipboard mein hai: $masked")
    }

    private fun copyClipboard(text: String): ExecutionResult {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Jarvis", text))
        return ExecutionResult(true, "Copied to clipboard: \"$text\"")
    }

    private fun checkBattery(): ExecutionResult {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val plugged = status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = if (plugged > 0) "charging" else "not charging"
        val reply = if (pct >= 0) "Battery $pct percent hai aur $charging hai." else "Battery status unavailable."
        return ExecutionResult(true, "Battery: $pct% ($charging)", reply)
    }

    private fun deviceStatus(): ExecutionResult {
        val bat = checkBattery().message
        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = stat.availableBytes / (1024L * 1024L * 1024L)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val net = when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile Data"
            else -> "Offline"
        }
        val msg = "$bat • Free storage: ${freeGb} GB • Network: $net"
        return ExecutionResult(true, msg, "$bat Free storage $freeGb GB hai aur network $net par hai.")
    }

    private fun getCurrentTime(): ExecutionResult {
        val formatted = SimpleDateFormat("hh:mm a, EEEE dd MMM", Locale("en", "IN")).format(Date())
        return ExecutionResult(true, "Time: $formatted", "Abhi $formatted ho rahe hain.")
    }

    private fun runAccessibilityGlobal(action: String): ExecutionResult {
        val svc = JarvisAccessibilityService.instance
            ?: return ExecutionResult(
                false,
                "Enable 'Jarvis Screen Automation' in Accessibility Settings first.",
                "Pehle Accessibility Settings mein Jarvis ko enable kijiye."
            )
        val ok = svc.performScreenAction(action)
        return ExecutionResult(ok, if (ok) "Performed $action" else "Could not perform $action")
    }

    private fun uninstallApp(appName: String): ExecutionResult {
        val pkg = KNOWN_PACKAGES[appName.lowercase().trim()]
            ?: findPackageByLabel(context.packageManager, appName.lowercase().trim())
            ?: return ExecutionResult(false, "App '$appName' not installed.")
        startActivitySafe(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
        return ExecutionResult(true, "Approved: Opened uninstall prompt for $appName.", "$appName ka uninstall screen khol diya hai.")
    }

    private fun resolvePhoneNumber(query: String): String? {
        if (query.matches(Regex("""\+?\d{7,15}"""))) return query
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$query%"),
            null
        )
        cursor?.use {
            if (it.moveToFirst()) return it.getString(1)
        }
        return null
    }

    private fun findPackageByLabel(pm: PackageManager, lowerQuery: String): String? {
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(mainIntent, 0).firstOrNull { info ->
            info.loadLabel(pm).toString().lowercase().contains(lowerQuery)
        }?.activityInfo?.packageName
    }

    private fun startActivitySafe(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun String.containsAny(vararg words: String): Boolean = words.any { this.contains(it) }

    companion object {
        private val KNOWN_PACKAGES = mapOf(
            "whatsapp" to "com.whatsapp",
            "youtube" to "com.google.android.youtube",
            "youtube music" to "com.google.android.apps.youtube.music",
            "instagram" to "com.instagram.android",
            "chrome" to "com.android.chrome",
            "google maps" to "com.google.android.apps.maps",
            "maps" to "com.google.android.apps.maps",
            "spotify" to "com.spotify.music",
            "netflix" to "com.netflix.mediaclient",
            "hotstar" to "in.startv.hotstar",
            "jiocinema" to "com.jio.media.ondemand",
            "gmail" to "com.google.android.gm",
            "photos" to "com.google.android.apps.photos",
            "google pay" to "com.google.android.apps.nbu.paisa.user",
            "gpay" to "com.google.android.apps.nbu.paisa.user",
            "phonepe" to "com.phonepe.app",
            "paytm" to "net.one97.paytm",
            "cred" to "com.dreamplug.androidapp",
            "groww" to "com.nextbillion.groww",
            "zerodha" to "com.zerodha.kite3",
            "telegram" to "org.telegram.messenger",
            "zomato" to "com.application.zomato",
            "swiggy" to "in.swiggy.android",
            "blinkit" to "com.grofers.customerapp",
            "zepto" to "com.zeptoconsumerapp",
            "amazon" to "in.amazon.mShop.android.shopping",
            "flipkart" to "com.flipkart.android",
            "meesho" to "com.meesho.supply",
            "myntra" to "com.myntra.android",
            "uber" to "com.ubercab",
            "ola" to "com.olacabs.customer",
            "rapido" to "com.rapido.passenger",
            "truecaller" to "com.truecaller",
            "digilocker" to "com.digilocker.android",
            "irctc" to "cris.org.in.prs.ima",
            "files" to "com.google.android.apps.nbu.files"
        )
    }
}
