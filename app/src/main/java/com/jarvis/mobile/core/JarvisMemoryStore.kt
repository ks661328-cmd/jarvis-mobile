package com.jarvis.mobile.core

import android.content.Context
import com.jarvis.mobile.model.JarvisNote
import com.jarvis.mobile.model.JarvisRoutine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local persistent memory for Jarvis:
 * - Quick voice notes
 * - Key/value personal facts ("Remember my bike number is ...")
 * - User's display name for custom greetings
 * - Built-in & custom multi-step voice routines ("Good Morning", "Night Mode", etc.)
 */
class JarvisMemoryStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _notes = MutableStateFlow(loadNotes())
    val notes: StateFlow<List<JarvisNote>> = _notes.asStateFlow()

    private val _facts = MutableStateFlow(loadFacts())
    val facts: StateFlow<Map<String, String>> = _facts.asStateFlow()

    private val _routines = MutableStateFlow(loadRoutines())
    val routines: StateFlow<List<JarvisRoutine>> = _routines.asStateFlow()

    private val _userName = MutableStateFlow(prefs.getString(KEY_USER_NAME, "sir") ?: "sir")
    val userName: StateFlow<String> = _userName.asStateFlow()

    fun setUserName(name: String) {
        val clean = name.trim().ifBlank { "sir" }
        prefs.edit().putString(KEY_USER_NAME, clean).apply()
        _userName.value = clean
    }

    fun addNote(text: String): JarvisNote {
        val note = JarvisNote(text = text.trim())
        val updated = listOf(note) + _notes.value
        saveNotes(updated)
        return note
    }

    fun deleteNote(id: String) {
        saveNotes(_notes.value.filterNot { it.id == id })
    }

    fun clearAllNotes() {
        saveNotes(emptyList())
    }

    fun rememberFact(key: String, value: String) {
        val k = key.trim().lowercase()
        val v = value.trim()
        if (k.isBlank() || v.isBlank()) return
        val updated = _facts.value.toMutableMap().apply { put(k, v) }
        saveFacts(updated)
    }

    fun recallFact(query: String): Pair<String, String>? {
        val lower = query.lowercase()
        return _facts.value.entries.firstOrNull { (k, _) ->
            lower.contains(k) || k.contains(lower)
        }?.toPair()
    }

    fun addCustomRoutine(trigger: String, title: String, commands: List<String>) {
        val cleaned = commands.map { it.trim() }.filter { it.isNotBlank() }
        if (trigger.isBlank() || cleaned.isEmpty()) return
        val routine = JarvisRoutine(
            triggerPhrase = trigger.trim().lowercase(),
            title = title.trim().ifBlank { trigger.trim() },
            description = cleaned.joinToString(" → "),
            commands = cleaned,
            isBuiltIn = false
        )
        val updated = _routines.value + routine
        saveCustomRoutines(updated)
    }

    fun deleteCustomRoutine(id: String) {
        saveCustomRoutines(_routines.value.filterNot { !it.isBuiltIn && it.id == id })
    }

    fun findRoutine(utterance: String): JarvisRoutine? {
        val lower = utterance.lowercase()
        return _routines.value.firstOrNull { r ->
            lower.contains(r.triggerPhrase)
        }
    }

    private fun loadNotes(): List<JarvisNote> {
        val raw = prefs.getString(KEY_NOTES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                JarvisNote(
                    id = obj.optString("id"),
                    text = obj.optString("text"),
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveNotes(list: List<JarvisNote>) {
        val arr = JSONArray()
        list.take(100).forEach { note ->
            arr.put(
                JSONObject()
                    .put("id", note.id)
                    .put("text", note.text)
                    .put("createdAtMs", note.createdAtMs)
            )
        }
        prefs.edit().putString(KEY_NOTES, arr.toString()).apply()
        _notes.value = list
    }

    private fun loadFacts(): Map<String, String> {
        val raw = prefs.getString(KEY_FACTS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { k -> put(k, obj.optString(k)) }
            }
        }.getOrDefault(emptyMap())
    }

    private fun saveFacts(map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_FACTS, obj.toString()).apply()
        _facts.value = map
    }

    private fun loadRoutines(): List<JarvisRoutine> {
        val raw = prefs.getString(KEY_ROUTINES, null)
        val custom = if (raw.isNullOrBlank()) emptyList() else runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val cmds = obj.optJSONArray("commands") ?: JSONArray()
                val cmdList = (0 until cmds.length()).map { cmds.optString(it) }
                JarvisRoutine(
                    id = obj.optString("id"),
                    triggerPhrase = obj.optString("triggerPhrase"),
                    title = obj.optString("title"),
                    description = cmdList.joinToString(" → "),
                    commands = cmdList,
                    isBuiltIn = false
                )
            }
        }.getOrDefault(emptyList())
        return BUILT_IN_ROUTINES + custom
    }

    private fun saveCustomRoutines(all: List<JarvisRoutine>) {
        val custom = all.filterNot { it.isBuiltIn }
        val arr = JSONArray()
        custom.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("triggerPhrase", r.triggerPhrase)
                    .put("title", r.title)
                    .put("commands", JSONArray(r.commands))
            )
        }
        prefs.edit().putString(KEY_ROUTINES, arr.toString()).apply()
        _routines.value = BUILT_IN_ROUTINES + custom
    }

    companion object {
        private const val PREFS_NAME = "jarvis_memory_prefs"
        private const val KEY_NOTES = "notes_json"
        private const val KEY_FACTS = "facts_json"
        private const val KEY_ROUTINES = "custom_routines_json"
        private const val KEY_USER_NAME = "user_name"

        val BUILT_IN_ROUTINES = listOf(
            JarvisRoutine(
                id = "builtin_morning",
                triggerPhrase = "good morning",
                title = "Good Morning",
                description = "Time → Battery → Notifications",
                commands = listOf("time kya hai", "battery kitni hai", "notifications padho"),
                isBuiltIn = true
            ),
            JarvisRoutine(
                id = "builtin_night",
                triggerPhrase = "night mode",
                title = "Night Mode",
                description = "Torch OFF → Volume Mute → Alarm 7:00 AM",
                commands = listOf("torch off karo", "volume mute karo", "7 baje ka alarm lagao"),
                isBuiltIn = true
            ),
            JarvisRoutine(
                id = "builtin_study",
                triggerPhrase = "study mode",
                title = "Study / Focus Mode",
                description = "Volume Mute → 25 min Pomodoro Timer",
                commands = listOf("volume mute karo", "25 minute ka timer lagao"),
                isBuiltIn = true
            ),
            JarvisRoutine(
                id = "builtin_driving",
                triggerPhrase = "driving mode",
                title = "Driving Mode",
                description = "Volume Max → Open Google Maps",
                commands = listOf("volume full karo", "open google maps"),
                isBuiltIn = true
            )
        )
    }
}
