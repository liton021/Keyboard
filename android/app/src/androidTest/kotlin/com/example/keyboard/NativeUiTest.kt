package com.example.keyboard

import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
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

    /**
     * Compose test rules drive recomposition with a test clock. UiAutomator gestures and IME
     * window resizes happen outside those APIs, so pump the Compose clock explicitly while
     * waiting for IME-driven layout changes.
     */
    private fun pumpCompose(millis: Long = 320) {
        repeat(2) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(millis)
        }
        compose.waitForIdle()
    }

    private fun screenshot(name: String) {
        pumpCompose()
        device.waitForIdle()
        val folder = File(compose.activity.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews")
        folder.mkdirs()
        assertTrue(device.takeScreenshot(File(folder, "$name.png")))
    }

    private fun reset() {
        repo.updateBlocking { it.copy(haptics = true, sound = false, theme = "light", language = "en",
            defaultApiKey = "", ai = AiSettings.EMPTY, voiceMode = VoiceMode.RECORD) }
        compose.waitUntil(5_000) { repo.state.value.theme == "light" && repo.state.value.language == "en" }
        compose.waitForIdle()
    }

    private fun previewNode(): UiObject2? = device.findObject(By.desc("Typing preview"))

    /** Re-find the preview after IME window updates instead of reading a stale UiObject2. */
    private fun waitForPreviewText(expected: String, timeoutMs: Long = 5_000): String {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last = ""
        while (true) {
            pumpCompose()
            val node = previewNode()
            if (node != null) {
                val text = try { node.text } catch (_: StaleObjectException) { null }
                if (text != null) {
                    last = text
                    if (text.contains(expected)) return text
                }
            }
            if (SystemClock.uptimeMillis() >= deadline) break
            SystemClock.sleep(100)
        }
        fail("Typing preview never contained \"$expected\"; last text was \"$last\"")
        throw AssertionError("unreachable")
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
        compose.onNodeWithTag("add_ai").performScrollTo().performClick()
        compose.onNodeWithTag("model_id").performTextInput("gemini-ci-model")
        compose.onNodeWithTag("ai_editor").performScrollToNode(hasTestTag("api_key"))
        compose.onNodeWithTag("api_key").performTextInput("test-not-a-real-key")
        compose.onNodeWithTag("ai_editor").performScrollToNode(hasTestTag("save_ai"))
        compose.onNodeWithTag("save_ai").performClick()
        compose.waitUntil(5_000) { repo.current().ai.backends.any { it.model == "gemini-ci-model" } }
        assertEquals("test-not-a-real-key", AiConfigStore.load(compose.activity).backends.single().apiKey)
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("ai_editor")).fetchSemanticsNodes().isEmpty() }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("nav_keyboard")).fetchSemanticsNodes().isNotEmpty() }
        screenshot("voice-configured-light")
        compose.runOnUiThread { compose.activity.startActivity(Intent(compose.activity, AiSettingsActivity::class.java)) }
        assertTrue(device.wait(Until.hasObject(By.text("Voice input")), 5_000))
        repeat(3) {
            if (!device.hasObject(By.textContains("gemini-ci-model"))) {
                device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 0.7f)
            }
        }
        assertTrue(device.wait(Until.hasObject(By.textContains("gemini-ci-model")), 5_000))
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
        pumpCompose()
        val q = device.findObject(By.desc("q; hold for 1")).visibleBounds
        val number = device.findObject(By.desc("1")).visibleBounds
        assertTrue("Number row sits above QWERTY", number.bottom <= q.top)
        assertEquals("Number and letter columns align", number.centerX(), q.centerX())
        assertTrue("Letter boxes have compact proportions", q.height() < q.width() * 1.6)
        val space = device.findObject(By.desc("Space, English")).visibleBounds
        assertTrue("Spacebar spans more than three letter keys", space.width() > q.width() * 3)
        if (Build.VERSION.SDK_INT >= 30) {
            val navigation = compose.activity.window.decorView.rootWindowInsets
                .getInsets(android.view.WindowInsets.Type.navigationBars())
            val minStrip = (56 * compose.activity.resources.displayMetrics.density).toInt()
            assertTrue("Bottom keys must stay above the system IME hide/switcher controls",
                space.bottom <= device.displayHeight - maxOf(minStrip, navigation.bottom))
        }
        fun tap(description: String) {
            val key = device.wait(Until.findObject(By.desc(description)), 5_000)
            assertNotNull("Key missing: $description", key)
            key.click()
        }
        tap("h")
        tap("i; hold for 8")
        tap("Space, English")
        waitForPreviewText("hi ")
        tap("1")
        tap("2")
        tap("3")
        tap("Comma; hold for emoji")
        tap("Space, English")
        waitForPreviewText("hi 123, ")
        screenshot("ime-english-light")
        val bottom = device.findObject(By.desc("Space, English")).visibleBounds
        tap("?123")
        val symbolSpace = device.findObject(By.desc("Space, English")).visibleBounds
        assertEquals("Symbol page keeps the spacebar in place", bottom, symbolSpace)
        screenshot("ime-symbols-light")
        tap("1234")
        assertEquals("Second symbol page keeps the spacebar in place", bottom,
            device.findObject(By.desc("Space, English")).visibleBounds)
        tap("ABC")
        tap("Switch English and Bangla; hold for keyboard picker")
        tap("a")
        tap("m")
        tap("i; hold for 8")
        tap("Space, বাংলা")
        waitForPreviewText("আমি")
        screenshot("ime-bangla-light")
        repo.updateBlocking { it.copy(theme = "dark") }
        compose.waitUntil(5_000) { repo.state.value.theme == "dark" }
        device.waitForIdle()
        screenshot("ime-bangla-dark")
        tap("Show keyboard tools")
        tap("AI settings")
        assertTrue(device.wait(Until.hasObject(By.text("Voice input")), 5_000))
        screenshot("ime-gear-voice")
        device.pressBack()
    }

    @Test fun recordingRetriesThenFallsBackAndCanBeCancelled() {
        reset()
        LocalLiveServer().use { liveServer ->
        LocalAiServer(listOf(503, 503, 200)).use { server ->
            val a = AiBackend("a", "Primary", AiKind.GEMINI, "model-a", "test-key", server.baseUrl)
            val b = a.copy(id = "b", label = "Backup", model = "model-b")
            val live = a.copy(id = "live", model = "gemini-3.5-transcribe-live", baseUrl = liveServer.baseUrl)
            repo.updateBlocking { it.copy(ai = AiSettings(listOf(live, a, b), live.id)) }
            device.executeShellCommand("ime enable com.example.keyboard/.KeyboardService")
            device.executeShellCommand("ime set com.example.keyboard/.KeyboardService")
            val editor = device.wait(Until.findObject(By.desc("Typing preview")), 5_000)
            assertNotNull(editor)
            editor.click()
            pumpCompose()
            fun tap(label: String) {
                val view = device.wait(Until.findObject(By.desc(label)), 5_000)
                assertNotNull("Missing voice control: $label", view)
                view.click()
            }
            tap("Start recording")
            assertTrue(device.wait(Until.hasObject(By.desc("Send recording for transcription")), 5_000))
            screenshot("ime-recording")
            SystemClock.sleep(1_500)
            assertEquals("Record must not upload before Send", 0, server.count.get())
            assertEquals("Record must not open a Live socket", 0, liveServer.connections.get())
            tap("Send recording for transcription")
            waitForPreviewText("আমি বাংলা বলি", 15_000)
            assertEquals(3, server.count.get())
            assertTrue(server.requests[0].contains("/models/model-a:"))
            assertTrue(server.requests[1].contains("/models/model-a:"))
            assertTrue(server.requests[2].contains("/models/model-b:"))
            assertEquals(server.requests[0].substringAfter('\n'), server.requests[1].substringAfter('\n'))
            assertTrue(server.requests[0].contains("inline_data"))
            assertEquals("b", repo.current().ai.preferredId)
            screenshot("ime-voice-fallback")
            if (device.hasObject(By.desc("Show keyboard tools"))) tap("Show keyboard tools")
            tap("Start recording")
            tap("Cancel voice input")
            assertTrue(device.wait(Until.hasObject(By.desc("Start recording")), 5_000))
            assertEquals(3, server.count.get())
            assertEquals("আমি বাংলা বলি", waitForPreviewText("আমি বাংলা বলি"))
            assertEquals(0, liveServer.audioChunks.get())
        }
        }
    }

    @Test fun transcribeLiveWritesIntoEditorThenFinishesCancelsAndKeepsOnHide() {
        reset()
        LocalLiveServer().use { server ->
            val b = AiBackend("live", "3.5 Transcribe Live", AiKind.GEMINI,
                "gemini-3.5-transcribe-live", "test-key", server.baseUrl, enabled = false)
            val files = (1..3).map { b.copy(id = "file$it", model = "file-model-$it", label = "Record $it", enabled = true) }
            repo.updateBlocking { it.copy(ai = AiSettings(files + b, files.first().id, maxAttempts = 3)) }
            compose.onNodeWithTag("nav_voice").performClick()
            compose.onNodeWithTag("use_voice_live").performScrollTo().assertTextContains("Enable & use Live").performClick()
            compose.waitUntil(5_000) { repo.current().voiceMode == VoiceMode.LIVE && repo.current().ai.backend("live")!!.enabled }
            assertEquals("live", repo.current().ai.preferredId)
            compose.onNodeWithTag("voice_mode_panel").performScrollTo()
            screenshot("voice-live-selected")
            // A file winner/priority must never shadow Live, even after its limit.
            repo.updateBlocking { it.copy(ai = it.ai.copy(preferredId = files.first().id)) }
            compose.onNodeWithTag("nav_home").performClick()
            compose.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("typing_panel"))
            device.executeShellCommand("ime enable com.example.keyboard/.KeyboardService")
            device.executeShellCommand("ime set com.example.keyboard/.KeyboardService")
            val editor = device.wait(Until.findObject(By.desc("Typing preview")), 5_000)
            assertNotNull("Home typing preview did not return", editor)
            editor.click()
            pumpCompose()
            fun tap(label: String) {
                val node = device.wait(Until.findObject(By.desc(label)), 5_000)
                assertNotNull("Missing $label", node)
                node.click()
            }
            fun openLiveTools() {
                val deadline = SystemClock.uptimeMillis() + 5_000
                while (!device.hasObject(By.desc("Start live transcription")) && SystemClock.uptimeMillis() < deadline) {
                    if (device.hasObject(By.desc("Show keyboard tools"))) tap("Show keyboard tools")
                    SystemClock.sleep(50)
                }
                assertTrue("Live mic control did not return",
                    device.wait(Until.hasObject(By.desc("Start live transcription")), 5_000))
            }
            tap("Voice mode: Live; tap to switch")
            assertTrue(device.wait(Until.hasObject(By.desc("Start recording")), 5_000))
            tap("Voice mode: Record; tap to switch")
            openLiveTools()
            assertEquals(0, server.connections.get())
            screenshot("ime-live-ready")
            fun waitForPreviewExactly(expected: String, timeoutMs: Long = 15_000): String {
                val deadline = SystemClock.uptimeMillis() + timeoutMs
                var last = ""
                while (true) {
                    pumpCompose()
                    val text = try { previewNode()?.text } catch (_: StaleObjectException) { null }
                    if (text != null) {
                        last = text
                        if (text == expected) return text
                    }
                    if (SystemClock.uptimeMillis() >= deadline) break
                    SystemClock.sleep(100)
                }
                fail("Typing preview never became \"$expected\"; last text was \"$last\"")
                throw AssertionError("unreachable")
            }
            tap("Start live transcription")
            assertTrue(device.wait(Until.hasObject(By.descStartsWith("● Live")), 10_000))
            waitForPreviewExactly("আমি বাংলা")
            assertTrue(server.audioChunks.get() > 0)
            assertEquals(0, server.ended.get())
            screenshot("ime-live-preview")
            tap("Finish live transcription")
            waitForPreviewExactly("আমি বাংলা বলি", 15_000)
            assertEquals(1, server.ended.get())
            screenshot("ime-live-sent")
            tap("Space, English")
            waitForPreviewExactly("আমি বাংলা বলি ")
            openLiveTools()
            tap("Start live transcription")
            assertTrue(device.wait(Until.hasObject(By.descStartsWith("● Live")), 10_000))
            waitForPreviewExactly("আমি বাংলা বলি আমি বাংলা")
            tap("Cancel voice input")
            waitForPreviewExactly("আমি বাংলা বলি ")
            assertEquals(1, server.ended.get())
            openLiveTools()
            tap("Start live transcription")
            assertTrue(device.wait(Until.hasObject(By.descStartsWith("● Live")), 10_000))
            waitForPreviewExactly("আমি বাংলা বলি আমি বাংলা")
            device.pressBack() // Hiding the keyboard keeps the visible live words and closes the stream.
            pumpCompose()
            waitForPreviewExactly("আমি বাংলা বলি আমি বাংলা")
            assertEquals(1, server.ended.get())
            compose.waitUntil(5_000) { compose.activity.cacheDir.listFiles().orEmpty().none { it.name.startsWith("dictation_") } }
        }
    }
}
