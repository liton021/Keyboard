package com.example.keyboard

import android.content.Intent
import android.os.Environment
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val repo get() = SettingsRepository.get(compose.activity)

    private fun screenshot(name: String) {
        device.waitForIdle()
        val folder = File(compose.activity.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews")
        folder.mkdirs()
        assertTrue(device.takeScreenshot(File(folder, "$name.png")))
    }

    private fun reset() {
        repo.updateBlocking { it.copy(haptics = true, sound = false, theme = "light", language = "en",
            defaultApiKey = "", ai = AiSettings.EMPTY) }
        compose.waitForIdle()
    }

    @Test fun settingsAreSharedAndBothThemesRender() {
        reset()
        screenshot("home-light")
        compose.onNodeWithTag("nav_keyboard").performClick()
        compose.onNodeWithTag("theme_dark").performClick()
        compose.waitUntil(5_000) { repo.current().theme == "dark" }
        compose.onNodeWithTag("Key sound").performClick()
        compose.waitUntil(5_000) { repo.current().sound }
        screenshot("keyboard-settings-dark")
        compose.onNodeWithTag("nav_voice").performClick()
        screenshot("voice-dark")
        compose.onNodeWithTag("nav_keyboard").performClick()
        compose.onNodeWithTag("theme_light").performClick()
        compose.onNodeWithTag("nav_voice").performClick()
        compose.onNodeWithTag("add_ai").performClick()
        compose.onNodeWithTag("model_id").performTextInput("gemini-ci-model")
        compose.onNodeWithTag("api_key").performScrollTo().performTextInput("test-not-a-real-key")
        compose.onNodeWithTag("save_ai").performScrollTo().performClick()
        compose.waitUntil(5_000) { repo.current().ai.backends.any { it.model == "gemini-ci-model" } }
        assertEquals("test-not-a-real-key", AiConfigStore.load(compose.activity).backends.single().apiKey)
        screenshot("voice-configured-light")
        compose.runOnUiThread { compose.activity.startActivity(Intent(compose.activity, AiSettingsActivity::class.java)) }
        assertTrue(device.wait(Until.hasObject(By.text("gemini-ci-model")), 5_000))
        screenshot("gear-voice-same-settings")
        device.pressBack()
    }

    @Test fun actualImeTypesBanglaAndEnglishAndOpensSharedVoiceScreen() {
        reset()
        device.executeShellCommand("ime enable com.example.keyboard/.KeyboardService")
        device.executeShellCommand("ime set com.example.keyboard/.KeyboardService")
        val editor = device.wait(Until.findObject(By.desc("Typing preview")), 5_000)
        assertNotNull(editor)
        editor.click()
        assertTrue(device.wait(Until.hasObject(By.desc("Switch English and Bangla; hold for keyboard picker")), 5_000))
        fun tap(description: String) {
            val key = device.wait(Until.findObject(By.desc(description)), 5_000)
            assertNotNull("Key missing: $description", key)
            key.click()
        }
        tap("h")
        tap("i; hold for 8")
        tap("Space, English")
        assertTrue(editor.text.contains("hi "))
        screenshot("ime-english-light")
        tap("Switch English and Bangla; hold for keyboard picker")
        tap("a")
        tap("m")
        tap("i; hold for 8")
        tap("Space, বাংলা")
        assertTrue(editor.text.contains("আমি"))
        screenshot("ime-bangla-light")
        repo.updateBlocking { it.copy(theme = "dark") }
        device.waitForIdle()
        screenshot("ime-bangla-dark")
        tap("Show keyboard tools")
        tap("AI settings")
        assertTrue(device.wait(Until.hasObject(By.text("Voice input")), 5_000))
        screenshot("ime-gear-voice")
        device.pressBack()
    }
}
