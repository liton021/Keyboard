package com.example.keyboard

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Run first, immediately after adb install -r replaces the legacy fixture. */
@RunWith(AndroidJUnit4::class)
class UpgradeSmokeTest {
    @Test fun anInstalledUpgradeKeepsEveryExistingSettingAndImeIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = SettingsRepository.get(context).current()
        assertEquals("dark", prefs.theme)
        assertEquals("bn", prefs.language)
        assertFalse(prefs.haptics)
        assertTrue(prefs.sound)
        assertEquals("test-default", prefs.defaultApiKey)
        assertEquals(listOf("legacy-a", "legacy-b"), prefs.ai.backends.map { it.id })
        assertEquals(listOf("test-key-a", "test-key-b"), prefs.ai.backends.map { it.apiKey })
        assertEquals("legacy-b", prefs.ai.preferredId)
        assertEquals(3, prefs.ai.attemptsPerBackend)
        assertEquals(4, prefs.ai.maxAttempts)
        assertEquals(600_000L, prefs.ai.cooldownMs)
        assertTrue(ImePlatform.isEnabled(context))
        assertTrue(ImePlatform.isSelected(context))
    }
}
