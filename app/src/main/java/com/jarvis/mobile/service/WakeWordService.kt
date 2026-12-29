package com.jarvis.mobile.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import com.jarvis.mobile.MainActivity
import com.jarvis.mobile.core.JarvisEventBus

/**
 * Always-listening foreground service for "Hey Jarvis" / "OK Jarvis" / "Sun Jarvis" / "Jarvis".
 *
 * Supports two hands-free modes:
 * 1) One-shot: "Hey Jarvis torch on karo" -> detects wake phrase, strips it, executes immediately.
 * 2) Two-step: "Hey Jarvis" -> plays chime, enters command-capture window, executes next phrase.
 */
class WakeWordService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var toneGenerator: ToneGenerator? = null
    private var destroyed = false
    private var awaitingCommandAfterWake = false
    private var consecutiveErrors = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification())
        JarvisEventBus.setWakeActive(true)
        isRunning = true

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Jarvis::WakeWordLock").apply {
            setReferenceCounted(false)
            runCatching { acquire(30 * 60 * 1000L) }
        }
        toneGenerator = runCatching {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
        }.getOrNull()

        handler.post { startCycle() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        isRunning = false
        JarvisEventBus.setWakeActive(false)
        handler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        runCatching { toneGenerator?.release() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        super.onDestroy()
    }

    private fun startCycle() {
        if (destroyed) return
        if (JarvisEventBus.isSpeaking) {
            // Skip listening while Jarvis TTS is speaking so it doesn't wake itself
            scheduleRestart(700L)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf()
            return
        }

        destroyRecognizer()
        speechRecognizer = runCatching {
            SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(listener)
            }
        }.getOrNull() ?: run {
            scheduleRestart(2000L)
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 2)
        }
        runCatching { speechRecognizer?.startListening(intent) }
            .onFailure { scheduleRestart(1500L) }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            consecutiveErrors = 0
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            if (destroyed) return
            consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(8)
            val delay = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 400L
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    stopSelf()
                    return
                }
                else -> (600L * consecutiveErrors).coerceAtMost(5000L)
            }
            scheduleRestart(delay)
        }

        override fun onResults(results: Bundle?) {
            if (destroyed) return
            val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val text = candidates.firstOrNull().orEmpty().trim()
            if (text.isNotBlank()) handleTranscript(text)
            scheduleRestart(350L)
        }

        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun handleTranscript(text: String) {
        if (awaitingCommandAfterWake) {
            awaitingCommandAfterWake = false
            bringAppIfNeeded(text)
            JarvisEventBus.emitWakeCommand(text)
            return
        }

        val extracted = extractAfterWakePhrase(text)
        if (extracted != null) {
            runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 150) }
            if (extracted.isBlank()) {
                awaitingCommandAfterWake = true
                bringAppIfNeeded(null)
                JarvisEventBus.emitWakeOnly()
            } else {
                bringAppIfNeeded(extracted)
                JarvisEventBus.emitWakeCommand(extracted)
            }
        }
    }

    private fun bringAppIfNeeded(command: String?) {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (!command.isNullOrBlank()) {
                putExtra(EXTRA_WAKE_COMMAND, command)
            }
        }
        runCatching { startActivity(launch) }
    }

    private fun scheduleRestart(delayMs: Long) {
        handler.removeCallbacksAndMessages(null)
        if (!destroyed) {
            handler.postDelayed({ startCycle() }, delayMs)
        }
    }

    private fun destroyRecognizer() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Hey Jarvis Wake Word",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val openPi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, WakeWordService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Hey Jarvis is listening")
            .setContentText("Say \"Hey Jarvis\" + any command")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPi)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val EXTRA_WAKE_COMMAND = "wake_command"
        const val ACTION_STOP = "com.jarvis.mobile.STOP_WAKE_WORD"
        private const val CHANNEL_ID = "jarvis_wake_channel"
        private const val NOTIFICATION_ID = 4202

        @Volatile
        var isRunning: Boolean = false
            private set

        private val WAKE_REGEX = Regex(
            """(?i)\b(?:hey\s+jarvis|hi\s+jarvis|ok(?:ay)?\s+jarvis|hello\s+jarvis|sun\s+jarvis|arey?\s+jarvis|jarvis)\b[\s,.:;-]*(.*)"""
        )

        /**
         * Returns null if wake phrase was not detected;
         * returns empty string "" if only "Hey Jarvis" was spoken;
         * returns the trailing command if spoken in one shot ("Hey Jarvis torch on karo").
         */
        fun extractAfterWakePhrase(input: String): String? {
            val match = WAKE_REGEX.find(input.trim()) ?: return null
            return match.groupValues.getOrNull(1)?.trim().orEmpty()
        }
    }
}
