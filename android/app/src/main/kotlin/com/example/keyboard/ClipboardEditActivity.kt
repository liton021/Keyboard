package com.example.keyboard

import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A regular editor keeps clipboard editing out of the IME's own input connection. */
class ClipboardEditActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra("clip_id", -1)
        val field = EditText(this).apply {
            setText(intent.getStringExtra("text").orEmpty())
            contentDescription = "Clipboard text editor"; gravity = Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = (20 * resources.displayMetrics.density).toInt()
            setPadding(inset, inset, inset, inset)
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            val padding = (20 * resources.displayMetrics.density).toInt()
            view.setPadding(padding + bars.left, padding + bars.top, padding + bars.right, padding + bars.bottom)
            insets
        }
        root.addView(TextView(this).apply { text = if (id < 0) "New clipboard text" else "Edit clipboard text"; textSize = 22f })
        root.addView(field, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(this).apply {
            text = "Save"; contentDescription = "Save clipboard text"
            setOnClickListener {
                val text = field.text.toString()
                lifecycleScope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        val repository = ClipboardRepository.get(this@ClipboardEditActivity)
                        if (id < 0) repository.addText(text) else repository.editText(id, text)
                    }
                    if (saved) finish() else field.error = "Use 1–65,536 characters; duplicate clips already exist."
                }
            }
        })
        root.addView(Button(this).apply { text = "Cancel"; setOnClickListener { finish() } })
        setContentView(root)
    }
}
