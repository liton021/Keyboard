package com.example.keyboard

import android.content.Intent
import android.os.Environment
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TypingPerformanceTest {
    @Test fun measureActualImeWithNormalAndSlowSeparateProcessEditors() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val repository = SettingsRepository.get(context)
        val results = JSONArray()
        device.executeShellCommand("ime enable com.example.keyboard/.KeyboardService")
        device.executeShellCommand("ime set com.example.keyboard/.KeyboardService")
        try {
            for (language in listOf("en", "bn")) for (delay in listOf(0L, 20L)) {
                repository.updateBlocking { it.copy(language = language, haptics = false, sound = false) }
                val editorDescription = "Benchmark editor $language $delay"
                context.startActivity(Intent().setClassName(context, "com.example.keyboard.TypingBenchmarkActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("editor_delay_ms", delay).putExtra("scenario", editorDescription))
                val editor = device.wait(Until.findObject(By.desc(editorDescription)), 10_000)
                assertNotNull(editor)
                val spaceDescription = "Space, ${if (language == "bn") "বাংলা" else "English"}"
                assertTrue("IME did not open for $language/$delay", device.wait(Until.hasObject(By.desc(spaceDescription)), 20_000))
                // Wait until the IME window has finished moving into place; taking
                // tap coordinates during its show animation loses taps on API 24.
                var spaceBounds = device.findObject(By.desc(spaceDescription))?.visibleBounds
                    ?: error("Missing $spaceDescription")
                var stableSince = SystemClock.uptimeMillis()
                while (SystemClock.uptimeMillis() - stableSince < 400) {
                    SystemClock.sleep(100)
                    device.waitForIdle()
                    val next = device.findObject(By.desc(spaceDescription))?.visibleBounds ?: spaceBounds
                    if (next != spaceBounds) {
                        spaceBounds = next
                        stableSince = SystemClock.uptimeMillis()
                    }
                }
                val letters = "amibanglaboli".repeat(3)
                val positions = letters.toSet().associateWith { letter ->
                    val key = device.findObject(By.desc(letter.toString()))
                        ?: device.findObject(By.descStartsWith("$letter; hold for"))
                    assertNotNull("Missing key $letter", key)
                    key.visibleCenter
                }
                TypingDiagnostics.reset()
                val started = SystemClock.elapsedRealtime()
                for (letter in letters) {
                    val point = positions.getValue(letter)
                    val down = SystemClock.uptimeMillis()
                    // Queue DOWN and UP back-to-back instead of waiting for the
                    // DOWN round trip. A slow emulator can otherwise hold a key
                    // past the long-press timeout, turning i/o into digits and
                    // cancelling the click.
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                            point.x.toFloat(), point.y.toFloat(), 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
                        try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event, false)) }
                        finally { event.recycle() }
                    }
                    SystemClock.sleep(30)
                }
                device.waitForIdle()
                // View clicks are posted to the main looper after ACTION_UP.
                // With a slow editor the final callbacks can still be queued
                // after waitForIdle returns, so wait for all handlers to finish.
                var snapshot = TypingDiagnostics.snapshot()
                val drainDeadline = SystemClock.uptimeMillis() + 10_000
                while (snapshot.first.size < letters.length && SystemClock.uptimeMillis() < drainDeadline) {
                    SystemClock.sleep(20)
                    snapshot = TypingDiagnostics.snapshot()
                }
                val elapsed = SystemClock.elapsedRealtime() - started
                val (timings, reads) = snapshot
                TypingDiagnostics.enabled = false
                val observedText = device.findObject(By.desc(editorDescription))?.text.orEmpty()
                assertEquals("Every rapid tap must reach the editor; editor text was \"$observedText\"",
                    letters.length, timings.size)
                val expected = if (language == "en") letters else {
                    val rules = context.assets.open("avro/AvroPhonetic.tsv").bufferedReader().use { it.readText() }
                    PhoneticEngine(AvroGrammar.parse(rules)).convert(letters)
                }
                assertEquals(expected, device.findObject(By.desc(editorDescription)).text)
                val ordered = timings.sorted()
                results.put(JSONObject().put("language", language).put("editor_read_delay_ms", delay)
                    .put("keys", timings.size).put("editor_reads", reads).put("elapsed_ms", elapsed)
                    .put("key_handler_p50_ms", ordered[ordered.size / 2] / 1_000_000.0)
                    .put("key_handler_p95_ms", ordered[(ordered.size * 0.95).toInt().coerceAtMost(ordered.lastIndex)] / 1_000_000.0)
                    .put("key_handler_max_ms", ordered.last() / 1_000_000.0))
                if (language == "en") {
                    // A fast composing path must still stop composing after a
                    // cursor move, preserve the suffix, and delete at that cursor.
                    device.pressDPadLeft()
                    device.waitForIdle()
                    val a = device.findObject(By.desc("a"))
                    assertNotNull(a)
                    a.click()
                    device.waitForIdle()
                    assertEquals(letters.dropLast(1) + "a" + letters.last(),
                        device.findObject(By.desc(editorDescription)).text)
                    device.findObject(By.desc("Backspace")).click()
                    device.waitForIdle()
                    assertEquals(letters, device.findObject(By.desc(editorDescription)).text)

                    // Tap the visible margin just outside a key surface. It is
                    // still part of the intended key hit target.
                    val edge = device.findObject(By.desc("a")).visibleBounds
                    device.click(edge.left - 2, edge.centerY())
                    device.waitForIdle()
                    assertEquals(letters.dropLast(1) + "a" + letters.last(),
                        device.findObject(By.desc(editorDescription)).text)
                }
            }
        } finally {
            TypingDiagnostics.enabled = false
            val directory = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "previews").apply { mkdirs() }
            File(directory, "typing-performance.json").writeText(JSONObject()
                .put("version", BuildConfig.VERSION_NAME).put("results", results).toString(2))
            device.pressBack()
        }
    }
}
