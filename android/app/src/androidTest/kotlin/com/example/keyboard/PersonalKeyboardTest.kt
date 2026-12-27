package com.example.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Environment
import android.os.PersistableBundle
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import androidx.core.content.FileProvider
import androidx.emoji2.text.EmojiCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersonalKeyboardTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device get() = UiDevice.getInstance(instrumentation)
    private val settings get() = SettingsRepository.get(context)
    @get:Rule val failureEvidence = object : TestWatcher() {
        override fun failed(error: Throwable, description: Description) {
            val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews").apply { mkdirs() }
            device.takeScreenshot(File(folder, "failed-${description.methodName}.png"))
            device.dumpWindowHierarchy(File(folder, "failed-${description.methodName}.xml"))
            context.openOrCreateDatabase("personal_typing.db", Context.MODE_PRIVATE, null).use { db ->
                val rows = mutableListOf<String>()
                runCatching { db.rawQuery("SELECT context,token,uses FROM ngrams", null).use { cursor ->
                    while (cursor.moveToNext()) rows += "${cursor.getString(0)} -> ${cursor.getString(1)} (${cursor.getInt(2)})"
                } }
                File(folder, "failed-${description.methodName}-learning.txt").writeText(rows.joinToString("\n"))
            }
        }
    }
    private fun await(message: String, predicate: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 12_000
        while (SystemClock.uptimeMillis() < end) {
            if (predicate()) return
            SystemClock.sleep(80)
        }
        assertTrue(message, predicate())
    }
    private var language = "en"
    private lateinit var editorDescription: String
    private fun open(options: Int = 0, inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
        images: Boolean = true, language: String = "en", theme: String = "dark") {
        this.language = language
        settings.updateBlocking { it.copy(language = language, theme = theme, learnTyping = true, rememberEmoji = true,
            clipboardHistory = true, clipboardRetentionHours = 1, haptics = false) }
        device.executeShellCommand("ime enable com.example.keyboard/.KeyboardService")
        device.executeShellCommand("ime set com.example.keyboard/.KeyboardService")
        // When replacing a focused editor on API 36, the outgoing IME can still
        // expose its spacebar before the new editor takes control of the window.
        editorDescription = "Feature editor ${SystemClock.elapsedRealtimeNanos()}"
        context.startActivity(Intent(context, FeatureEditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("ime_options", options).putExtra("input_type", inputType).putExtra("images", images)
            .putExtra("editor_description", editorDescription))
        assertTrue("New test editor did not take focus", device.wait(Until.hasObject(By.desc(editorDescription).focused(true)), 15_000))
        assertTrue("IME did not open for the new editor", device.wait(Until.hasObject(By.desc(spaceKey())), 15_000))
        device.waitForIdle()
    }
    private fun press(selector: BySelector, label: String, long: Boolean = false) {
        val item = device.wait(Until.findObject(selector.enabled(true)), 8_000)
            ?: throw AssertionError("Missing $label")
        if (long) item.longClick() else item.click()
        device.waitForIdle()
    }
    private fun tap(description: String) = press(By.desc(description), description)
    private fun openEmoji() = press(By.desc("Comma; hold for emoji"), "emoji shortcut", long = true)
    private fun type(text: String) {
        for (char in text) when (char) {
            ' ' -> tap(spaceKey())
            else -> press(By.desc(Pattern.compile("${Pattern.quote(char.toString())}(; hold for .+)?")), char.toString())
        }
    }
    private fun spaceKey() = "Space, ${if (language == "bn") "বাংলা" else "English"}"
    private fun text() = device.findObject(By.desc(editorDescription))?.text.orEmpty()
    private fun expect(value: String) = await("Expected editor '$value', got '${text()}'") { text() == value }
    private fun screenshot(name: String) {
        val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews").apply { mkdirs() }
        device.waitForIdle(); assertTrue(device.takeScreenshot(File(folder, "$name.png")))
    }
    private fun copy(clip: ClipData) = instrumentation.runOnMainSync {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
    private fun clipboardTools() {
        tap("Open clipboard")
    }

    @Test fun completionNextWordAndReferenceGeometryUseTheActualIme() {
        open()
        assertFalse(device.hasObject(By.text("Suggestions")))
        assertFalse(device.hasObject(By.text("টাইপ করুন")))
        val q = device.findObject(By.desc("q; hold for 1")).visibleBounds
        val a = device.findObject(By.desc("a")).visibleBounds
        val shiftRowZ = device.findObject(By.desc("z")).visibleBounds
        val space = device.findObject(By.desc("Space, English")).visibleBounds
        val unit = device.displayWidth / 706f
        assertEquals(62 * unit, q.width().toFloat(), 3 * unit)
        assertEquals(70 * unit, q.height().toFloat(), 3 * unit)
        assertEquals(35 * unit, (a.left - q.left).toFloat(), 2 * unit)
        assertEquals(q.width().toFloat(), shiftRowZ.width().toFloat(), 2 * unit)
        assertEquals(273 * unit, space.width().toFloat(), 3 * unit)
        screenshot("ime-reference-empty")
        type("hel")
        assertTrue(device.wait(Until.hasObject(By.desc("Choose hello")), 10_000))
        screenshot("ime-partial-completion")
        tap("Choose hello"); expect("hello ")
        type("how are ")
        assertTrue(device.wait(Until.hasObject(By.desc("Choose you")), 10_000))
        screenshot("ime-next-word")
        tap("Choose you"); expect("hello how are you ")
    }

    @Test fun movingCursorOrSelectingTextKeepsOldWordAndEditsAtNewLocation() {
        open()
        type("hel")
        assertTrue(device.wait(Until.hasObject(By.desc("Choose hello").enabled(true)), 8_000))
        device.pressDPadLeft()
        device.waitForIdle()
        assertFalse(device.hasObject(By.desc("Choose hello").enabled(true)))
        type("a"); expect("heal")
        assertTrue(device.pressKeyCode(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON))
        device.waitForIdle()
        type("b"); expect("b")
    }

    @Test fun emojiPickerRecentsVariantsAndWholeSequenceBackspace() {
        open()
        PersonalRepository.get(context).clearRecents()
        openEmoji()
        assertTrue(device.wait(Until.hasObject(By.desc("Emoji grid")), 8_000))
        screenshot("ime-emoji-picker")
        tap("Emoji: grinning face"); expect("😀")
        tap("Return to letters")
        tap("Backspace"); expect("")
        openEmoji()
        tap("Search emoji")
        for (c in "thumbs") tap("Emoji search key $c")
        val thumb = device.wait(Until.findObject(By.desc("Emoji: thumbs up")), 5_000)
        assertNotNull(thumb); thumb.longClick()
        tap("Emoji variant: thumbs up: medium skin tone")
        expect("👍🏽")
        tap("Return to letters"); tap("Backspace"); expect("")
        await("Recent emoji were not saved") { PersonalRepository.get(context).recentEmoji().containsAll(listOf("😀", "👍🏽")) }
        openEmoji()
        screenshot("ime-emoji-recent")
        tap("Return to letters")
    }

    @Test fun banglaPhoneticCandidatesAndCorpusNextWordsAreSelectable() {
        open(language = "bn", theme = "light")
        type("ban")
        assertTrue("Incomplete Roman spelling should suggest বাংলা", device.wait(Until.hasObject(By.desc("Choose বাংলা").enabled(true)), 8_000))
        screenshot("ime-bangla-phonetic-alternatives")
        tap("Choose বাংলা"); expect("বাংলা ")
        assertTrue("Bengali next word is missing after acceptance", device.wait(Until.hasObject(By.desc("Choose ভাষা").enabled(true)), 8_000))
        screenshot("ime-bangla-corpus-next-word")
        tap("Choose ভাষা"); expect("বাংলা ভাষা ")
    }

    @Test fun actualTypingLearnsNovelWordsAndTheirEmojiContext() {
        open()
        PersonalRepository.get(context).clearLearning()
        type("zuralen vopiki zuralen vopiki zuralen ")
        expect("zuralen vopiki zuralen vopiki zuralen ")
        assertTrue("Learned next word missing from '${text()}'", device.wait(Until.hasObject(By.desc("Choose vopiki").enabled(true)), 10_000))
        tap("Choose vopiki")
        expect("zuralen vopiki zuralen vopiki zuralen vopiki ")
        type("zuralen ")
        openEmoji()
        // Use search so earlier tests' recents cannot change which grid is initially visible.
        tap("Search emoji")
        for (c in "grinning") tap("Emoji search key $c")
        tap("Emoji: grinning face")
        tap("Return to letters")
        type(" zuralen ")
        assertTrue(device.wait(Until.hasObject(By.desc("Choose 😀")), 10_000))
        screenshot("ime-personal-emoji-prediction")
        tap("Choose 😀")
        assertTrue(text().endsWith("zuralen 😀"))
        open()
        type("zur")
        assertTrue("Novel words must survive an editor restart", device.wait(Until.hasObject(By.desc("Choose zuralen")), 10_000))
        screenshot("ime-personal-word-completion")
    }

    @Test fun clipboardCardsPastePinAndDeliverActualImageBytes() {
        open()
        val clips = ClipboardRepository.get(context)
        copy(ClipData.newPlainText("fixture", "")); clips.clear()
        copy(ClipData.newPlainText("fixture", "বাংলা clipboard text"))
        await("Copied text not captured") { clips.list(1).any { it.text == "বাংলা clipboard text" } }
        copy(ClipData.newPlainText("fixture", "A second copied note with several lines\nLine two\nLine three"))
        await("Second clip not captured") { clips.list(1).count { it.text != null } >= 2 }
        clipboardTools()
        screenshot("ime-clipboard-recent")
        tap("Pin clip: বাংলা clipboard text")
        await("Clip was not pinned") { clips.list(1).any { it.text == "বাংলা clipboard text" && it.pinned } }
        tap("Clipboard Pinned")
        tap("Clipboard: বাংলা clipboard text"); expect("বাংলা clipboard text")
        screenshot("ime-clipboard-pinned")
        tap("Unpin clip: বাংলা clipboard text")
        await("Unpin did not commit") { clips.list(1).any { it.text == "বাংলা clipboard text" && !it.pinned } }
        tap("Back to keyboard")
        val dir = File(context.filesDir, "clipboard/sending").apply { mkdirs() }
        val image = File(dir, "synthetic-ci-image.png")
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        copy(ClipData.newUri(context.contentResolver, "Synthetic test image", FileProvider.getUriForFile(context, "${context.packageName}.clipboard", image)))
        await("Copied image not captured") { clips.list(1).any { it.file != null } }
        context.startActivity(Intent().setClassName("com.example.keyboard.receiver", "com.example.keyboard.receiver.ReceiveActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        assertTrue(device.wait(Until.hasObject(By.desc("External image editor")), 8_000))
        assertTrue(device.wait(Until.hasObject(By.desc("Open clipboard")), 8_000))
        clipboardTools()
        screenshot("ime-clipboard-image")
        tap("Clipboard image")
        await("Editor did not receive readable PNG bytes") { device.findObject(By.desc("Received image"))?.text?.contains("Image received image/png") == true }
        tap("Clipboard history: on")
        await("History switch did not persist") { !settings.current().clipboardHistory }
        copy(ClipData.newPlainText("fixture", "history-off-fixture"))
        SystemClock.sleep(300)
        assertTrue(clips.list(1).none { it.text == "history-off-fixture" })
        tap("Clipboard history: off")
        await("Clipboard history did not resume") { settings.current().clipboardHistory }
        assertTrue(device.wait(Until.hasObject(By.desc("Clipboard history: on")), 5_000))
        copy(ClipData.newPlainText("fixture", "history-resumed-fixture"))
        await("New copy not captured after resuming") { clips.list(1).any { it.text == "history-resumed-fixture" } }
        assertTrue(clips.list(1).none { it.text == "history-off-fixture" })
        tap("Back to keyboard")
    }

    @Test fun sevenCopiesFromAnotherAppAreAvailableAndNewCopiesRefreshAnOpenPanel() {
        // This normal field disables spelling hints. Clipboard still works here.
        val input = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        open(inputType = input)
        val clips = ClipboardRepository.get(context)
        copy(ClipData.newPlainText("fixture", "")); clips.clear()
        context.startActivity(Intent().setClassName("com.example.keyboard.receiver", "com.example.keyboard.receiver.ReceiveActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("copy_only", true))
        val externalCopy = By.desc("Copy next fixture from external app")
        assertTrue(device.wait(Until.hasObject(externalCopy), 8_000))
        for (index in 1..7) {
            device.findObject(externalCopy).click()
            assertTrue("External copy $index not made", device.wait(Until.hasObject(By.text("Cross-app clip $index")), 2_000))
            // Allow the Android listener to read that clip before the system slot is replaced.
            val deadline = SystemClock.uptimeMillis() + 2_000L
            while (clips.list(1).none { it.text == "Cross-app clip $index" } && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(20)
            assertTrue("External copy $index was not saved with the keyboard hidden", clips.list(1).any { it.text == "Cross-app clip $index" })
        }
        assertEquals((7 downTo 1).map { "Cross-app clip $it" }, clips.list(1).filterNot { it.pinned }.take(7).map { it.text })
        open(inputType = input); clipboardTools()
        assertTrue(device.wait(Until.hasObject(By.desc("Clipboard: Cross-app clip 7")), 4_000))
        val started = SystemClock.elapsedRealtime()
        copy(ClipData.newPlainText("fixture", "New while clipboard is open"))
        // Don't leave/reopen the panel: its newest card should update in place.
        assertTrue(device.wait(Until.hasObject(By.desc("Clipboard: New while clipboard is open")), 3_000))
        val elapsed = SystemClock.elapsedRealtime() - started
        val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews").apply { mkdirs() }
        File(folder, "clipboard-live-refresh.json").writeText(JSONObject().put("visible_within_ms", elapsed).put("external_copies", 7).toString(2))
        tap("Clipboard: New while clipboard is open"); expect("New while clipboard is open")
    }

    @Test fun upgradesClipboardV2InPlaceWithoutResurrectingClearedClip() {
        val name = "clipboard-v2-${SystemClock.uptimeMillis()}.db"
        val now = System.currentTimeMillis()
        val previous = ClipData.newPlainText("fixture", "already cleared on old version")
        val fingerprint = java.security.MessageDigest.getInstance("SHA-256")
            .digest("already cleared on old version\u0000null\u0001".toByteArray()).joinToString("") { "%02x".format(it) }
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE clips (id INTEGER PRIMARY KEY, hash TEXT UNIQUE NOT NULL, text TEXT, file TEXT, mime TEXT NOT NULL, pinned INTEGER NOT NULL DEFAULT 0, copied_at INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE clipboard_state (id INTEGER PRIMARY KEY, fingerprint TEXT NOT NULL)")
            db.execSQL("INSERT INTO clips VALUES (42,'seed','pinned on v2',NULL,'text/plain',1,?)", arrayOf(now))
            db.execSQL("INSERT INTO clips VALUES (43,'seed2','recent on v2',NULL,'text/plain',0,?)", arrayOf(now))
            db.execSQL("INSERT INTO clipboard_state VALUES (1,?)", arrayOf(fingerprint))
            db.version = 2
        }
        val clips = ClipboardRepository.isolated(context, name)
        try {
            assertEquals(3, clips.readableDatabase.version)
            assertTrue(clips.list(1).any { it.id == 42L && it.pinned && it.text == "pinned on v2" })
            assertTrue(clips.list(1).any { it.id == 43L && !it.pinned && it.text == "recent on v2" })
            assertFalse(clips.capture(previous, 1, newCopyEvent = false))
            assertTrue(clips.capture(previous, 1, newCopyEvent = true))
        } finally { clips.close(); context.deleteDatabase(name) }
    }

    @Test fun persistentPersonalDataAndPrivateFieldGuards() {
        val name = "personal-test-${SystemClock.uptimeMillis()}.db"
        var repository = PersonalRepository.isolated(context, name)
        val event = LearningEvent(listOf("orbital", "garden"), Prediction("🌻", CandidateKind.EMOJI), true, System.currentTimeMillis())
        repository.learn(event); repository.rememberEmoji("👍🏽"); repository.close()
        repository = PersonalRepository.isolated(context, name)
        val catalog = EmojiCatalog(context.assets.open("emoji/catalog.tsv").bufferedReader().use { it.readLines() })
        val predictor = PredictionEngine(SuggestionEngine(emptyList(), emptyList()), emptyList(), catalog)
        assertEquals("🌻", repository.predict(predictor, KeyboardLanguage.ENGLISH, "", listOf("orbital", "garden"), true).first().text)
        assertEquals(listOf("👍🏽"), repository.recentEmoji())
        assertTrue(repository.predict(predictor, KeyboardLanguage.ENGLISH, "", listOf("orbital", "garden"), false).isEmpty())
        repository.forget("🌻")
        assertTrue(repository.predict(predictor, KeyboardLanguage.ENGLISH, "", listOf("orbital", "garden"), true).isEmpty())
        repository.clearLearning(); repository.clearRecents(); repository.close(); context.deleteDatabase(name)

        val clipName = "clipboard-test-${SystemClock.uptimeMillis()}.db"
        var clips = ClipboardRepository.isolated(context, clipName)
        assertTrue(clips.addText("keep pinned"))
        repeat(10) { assertTrue(clips.addText("recent $it")) }
        assertTrue(clips.pin(setOf(clips.list(1).first { it.text == "keep pinned" }.id), true))
        clips.close()
        clips = ClipboardRepository.isolated(context, clipName)
        clips.cleanup(1, System.currentTimeMillis() + 7_200_000)
        assertEquals("keep pinned", clips.list(1).single { it.pinned }.text)
        assertEquals((9 downTo 3).map { "recent $it" }, clips.list(1).filterNot { it.pinned }.map { it.text })
        val sensitive = ClipData.newPlainText("sensitive", "not retained").apply {
            description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        }
        assertFalse(clips.capture(sensitive, 1)); assertEquals(8, clips.list(1).size)
        val ordinary = ClipData.newPlainText("fixture", "single current clip")
        assertTrue(clips.capture(ordinary, 1))
        clips.clear()
        assertFalse("Opening the keyboard must not resurrect a cleared current clip", clips.capture(ordinary, 1, newCopyEvent = false))
        assertTrue("A new explicit copy of the same text should be retained", clips.capture(ordinary, 1))
        assertFalse(clips.capture(ClipData.newPlainText("fixture", "disabled"), 1, allowed = { false }))
        clips.clear(); clips.close(); context.deleteDatabase(clipName)

        open(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertFalse(device.hasObject(By.desc("Open clipboard")))
        copy(ClipData.newPlainText("fixture", "private-clipboard-fixture"))
        type("privacyfixtureword ")
        assertEquals("privacyfixtureword ", text())
        val count = context.openOrCreateDatabase("personal_typing.db", Context.MODE_PRIVATE, null).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM ngrams WHERE token='privacyfixtureword'", null).use { it.moveToFirst(); it.getInt(0) }
        }
        assertEquals("Private typing must not be learned", 0, count)
        open(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        clipboardTools()
        assertFalse(ClipboardRepository.get(context).list(1).any { it.text == "private-clipboard-fixture" })
        tap("Back to keyboard")
    }

    @Test fun bundledFontCoversTheEntireOfflineEmojiCatalogue() {
        open()
        await("Bundled emoji font did not initialize") { EmojiCompat.get().loadState == EmojiCompat.LOAD_STATE_SUCCEEDED }
        val catalog = EmojiCatalog(context.assets.open("emoji/catalog.tsv").bufferedReader().use { it.readLines() })
        val missing = catalog.entries.filterNot { EmojiCompat.get().hasEmojiGlyph(it.text) }
        val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews").apply { mkdirs() }
        File(folder, "emoji-coverage.json").writeText(JSONObject().put("unicode", "17.0").put("catalogue", catalog.entries.size)
            .put("missing_glyphs", missing.size).toString(2))
        assertTrue("Font is missing ${missing.size} sequences: ${missing.take(8).map { it.name }}", missing.isEmpty())
    }
}
