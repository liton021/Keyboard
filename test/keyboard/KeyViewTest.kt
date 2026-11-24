import android.content.Context
import android.widget.ImageView
import android.widget.TextView
import com.example.keyboard.KeyView
import com.example.keyboard.KeyboardLayout

private fun KeyView.textAt(index: Int): String =
    (getChildAt(index) as TextView).text.toString()

fun main() {
    var passed = 0
    fun test(name: String, block: () -> Unit) {
        block()
        passed++
        println("PASS  $name")
    }

    test("top-row number hints survive initial and repeated shift refreshes") {
        for (i in KeyboardLayout.LETTER_ROW1.indices) {
            val letter = KeyboardLayout.LETTER_ROW1[i].toString()
            val digit = KeyboardLayout.NUMBERS[i].toString()
            val key = KeyView(Context())
            key.setContent(label = letter, superScript = digit, labelColor = 1, superColor = 2)
            check(key.childCount == 2)

            // KeyboardService refreshes all existing labels while building the
            // shift key, then again when shift / one-shot capitalization changes.
            for (shifted in listOf(false, true, false, true, true, false)) {
                val expectedLabel = KeyboardLayout.letterLabel(letter, shifted)
                key.updateLabel(expectedLabel)
                check(key.textAt(0) == expectedLabel) { "wrong main label for $letter" }
                check(key.textAt(1) == digit) { "number hint for $letter should remain $digit" }
            }
        }
    }

    test("a key without a number hint still updates its main label") {
        val key = KeyView(Context())
        key.setContent(label = "a", labelColor = 1, superColor = 2)
        key.updateLabel("A")
        check(key.childCount == 1)
        check(key.textAt(0) == "A")
    }

    test("replacing content clears the main label reference, not the hint") {
        val key = KeyView(Context())
        key.setContent(label = "q", superScript = "1", labelColor = 1, superColor = 2)
        key.setContent(iconRes = 1, superScript = "2", labelColor = 1, superColor = 2)
        key.updateLabel("Q")
        check(key.childCount == 2 && key.getChildAt(0) is ImageView)
        check(key.textAt(1) == "2")

        key.setContent(superScript = "3", labelColor = 1, superColor = 2)
        key.updateLabel("ignored")
        check(key.childCount == 1 && key.textAt(0) == "3")

        key.setContent(label = "w", superScript = "2", labelColor = 1, superColor = 2)
        key.updateLabel("W")
        check(key.textAt(0) == "W" && key.textAt(1) == "2")
    }

    println("\n$passed KeyView regression tests passed.")
}
