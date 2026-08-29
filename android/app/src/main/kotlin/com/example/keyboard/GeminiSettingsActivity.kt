package com.example.keyboard

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Small native screen for the user's Gemini API key + model, launched
 * directly from the keyboard (hold the mic button — or tap the mic when no
 * key is set yet).
 *
 * Being native and living in the SAME package (and process) as the IME,
 * whatever is saved here is guaranteed to be what the keyboard reads —
 * no Flutter bridge in between.
 */
class GeminiSettingsActivity : Activity() {

    private lateinit var keyEdit: EditText
    private lateinit var modelEdit: EditText
    private lateinit var statusText: TextView
    private lateinit var testButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bg = if (dark) Palette.dark.background else Palette.light.background
        val fg = if (dark) Palette.dark.keyText else Palette.light.keyText
        val sub = if (dark) Palette.dark.superColor else Palette.light.superColor

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(24), dp(28), dp(24), dp(24))
        }

        root.addView(
            TextView(this).apply {
                text = "Voice input — Gemini"
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(fg)
            }
        )
        root.addView(spaced(10))
        root.addView(
            TextView(this).apply {
                text = "The mic button on the keyboard uses your own Gemini API key " +
                    "(BYOK). The key is stored only on this device and is sent to " +
                    "Google only while you dictate."
                textSize = 13f
                setTextColor(sub)
            }
        )
        root.addView(spaced(20))
        root.addView(label("API key", fg))
        keyEdit = EditText(this).apply {
            textSize = 14f
            setTextColor(fg)
            setHintTextColor(sub)
            hint = "AIza…"
            maxLines = 1
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        root.addView(keyEdit)
        root.addView(spaced(16))
        root.addView(label("Model", fg))
        modelEdit = EditText(this).apply {
            textSize = 14f
            setTextColor(fg)
            setHintTextColor(sub)
            hint = "gemini-3.1-flash-lite"
            maxLines = 1
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        root.addView(modelEdit)
        root.addView(spaced(10))
        statusText = TextView(this).apply {
            textSize = 12f
            setTextColor(sub)
            visibility = View.GONE
        }
        root.addView(statusText)
        root.addView(spaced(14))

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        testButton = Button(this).apply {
            text = "Test"
            isAllCaps = false
            setOnClickListener { testKey() }
        }
        val saveButton = Button(this).apply {
            text = "Save"
            isAllCaps = false
            setOnClickListener { save() }
        }
        buttons.addView(
            testButton,
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(10) }
        )
        buttons.addView(
            saveButton,
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )
        root.addView(buttons)

        setContentView(root)

        // pre-fill with whatever is already stored
        val (currentKey, currentModel) = readCurrent()
        keyEdit.setText(currentKey)
        modelEdit.setText(currentModel)
    }

    private fun readCurrent(): Pair<String, String> {
        // 1) The plain file a previous save wrote (the same one the keyboard
        //    reads first).
        try {
            val f = File(filesDir, KeyboardService.GEMINI_KEYS_FILE)
            if (f.exists()) {
                val lines = f.readLines()
                val k = if (lines.isNotEmpty()) lines[0].trim() else ""
                val m = if (lines.size > 1) lines[1].trim() else ""
                if (k.isNotEmpty()) {
                    return k to (if (m.isNotEmpty()) m else GeminiApi.DEFAULT_MODEL_ID)
                }
            }
        } catch (t: Throwable) {
            // fall through to prefs
        }
        // 2) Prefs (e.g. saved from the Flutter app).
        val prefs = getSharedPreferences("${packageName}_preferences", Context.MODE_PRIVATE)
        val key = prefs.getString("flutter.${KeyboardService.kPrefGeminiKey}", null)
            ?: prefs.getString(KeyboardService.kPrefGeminiKey, null)
            ?: ""
        var model = ""
        val raw = prefs.getString("flutter.${KeyboardService.kPrefModels}", null)
            ?: prefs.getString(KeyboardService.kPrefModels, null)
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                var first: String? = null
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    if (o.optBoolean("default", false)) {
                        model = id
                        break
                    }
                    if (first == null) first = id
                }
                if (model.isEmpty()) model = first ?: ""
            } catch (t: Throwable) {
                // fall through to the built-in default
            }
        }
        if (model.isEmpty()) model = GeminiApi.DEFAULT_MODEL_ID
        return key to model
    }

    /** Keep the existing model list (if any), mark [newModel] as default. */
    private fun buildModelsJson(existing: String?, newModel: String): String {
        val arr = JSONArray()
        var hasNew = false
        if (!existing.isNullOrBlank()) {
            try {
                val old = JSONArray(existing)
                for (i in 0 until old.length()) {
                    val o = old.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    o.put("default", id == newModel)
                    if (id == newModel) hasNew = true
                    arr.put(o)
                }
            } catch (t: Throwable) {
                // corrupted list — start fresh below
            }
        }
        if (!hasNew) {
            arr.put(
                JSONObject()
                    .put("id", newModel)
                    .put("name", prettyModelId(newModel))
                    .put("default", true)
            )
        }
        return arr.toString()
    }

    private fun prettyModelId(id: String): String =
        id.split("-")
            .joinToString(" ") { if (it.isNotEmpty()) it[0].uppercase() + it.substring(1) else it }

    private fun save() {
        val key = keyEdit.text.toString().trim()
        if (key.isEmpty()) {
            toast("Enter your API key first")
            return
        }
        val model = modelEdit.text.toString().trim()
            .ifEmpty { GeminiApi.DEFAULT_MODEL_ID }
        val prefs = getSharedPreferences("${packageName}_preferences", Context.MODE_PRIVATE)
        val existing = prefs.getString("flutter.${KeyboardService.kPrefModels}", null)
            ?: prefs.getString(KeyboardService.kPrefModels, null)
        val modelsJson = buildModelsJson(existing, model)
        // Prefs: write BOTH the flutter.-prefixed and bare names (the Flutter
        // plugin prefixes keys; the keyboard tries both), commit() = sync.
        prefs.edit()
            .putString("flutter.${KeyboardService.kPrefGeminiKey}", key)
            .putString(KeyboardService.kPrefGeminiKey, key)
            .putString("flutter.${KeyboardService.kPrefModels}", modelsJson)
            .putString(KeyboardService.kPrefModels, modelsJson)
            .commit()
        // The plain file the keyboard reads first: synchronous, direct, no
        // SharedPreferences caching anywhere in between.
        val keysFile = File(filesDir, KeyboardService.GEMINI_KEYS_FILE)
        try {
            keysFile.writeText("$key\n$model\n")
        } catch (t: Throwable) {
            Log.e("GeminiSettings", "key file write failed", t)
        }
        // Verify what we just wrote so the user sees proof right here.
        val verified = try {
            val lines = keysFile.readLines()
            lines.isNotEmpty() && lines[0].trim() == key
        } catch (t: Throwable) {
            false
        }
        statusText.visibility = View.VISIBLE
        statusText.text = if (verified) {
            "Saved ✓ — key verified (${key.length} chars, model $model)"
        } else {
            "Saved to settings storage — if the mic still says no key, retry"
        }
        toast("Saved — go back and tap the mic")
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 1500)
    }

    private fun testKey() {
        val key = keyEdit.text.toString().trim()
        val model = modelEdit.text.toString().trim()
            .ifEmpty { GeminiApi.DEFAULT_MODEL_ID }
        if (key.isEmpty()) {
            toast("Enter your API key first")
            return
        }
        testButton.isEnabled = false
        statusText.visibility = View.VISIBLE
        statusText.text = "Testing…"
        Thread {
            val result = try {
                GeminiApi.generateText(key, model, "Reply with exactly: ok")
                "Connected to $model ✓"
            } catch (t: Throwable) {
                "Failed: ${t.message ?: "unknown error"}"
            }
            runOnUiThread {
                statusText.text = result
                testButton.isEnabled = true
            }
        }.start()
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun spaced(heightDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp)
        )
    }

    private fun label(text: String, color: Int): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(color)
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
    ).toInt()
}
