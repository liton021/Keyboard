package com.example.keyboard

import android.content.Intent
import android.os.Environment
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationInsetsTest {
    @Test fun bottomKeysClearGestureNavigationAndSystemImeButtons() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        SettingsRepository.get(context).updateBlocking { it.copy(language = "en", voiceMode = VoiceMode.RECORD) }
        context.startActivity(Intent().setClassName(context, "com.example.keyboard.TypingBenchmarkActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("scenario", "Navigation editor"))
        assertNotNull(device.wait(Until.findObject(By.desc("Space, English")), 20_000))
        // Wait for the IME window's show animation to settle before measuring.
        var spaceBounds = device.findObject(By.desc("Space, English"))?.visibleBounds
            ?: error("Missing Space, English")
        var stableSince = android.os.SystemClock.uptimeMillis()
        while (android.os.SystemClock.uptimeMillis() - stableSince < 400) {
            SystemClock.sleep(100)
            device.waitForIdle()
            val next = device.findObject(By.desc("Space, English"))?.visibleBounds ?: spaceBounds
            if (next != spaceBounds) {
                spaceBounds = next
                stableSince = SystemClock.uptimeMillis()
            }
        }
        val density = context.resources.displayMetrics.density
        val safeBottom = device.displayHeight - (56 * density).toInt()
        for (description in listOf("Space, English", "?123", "Comma; hold for emoji")) {
            val bounds = device.findObject(By.desc(description)).visibleBounds
            assertTrue("$description overlaps the reserved system IME controls: $bounds; safeBottom=$safeBottom",
                bounds.bottom <= safeBottom)
        }
        // When exposed by Android's IME renderer, check the actual system
        // button bounds too, rather than relying only on navigation insets.
        val space = device.findObject(By.desc("Space, English")).visibleBounds
        for (id in listOf("input_method_nav_back", "input_method_nav_ime_switcher")) {
            device.findObject(By.res("android", id))?.let { button ->
                assertTrue("System $id must stay below the keys", space.bottom + (8 * density).toInt() <= button.visibleBounds.top)
            }
        }
        val directory = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(directory, "ime-navigation-gesture.png")))
        device.pressBack()
    }
}
