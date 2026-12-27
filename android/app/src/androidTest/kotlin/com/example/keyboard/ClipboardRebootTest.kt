package com.example.keyboard

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Environment
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** These two methods are run in separate instrumentation sessions with an adb reboot in between. */
@RunWith(AndroidJUnit4::class)
class ClipboardRebootTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext
    private val device get() = UiDevice.getInstance(instrumentation)
    private val repository get() = ClipboardRepository.get(app)

    @Test fun savePins() {
        val source = File(File(app.filesDir, "clipboard/sending").apply { mkdirs() }, "reboot-fixture.png")
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.clipboard", source)
        assertTrue(repository.capture(ClipData.newUri(app.contentResolver, "Pin through reboot", uri), 1))
        assertTrue(source.delete())
        assertTrue(repository.addText("Pinned before phone restart"))
        val clip = repository.list(1).first { it.text == "Pinned before phone restart" }
        val image = repository.list(1).first { it.file != null && repository.thumbnail(it)?.getPixel(0, 0) == Color.CYAN }
        assertTrue(repository.pin(setOf(clip.id, image.id), true))
    }

    @Test fun restorePins() {
        val entries = repository.list(1)
        assertTrue(entries.any { it.pinned && it.text == "Pinned before phone restart" })
        assertTrue(entries.any { it.pinned && it.file != null && repository.thumbnail(it)?.getPixel(0, 0) == Color.CYAN })
        SettingsRepository.get(app).updateBlocking { it.copy(language = "en", clipboardHistory = true, theme = "dark") }
        app.startActivity(Intent(app, FeatureEditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        assertTrue(device.wait(Until.hasObject(By.desc("Feature editor").focused(true)), 15_000))
        val clipboard = device.wait(Until.findObject(By.desc("Open clipboard")), 15_000)
        assertNotNull("Default IME did not restore after boot", clipboard)
        device.waitForIdle(); clipboard.click()
        val pinned = device.wait(Until.findObject(By.desc("Clipboard Pinned")), 8_000)
        assertNotNull(pinned); pinned.click()
        val text = device.wait(Until.findObject(By.desc("Clipboard: Pinned before phone restart")), 8_000)
        assertNotNull(text)
        assertTrue(device.hasObject(By.desc("Clipboard image")))
        text.click()
        assertTrue(device.wait(Until.hasObject(By.desc("Feature editor").text("Pinned before phone restart")), 8_000))
        val image = device.wait(Until.findObject(By.desc("Clipboard image")), 8_000)
        assertNotNull(image); image.click()
        assertTrue(device.wait(Until.hasObject(By.desc("Received image").textStartsWith("Image received image/png")), 8_000))
        val folder = File(app.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(folder, "ime-clipboard-after-reboot.png")))
    }
}
