package com.example.keyboard

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun importsNewestLegacyDocumentAndNeverImportsItAgain() = runBlocking {
        val prefs = context.getSharedPreferences(AiConfigStore.FLUTTER_PREFS_FILE, Context.MODE_PRIVATE)
        val originalPrefs = HashMap(prefs.all)
        val legacyFile = File(context.filesDir, AiConfigStore.AI_CONFIG_FILE)
        val originalFile = legacyFile.takeIf { it.exists() }?.readText()
        val storeFile = File(context.cacheDir, "migration-${System.nanoTime()}.preferences_pb")
        val a = AiBackend("a", "Original", AiKind.GEMINI, "model-a", "test-legacy-key")
        val older = AiSettings(listOf(a), a.id, savedAt = 10)
        val newer = older.copy(backends = listOf(a.copy(label = "Newest")), attemptsPerBackend = 3, savedAt = 20)
        var repository: SettingsRepository? = null
        try {
            prefs.edit().clear().putString("flutter.ai_config", AiConfigStore.encode(older))
                .putBoolean("flutter.haptics", false).putBoolean("flutter.sound", true)
                .putString("flutter.theme", "dark").putString("flutter.ime_language", "bn")
                .putString("flutter.gemini_api_key", "test-default").commit()
            legacyFile.writeText(AiConfigStore.encode(newer))
            repository = SettingsRepository(context, storeFile)
            val imported = repository.current()
            assertEquals("Newest", imported.ai.backends.single().label)
            assertEquals("test-legacy-key", imported.ai.backends.single().apiKey)
            assertEquals(3, imported.ai.attemptsPerBackend)
            assertEquals("dark", imported.theme)
            assertEquals("bn", imported.language)
            assertFalse(imported.haptics)
            assertTrue(imported.sound)
            assertEquals("test-default", imported.defaultApiKey)
            assertEquals(VoiceMode.RECORD, imported.voiceMode)
            repository.update { it.copy(theme = "light", voiceMode = VoiceMode.LIVE, ai = it.ai.copy(backends = emptyList())) }
            // A newer legacy timestamp must not resurrect deliberately removed AIs.
            legacyFile.writeText(AiConfigStore.encode(newer.copy(savedAt = Long.MAX_VALUE)))
            repository.closeAndJoin()
            repository = SettingsRepository(context, storeFile)
            assertTrue(repository.current().ai.backends.isEmpty())
            assertEquals("light", repository.current().theme)
            assertEquals(VoiceMode.LIVE, repository.current().voiceMode)
        } finally {
            repository?.close()
            prefs.edit().clear().apply {
                originalPrefs.forEach { (key, value) -> when (value) {
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                } }
            }.commit()
            if (originalFile == null) legacyFile.delete() else legacyFile.writeText(originalFile)
        }
    }

    @Test fun storageTransactionsPreserveIndependentUpdatesAndRemovedBackends() = runBlocking {
        val repository = SettingsRepository(context, File(context.cacheDir, "updates-${System.nanoTime()}.preferences_pb"))
        try {
            val a = AiBackend("a", "A", AiKind.GEMINI, "model-a", "test-key")
            val b = a.copy(id = "b", model = "model-b")
            repository.update { it.copy(ai = AiSettings(listOf(a, b), a.id)) }
            val snapshot = repository.current().ai
            repository.update { it.copy(sound = true, theme = "dark", ai = it.ai.copy(backends = listOf(b.copy(apiKey = "changed")))) }
            val result = AiFailover.run(listOf(a, b)) { AiOutcome.Success("ok", 1) }
            repository.update { latest -> latest.copy(ai = AiFailover.mergeOutcome(latest.ai, snapshot, result, 100)) }
            val latest = repository.current()
            assertTrue(latest.sound)
            assertEquals("dark", latest.theme)
            assertEquals(listOf("b"), latest.ai.backends.map { it.id })
            assertEquals("changed", latest.ai.backends.single().apiKey)
        } finally { repository.close() }
    }
}
