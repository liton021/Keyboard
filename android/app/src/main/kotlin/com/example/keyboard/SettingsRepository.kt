package com.example.keyboard

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking

internal data class AppSettings(
    val haptics: Boolean = true,
    val sound: Boolean = false,
    val theme: String = "system",
    val language: String = "en",
    val defaultApiKey: String = "",
    val ai: AiSettings = AiSettings.EMPTY,
    val voiceMode: VoiceMode = VoiceMode.RECORD,
    val learnTyping: Boolean = true,
    val rememberEmoji: Boolean = true,
    val clipboardHistory: Boolean = true,
    val clipboardRetentionHours: Int = 1,
)

/** One process, one DataStore. Every update transforms the latest committed data. */
internal class SettingsRepository internal constructor(
    context: Context,
    file: File = context.preferencesDataStoreFile("keyboard_settings"),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
    private val initial: AppSettings = runBlocking(Dispatchers.IO) {
        // The marker and imported data commit in the SAME transaction. A failed
        // import never marks itself complete, and old files cannot win again.
        val migrated = store.edit { prefs ->
            if (prefs[VERSION] == null) {
                val old = AiConfigStore.legacyPreferences(context)
                fun string(key: String, fallback: String) = old.firstNotNullOfOrNull {
                    it.getString("flutter.$key", null) ?: it.getString(key, null)
                } ?: fallback
                fun bool(key: String, fallback: Boolean): Boolean {
                    for (pref in old) for (name in listOf("flutter.$key", key)) {
                        if (pref.contains(name)) return pref.getBoolean(name, fallback)
                    }
                    return fallback
                }
                val ai = AiConfigStore.loadLegacy(context)
                write(prefs, AppSettings(
                    haptics = bool("haptics", true),
                    sound = bool("sound", false),
                    theme = string("theme", "system"),
                    language = string("ime_language", "en"),
                    defaultApiKey = string("gemini_api_key", ""),
                    ai = ai,
                ))
                prefs[VERSION] = 1
            }
        }
        decode(migrated)
    }
    val state: StateFlow<AppSettings> = store.data.map(::decode)
        .stateIn(scope, SharingStarted.Eagerly, initial)

    fun current(): AppSettings = runBlocking(Dispatchers.IO) { decode(store.data.first()) }

    suspend fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val saved = store.edit { prefs ->
            val next = transform(decode(prefs))
            write(prefs, next.copy(ai = next.ai.normalized().copy(savedAt = System.currentTimeMillis())))
        }
        return decode(saved)
    }

    // InputMethodService callbacks are synchronous. Only short local storage
    // work uses this adapter; requests and UI mutations run on Dispatchers.IO.
    fun updateBlocking(transform: (AppSettings) -> AppSettings): AppSettings =
        runBlocking(Dispatchers.IO) { update(transform) }

    internal fun close() = scope.cancel()
    internal suspend fun closeAndJoin() { scope.coroutineContext[Job]?.cancelAndJoin() }

    companion object {
        @Volatile private var instance: SettingsRepository? = null
        fun get(context: Context): SettingsRepository = instance ?: synchronized(this) {
            instance ?: SettingsRepository(context.applicationContext).also { instance = it }
        }
        private val VERSION = intPreferencesKey("native_schema")
        private val HAPTICS = booleanPreferencesKey("haptics")
        private val SOUND = booleanPreferencesKey("sound")
        private val THEME = stringPreferencesKey("theme")
        private val LANGUAGE = stringPreferencesKey("language")
        private val DEFAULT_KEY = stringPreferencesKey("default_api_key")
        private val AI = stringPreferencesKey("ai_config")
        private val VOICE_MODE = stringPreferencesKey("voice_mode")
        private val LEARN_TYPING = booleanPreferencesKey("learn_typing")
        private val REMEMBER_EMOJI = booleanPreferencesKey("remember_emoji")
        private val CLIPBOARD_HISTORY = booleanPreferencesKey("clipboard_history")
        private val CLIPBOARD_RETENTION = intPreferencesKey("clipboard_retention_hours")

        private fun decode(prefs: Preferences): AppSettings = AppSettings(
            haptics = prefs[HAPTICS] ?: true,
            sound = prefs[SOUND] ?: false,
            theme = prefs[THEME]?.takeIf { it in setOf("light", "dark", "system") } ?: "system",
            language = prefs[LANGUAGE] ?: "en",
            defaultApiKey = prefs[DEFAULT_KEY].orEmpty(),
            ai = AiConfigStore.decode(prefs[AI])?.normalized() ?: AiSettings.EMPTY,
            voiceMode = VoiceMode.fromId(prefs[VOICE_MODE]),
            learnTyping = prefs[LEARN_TYPING] ?: true,
            rememberEmoji = prefs[REMEMBER_EMOJI] ?: true,
            clipboardHistory = prefs[CLIPBOARD_HISTORY] ?: true,
            clipboardRetentionHours = (prefs[CLIPBOARD_RETENTION] ?: 1).takeIf { it in setOf(1, 24, 0) } ?: 1,
        )

        private fun write(prefs: androidx.datastore.preferences.core.MutablePreferences, value: AppSettings) {
            prefs[HAPTICS] = value.haptics
            prefs[SOUND] = value.sound
            prefs[THEME] = value.theme
            prefs[LANGUAGE] = value.language
            prefs[DEFAULT_KEY] = value.defaultApiKey
            prefs[AI] = AiConfigStore.encode(value.ai)
            prefs[VOICE_MODE] = value.voiceMode.id
            prefs[LEARN_TYPING] = value.learnTyping
            prefs[REMEMBER_EMOJI] = value.rememberEmoji
            prefs[CLIPBOARD_HISTORY] = value.clipboardHistory
            prefs[CLIPBOARD_RETENTION] = value.clipboardRetentionHours
        }
    }
}
