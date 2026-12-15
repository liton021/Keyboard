package com.example.keyboard

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * Host activity for the Flutter settings UI.
 *
 * Exposes a small MethodChannel so the Flutter side can:
 *  - open the system "Input method" settings page,
 *  - query whether this app's IME is currently enabled,
 *  - grant/query the microphone permission (for voice dictation),
 *  - test one AI (any provider: key + model, BYOK voice input), and
 *  - open the keyboard's own native AI screen.
 */
class MainActivity : FlutterActivity() {

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL_NAME)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "openImeSettings" -> {
                        try {
                            startActivity(
                                Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                            result.success(true)
                        } catch (e: Exception) {
                            result.error("IME_SETTINGS_UNAVAILABLE", e.message, null)
                        }
                    }
                    "showImePicker" -> {
                        val imm =
                            getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                        imm.showInputMethodPicker()
                        result.success(true)
                    }
                    "isImeEnabled" -> result.success(isImeEnabled())
                    "recordAudioGranted" -> result.success(
                        checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                    )
                    "requestRecordAudioPermission" -> {
                        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            result.success(true)
                        } else {
                            // The dialog appears; the Flutter side re-queries
                            // 'recordAudioGranted' when the app resumes.
                            requestPermissions(
                                arrayOf(Manifest.permission.RECORD_AUDIO),
                                REQ_AUDIO
                            )
                            result.success(false)
                        }
                    }
                    "testGemini", "testAiBackend" -> {
                        val key = call.argument<String>("key").orEmpty()
                        val model = call.argument<String>("model").orEmpty()
                        if (key.isBlank() || model.isBlank()) {
                            result.success("Enter an API key and a model first.")
                        } else {
                            val backend = AiBackend(
                                id = "test",
                                label = call.argument<String>("name").orEmpty(),
                                kind = AiKind.fromName(call.argument<String>("kind")),
                                model = model,
                                apiKey = key,
                                baseUrl = call.argument<String>("baseUrl").orEmpty()
                            )
                            Thread {
                                val out = try {
                                    val reply = AiClient.ping(backend).replace('\n', ' ')
                                    "Connected to ${backend.model} ✓ — replied '${reply.take(24)}'"
                                } catch (t: Throwable) {
                                    "Failed: ${t.message ?: "unknown error"}"
                                }
                                Handler(Looper.getMainLooper()).post {
                                    result.success(out)
                                }
                            }.start()
                        }
                    }
                    /**
                     * The settings app's save. Writing the config through the
                     * SAME store the IME reads is what keeps the two screens in
                     * agreement: `AiConfigStore.save` writes `ai_config.json`
                     * and the mirrored prefs in Flutter's own file, so the mic
                     * has a key the moment the app saves one.
                     */
                    "saveAiConfig" -> {
                        val json = call.argument<String>("json").orEmpty()
                        try {
                            val decoded = AiConfigStore.decode(json)
                            if (decoded == null) {
                                result.error("BAD_CONFIG", "Not an AI config document", null)
                            } else {
                                AiConfigStore.save(this, decoded)
                                result.success(true)
                            }
                        } catch (e: Exception) {
                            result.error("SAVE_FAILED", e.message, null)
                        }
                    }
                    /** Read back what the keyboard sees, for a consistency check. */
                    "loadAiConfig" -> {
                        try {
                            result.success(AiConfigStore.encode(AiConfigStore.load(this)))
                        } catch (e: Exception) {
                            result.error("LOAD_FAILED", e.message, null)
                        }
                    }
                    "openAiSettings" -> {
                        try {
                            startActivity(
                                Intent(this, AiSettingsActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                            result.success(true)
                        } catch (e: Exception) {
                            result.error("AI_SETTINGS_UNAVAILABLE", e.message, null)
                        }
                    }
                    else -> result.notImplemented()
                }
            }
    }

    /** True if [KeyboardService] is in the user's list of enabled IMEs. */
    private fun isImeEnabled(): Boolean {
        val imm =
            getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val target = ComponentName(packageName, KeyboardService::class.java.name)
        return imm.enabledInputMethodList.any { it.serviceInfo == target }
    }

    companion object {
        const val CHANNEL_NAME = "oneliton/keyboard"
        const val REQ_AUDIO = 1001
    }
}
