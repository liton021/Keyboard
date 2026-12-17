package com.example.keyboard

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText

/** Runs in a separate process so surrounding-text requests exercise real Binder IPC. */
class TypingBenchmarkActivity : Activity() {
    private lateinit var editor: EditText
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val delay = intent.getLongExtra("editor_delay_ms", 0).coerceIn(0, 100)
        editor = object : EditText(this) {
            override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
                val original = super.onCreateInputConnection(outAttrs) ?: return null
                return object : InputConnectionWrapper(original, false) {
                    override fun getSelectedText(flags: Int): CharSequence? {
                        SystemClock.sleep(delay)
                        return super.getSelectedText(flags)
                    }
                    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? {
                        SystemClock.sleep(delay)
                        return super.getTextBeforeCursor(n, flags)
                    }
                }
            }
        }.apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            contentDescription = "Benchmark editor"
            hint = "Typing performance fixture"
            gravity = android.view.Gravity.TOP
            requestFocus()
        }
        setContentView(editor)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) editor.post {
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showSoftInput(editor, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }
}
