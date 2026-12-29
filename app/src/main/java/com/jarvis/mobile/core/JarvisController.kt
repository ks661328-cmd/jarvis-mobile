package com.jarvis.mobile.core

import android.content.Context
import com.jarvis.mobile.brain.GeminiBrainClient
import com.jarvis.mobile.brain.OfflineHinglishBrain
import com.jarvis.mobile.executor.DeviceActionExecutor
import com.jarvis.mobile.model.AssistantPhase
import com.jarvis.mobile.model.ExecutionLogEntry
import com.jarvis.mobile.model.JarvisTool
import com.jarvis.mobile.model.LogStatus
import com.jarvis.mobile.model.PendingConfirmation
import com.jarvis.mobile.model.PolicyDecision
import com.jarvis.mobile.safety.SafetyPolicyEngine
import com.jarvis.mobile.voice.VoiceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Orchestrates the Jarvis v2.0 loop:
 * WakeWord / Voice / Text / Routine -> Chained Splitter -> Brain ->
 * SafetyPolicyEngine -> [AUTO_EXECUTE] or [PERMISSION GATE] -> DeviceActionExecutor -> TTS + Logs.
 */
class JarvisController(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val safetyEngine = SafetyPolicyEngine(appContext)
    val memoryStore = JarvisMemoryStore(appContext)
    private val brainClient = GeminiBrainClient()
    private val executor = DeviceActionExecutor(appContext, memoryStore)

    private val _phase = MutableStateFlow(AssistantPhase.IDLE)
    val phase: StateFlow<AssistantPhase> = _phase.asStateFlow()

    private val _transcript = MutableStateFlow("")
    val transcript: StateFlow<String> = _transcript.asStateFlow()

    private val _assistantReply = MutableStateFlow(
        "Namaste ${memoryStore.userName.value}! 'Hey Jarvis' bolkar ya orb tap karke kuch bhi karwaiye."
    )
    val assistantReply: StateFlow<String> = _assistantReply.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    private val _logs = MutableStateFlow<List<ExecutionLogEntry>>(emptyList())
    val logs: StateFlow<List<ExecutionLogEntry>> = _logs.asStateFlow()

    private val _geminiApiKey = MutableStateFlow(prefs.getString(KEY_API_KEY, "").orEmpty())
    val geminiApiKey: StateFlow<String> = _geminiApiKey.asStateFlow()

    private val _voiceLanguage = MutableStateFlow(prefs.getString(KEY_LANG, "en-IN") ?: "en-IN")
    val voiceLanguage: StateFlow<String> = _voiceLanguage.asStateFlow()

    val voiceEngine = VoiceEngine(
        context = appContext,
        onPartialText = { partial -> _transcript.value = partial },
        onFinalText = { final ->
            _transcript.value = final
            processCommand(final)
        },
        onListeningChanged = { listening ->
            if (listening) _phase.value = AssistantPhase.LISTENING
            else if (_phase.value == AssistantPhase.LISTENING) _phase.value = AssistantPhase.IDLE
        },
        onError = { err ->
            _phase.value = AssistantPhase.IDLE
            _assistantReply.value = err
        }
    ).also { it.updateTtsLocale(_voiceLanguage.value) }

    init {
        scope.launch {
            JarvisEventBus.wakeDetected.collect {
                val greeting = "Ji ${memoryStore.userName.value}, boliye kya karna hai?"
                _assistantReply.value = greeting
                _phase.value = AssistantPhase.WAKE_LISTENING
                voiceEngine.speak(greeting)
            }
        }
        scope.launch {
            JarvisEventBus.wakeCommands.collect { cmd ->
                processCommand(cmd)
            }
        }
    }

    fun saveApiKey(key: String) {
        val clean = key.trim()
        prefs.edit().putString(KEY_API_KEY, clean).apply()
        _geminiApiKey.value = clean
    }

    fun setLanguage(tag: String) {
        prefs.edit().putString(KEY_LANG, tag).apply()
        _voiceLanguage.value = tag
        voiceEngine.updateTtsLocale(tag)
    }

    fun startListening() {
        _transcript.value = ""
        voiceEngine.startListening()
    }

    fun stopListening() {
        voiceEngine.stopListening()
    }

    fun runRoutineByCommands(title: String, commands: List<String>) {
        scope.launch {
            _assistantReply.value = "Running routine '$title' (${commands.size} steps)..."
            voiceEngine.speak("$title start kar raha hoon.")
            for (cmd in commands) {
                executeSingleStep(cmd, fromRoutine = true)
                delay(450L)
                if (_pendingConfirmation.value != null) break
            }
        }
    }

    fun processCommand(rawText: String) {
        val command = rawText.trim()
        if (command.isBlank()) return

        _transcript.value = command

        // Check if command matches a built-in or custom routine first
        val matchedRoutine = memoryStore.findRoutine(command)
        if (matchedRoutine != null) {
            runRoutineByCommands(matchedRoutine.title, matchedRoutine.commands)
            return
        }

        // Split multi-step chained commands ("torch on karo aur 7 baje alarm lagao")
        val steps = OfflineHinglishBrain.splitChainedCommands(command)
        scope.launch {
            for (step in steps) {
                executeSingleStep(step, fromRoutine = false)
                if (_pendingConfirmation.value != null) break
                if (steps.size > 1) delay(380L)
            }
        }
    }

    private suspend fun executeSingleStep(command: String, fromRoutine: Boolean) {
        _phase.value = AssistantPhase.THINKING

        val action = brainClient.planAction(
            utterance = command,
            apiKey = _geminiApiKey.value
        )

        // If Gemini returned RUN_ROUTINE, delegate to memoryStore
        if (action.tool == JarvisTool.RUN_ROUTINE && !fromRoutine) {
            val rName = action.params["routine"].orEmpty()
            val found = memoryStore.findRoutine(rName)
            if (found != null) {
                for (sub in found.commands) {
                    executeSingleStep(sub, fromRoutine = true)
                    delay(350L)
                    if (_pendingConfirmation.value != null) break
                }
                return
            }
        }

        val assessment = safetyEngine.assess(action)

        when (assessment.decision) {
            PolicyDecision.BLOCKED -> {
                val reply = "Blocked: ${assessment.reason}"
                _assistantReply.value = reply
                _phase.value = AssistantPhase.IDLE
                voiceEngine.speak("Yeh action safety policy ke under blocked hai, ${memoryStore.userName.value}.")
                pushLog(
                    ExecutionLogEntry(
                        utterance = command,
                        actionSummary = action.summary,
                        toolName = action.tool.toolName,
                        riskLevel = assessment.riskLevel,
                        status = LogStatus.BLOCKED_BY_POLICY,
                        detail = assessment.reason,
                        source = action.source
                    )
                )
            }

            PolicyDecision.REQUIRE_CONFIRM -> {
                _pendingConfirmation.value = PendingConfirmation(action, assessment)
                _phase.value = AssistantPhase.AWAITING_PERMISSION
                _assistantReply.value = action.spokenReply
                voiceEngine.speak(action.spokenReply)
                pushLog(
                    ExecutionLogEntry(
                        utterance = command,
                        actionSummary = action.summary,
                        toolName = action.tool.toolName,
                        riskLevel = assessment.riskLevel,
                        status = LogStatus.AWAITING_APPROVAL,
                        detail = assessment.reason,
                        source = action.source
                    )
                )
            }

            PolicyDecision.AUTO_EXECUTE -> {
                _phase.value = AssistantPhase.EXECUTING
                val result = executor.execute(action)
                val spoken = result.spokenFeedback ?: if (result.success) action.spokenReply else result.message
                _assistantReply.value = if (result.success) "$spoken (${result.message})" else result.message
                _phase.value = AssistantPhase.IDLE
                voiceEngine.speak(spoken)
                pushLog(
                    ExecutionLogEntry(
                        utterance = command,
                        actionSummary = action.summary,
                        toolName = action.tool.toolName,
                        riskLevel = assessment.riskLevel,
                        status = if (result.success) LogStatus.AUTO_EXECUTED else LogStatus.FAILED,
                        detail = result.message,
                        source = action.source
                    )
                )
            }
        }
    }

    fun approvePendingAction() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        safetyEngine.issueOneTimeApproval(pending.action.tool.toolName)

        _phase.value = AssistantPhase.EXECUTING
        val result = executor.execute(pending.action)
        val spoken = result.spokenFeedback ?: result.message
        _assistantReply.value = result.message
        _phase.value = AssistantPhase.IDLE
        voiceEngine.speak(spoken)

        pushLog(
            ExecutionLogEntry(
                utterance = pending.action.rawUtterance,
                actionSummary = pending.action.summary,
                toolName = pending.action.tool.toolName,
                riskLevel = pending.assessment.riskLevel,
                status = if (result.success) LogStatus.APPROVED_AND_EXECUTED else LogStatus.FAILED,
                detail = result.message,
                source = pending.action.source
            )
        )
    }

    fun cancelPendingAction() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        _phase.value = AssistantPhase.IDLE
        val reply = "Cancel kar diya ${memoryStore.userName.value}. '${pending.action.summary}' nahi kiya gaya."
        _assistantReply.value = reply
        voiceEngine.speak(reply)
        pushLog(
            ExecutionLogEntry(
                utterance = pending.action.rawUtterance,
                actionSummary = pending.action.summary,
                toolName = pending.action.tool.toolName,
                riskLevel = pending.assessment.riskLevel,
                status = LogStatus.CANCELLED_BY_USER,
                detail = "User denied permission for sensitive task.",
                source = pending.action.source
            )
        )
    }

    private fun pushLog(entry: ExecutionLogEntry) {
        _logs.value = listOf(entry) + _logs.value.take(79)
    }

    fun release() {
        voiceEngine.release()
        scope.cancel()
    }

    companion object {
        private const val PREFS_NAME = "jarvis_app_prefs"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_LANG = "voice_language"
    }
}
