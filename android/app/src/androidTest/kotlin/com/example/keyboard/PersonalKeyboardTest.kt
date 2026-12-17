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
import android.view.inputmethod.EditorInfo
import androidx.core.content.FileProvider
import androidx.emoji2.text.EmojiCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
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
                db.rawQuery("SELECT context,token,uses FROM ngrams", null).use { cursor ->
                    while (cursor.moveToNext()) rows += "${cursor.getString(0)} -> ${cursor.getString(1)} (${cursor.getInt(2)})"
                }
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
    private fun open(options: Int = 0, inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, images: Boolean = true) {
        settings.updateBlocking { it.copy(language = "en", theme = "dark", learnTyping = true, rememberEmoji = true,
            clipboardHistory = true, clipboardRetentionHours = 1, haptics = false) }
        device.executeShellCommand("ime enable com.example.keyboard/.KeyboardService")
        device.executeShellCommand("ime set com.example.keyboard/.KeyboardService")
        context.startActivity(Intent(context, FeatureEditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("ime_options", options).putExtra("input_type", inputType).putExtra("images", images))
        assertTrue(device.wait(Until.hasObject(By.desc("Space, English")), 15_000))
        device.waitForIdle()
    }
    private fun tap(description: String) {
        val item = device.wait(Until.findObject(By.desc(description).enabled(true)), 8_000)
        assertNotNull("Missing $description", item)
        item.click(); device.waitForIdle()
    }
    private fun type(text: String) {
        for (char in text) when (char) {
            ' ' -> tap("Space, English")
            else -> {
                val key = device.findObject(By.desc(char.toString())) ?: device.findObject(By.descStartsWith("$char; hold for"))
                assertNotNull("Missing $char", key); key.click(); device.waitForIdle()
            }
        }
    }
    private fun text() = device.findObject(By.desc("Feature editor"))?.text.orEmpty()
    private fun expect(value: String) = await("Expected editor '$value', got '${text()}'") { text() == value }
    private fun screenshot(name: String) {
        val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews").apply { mkdirs() }
        device.waitForIdle(); assertTrue(device.takeScreenshot(File(folder, "$name.png")))
    }
    private fun copy(clip: ClipData) = instrumentation.runOnMainSync {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
    private fun clipboardTools() {
        if (device.hasObject(By.desc("Show keyboard tools"))) tap("Show keyboard tools")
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

    @Test fun emojiPickerRecentsVariantsAndWholeSequenceBackspace() {
        open()
        PersonalRepository.get(context).clearRecents()
        device.findObject(By.desc("Comma; hold for emoji")).longClick()
        assertTrue(device.wait(Until.hasObject(By.desc("Emoji grid")), 8_000))
        screenshot("ime-emoji-picker")
        tap("Emoji: grinning face"); expect("😀")
        tap("Return to letters")
        tap("Backspace"); expect("")
        device.findObject(By.desc("Comma; hold for emoji")).longClick()
        tap("Search emoji")
        for (c in "thumbs") tap("Emoji search key $c")
        val thumb = device.wait(Until.findObject(By.desc("Emoji: thumbs up")), 5_000)
        assertNotNull(thumb); thumb.longClick()
        tap("Emoji variant: thumbs up: medium skin tone")
        expect("👍🏽")
        tap("Return to letters"); tap("Backspace"); expect("")
        await("Recent emoji were not saved") { PersonalRepository.get(context).recentEmoji().containsAll(listOf("😀", "👍🏽")) }
        device.findObject(By.desc("Comma; hold for emoji")).longClick()
        screenshot("ime-emoji-recent")
        tap("Return to letters")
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
        device.findObject(By.desc("Comma; hold for emoji")).longClick()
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
        val card = device.wait(Until.findObject(By.desc("Clipboard: বাংলা clipboard text")), 8_000)
        assertNotNull(card); card.longClick()
        tap("Pin selected clips")
        await("Clip was not pinned") { clips.list(1).any { it.text == "বাংলা clipboard text" && it.pinned } }
        tap("Edit clipboard")
        tap("Clipboard: বাংলা clipboard text"); expect("বাংলা clipboard text")
        screenshot("ime-clipboard-pinned")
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
        tap("Back to keyboard")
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
        val clips = ClipboardRepository.isolated(context, clipName)
        assertTrue(clips.addText("keep pinned")); assertTrue(clips.addText("expire recent"))
        assertTrue(clips.pin(setOf(clips.list(1).first { it.text == "keep pinned" }.id), true))
        clips.cleanup(1, System.currentTimeMillis() + 7_200_000)
        assertEquals("keep pinned", clips.list(1).single().text)
        val sensitive = ClipData.newPlainText("sensitive", "not retained").apply {
            description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        }
        assertFalse(clips.capture(sensitive, 1)); assertEquals(1, clips.list(1).size)
        val ordinary = ClipData.newPlainText("fixture", "single current clip")
        assertTrue(clips.capture(ordinary, 1))
        clips.clear()
        assertFalse("Opening the keyboard must not resurrect a cleared current clip", clips.capture(ordinary, 1, newCopyEvent = false))
        assertTrue("A new explicit copy of the same text should be retained", clips.capture(ordinary, 1))
        assertFalse(clips.capture(ClipData.newPlainText("fixture", "disabled"), 1, allowed = { false }))
        clips.clear(); clips.close(); context.deleteDatabase(clipName)

        open(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertFalse(device.hasObject(By.desc("Open clipboard")))
        type("privacyfixtureword ")
        assertEquals("privacyfixtureword ", text())
        val count = context.openOrCreateDatabase("personal_typing.db", Context.MODE_PRIVATE, null).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM ngrams WHERE token='privacyfixtureword'", null).use { it.moveToFirst(); it.getInt(0) }
        }
        assertEquals("Private typing must not be learned", 0, count)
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
