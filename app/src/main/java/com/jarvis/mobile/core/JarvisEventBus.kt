package com.jarvis.mobile.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight in-process bridge between WakeWordService, JarvisOverlayService,
 * and JarvisController so background triggers execute smoothly.
 */
object JarvisEventBus {
    private val _wakeCommands = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val wakeCommands: SharedFlow<String> = _wakeCommands.asSharedFlow()

    private val _wakeDetected = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val wakeDetected: SharedFlow<Unit> = _wakeDetected.asSharedFlow()

    private val _wakeServiceActive = MutableStateFlow(false)
    val wakeServiceActive: StateFlow<Boolean> = _wakeServiceActive.asStateFlow()

    /** True while Jarvis TTS is speaking so wake word ignores its own voice. */
    @Volatile
    var isSpeaking: Boolean = false

    fun emitWakeOnly() {
        _wakeDetected.tryEmit(Unit)
    }

    fun emitWakeCommand(command: String) {
        if (command.isNotBlank()) _wakeCommands.tryEmit(command.trim())
    }

    fun setWakeActive(active: Boolean) {
        _wakeServiceActive.value = active
    }
}
