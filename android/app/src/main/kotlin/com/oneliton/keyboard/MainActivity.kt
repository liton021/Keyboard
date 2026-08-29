package com.oneliton.keyboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * Host activity for the Flutter settings UI.
 *
 * Exposes a small MethodChannel so the Flutter side can:
 *  - open the system "Input method" settings page, and
 *  - query whether this app's IME is currently enabled.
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
                    else -> result.notImplemented()
                }
            }
    }

    /** True if [KeyboardService] is in the user's list of enabled IMEs. */
    private fun isImeEnabled(): Boolean {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val target = ComponentName(packageName, KeyboardService::class.java.name)
        return imm.enabledInputMethodList.any { it.serviceInfo == target }
    }

    companion object {
        const val CHANNEL_NAME = "oneliton/keyboard"
    }
}
