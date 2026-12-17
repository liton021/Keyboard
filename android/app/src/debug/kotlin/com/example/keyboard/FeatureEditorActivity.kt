package com.example.keyboard

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat

/** Debug-only, synthetic-content editor for actual IME integration checks. */
class FeatureEditorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val result = TextView(this).apply { contentDescription = "Received image"; text = "No image received" }
        val editor = object : EditText(this) {
            override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
                val connection = super.onCreateInputConnection(outAttrs) ?: return null
                if (!intent.getBooleanExtra("images", true)) return connection
                EditorInfoCompat.setContentMimeTypes(outAttrs, arrayOf("image/png", "image/jpeg"))
                @Suppress("DEPRECATION")
                return InputConnectionCompat.createWrapper(connection, outAttrs, InputConnectionCompat.OnCommitContentListener { content, flags, _ ->
                    try {
                        if (flags and InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0) content.requestPermission()
                        val bytes = contentResolver.openInputStream(content.contentUri)?.use { it.readBytes() } ?: return@OnCommitContentListener false
                        result.text = "Image received ${content.description.getMimeType(0)} ${bytes.size} bytes"
                        if (flags and InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0) content.releasePermission()
                        true
                    } catch (_: Exception) { result.text = "Image read failed"; false }
                })
            }
        }.apply {
            inputType = intent.getIntExtra("input_type", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
            imeOptions = intent.getIntExtra("ime_options", 0)
            contentDescription = "Feature editor"; hint = "Type here"
            textSize = 20f; gravity = Gravity.TOP
            setText(intent.getStringExtra("text").orEmpty()); setSelection(text.length)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            addView(TextView(this@FeatureEditorActivity).apply { text = "Lipiswar typing preview"; textSize = 22f })
            addView(result)
            addView(editor, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        editor.requestFocus()
        editor.postDelayed({ (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT) }, 300)
    }
}
