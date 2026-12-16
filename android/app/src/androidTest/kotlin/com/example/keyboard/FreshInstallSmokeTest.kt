package com.example.keyboard

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The workflow runs this after pm clear in a new app process. */
@RunWith(AndroidJUnit4::class)
class FreshInstallSmokeTest {
    @Test fun freshInstallHasSafeDefaultsAndAnUnconfiguredStarterAi() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = SettingsRepository.get(context).current()
        assertEquals("system", prefs.theme)
        assertEquals("en", prefs.language)
        assertTrue(prefs.haptics)
        assertFalse(prefs.sound)
        assertEquals("", prefs.defaultApiKey)
        assertEquals(1, prefs.ai.backends.size)
        assertFalse(prefs.ai.hasUsableBackend)
        assertEquals(2, prefs.ai.attemptsPerBackend)
    }
}
