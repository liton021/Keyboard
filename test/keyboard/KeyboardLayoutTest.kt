import com.example.keyboard.KeyboardLayout

fun main() {
    var passed = 0
    fun test(name: String, block: () -> Unit) {
        block()
        passed++
        println("PASS  $name")
    }

    test("letter labels stay lowercase when shift is off") {
        for (c in KeyboardLayout.LETTER_ROW1 + KeyboardLayout.LETTER_ROW2 + KeyboardLayout.LETTER_ROW3) {
            check(KeyboardLayout.letterLabel(c.toString(), shifted = false) == c.toString())
        }
    }

    test("letter labels become uppercase when shift is on") {
        for (c in KeyboardLayout.LETTER_ROW1 + KeyboardLayout.LETTER_ROW2 + KeyboardLayout.LETTER_ROW3) {
            check(KeyboardLayout.letterLabel(c.toString(), shifted = true) == c.uppercaseChar().toString())
        }
    }

    test("shift label updates follow repeated toggles") {
        var shifted = false
        check(KeyboardLayout.letterLabel("a", shifted) == "a")
        shifted = !shifted
        check(KeyboardLayout.letterLabel("a", shifted) == "A")
        shifted = !shifted
        check(KeyboardLayout.letterLabel("a", shifted) == "a")
    }

    test("numbers and symbols are not changed by shift") {
        for (c in KeyboardLayout.NUMBERS + "@#\$%&*()_+-=[]{}|;:',.<>/?") {
            check(KeyboardLayout.letterLabel(c.toString(), shifted = true) == c.toString())
        }
    }

    test("home row is centered under the ten-key top row") {
        val inset = KeyboardLayout.secondRowInset()
        check(inset == 0.5f)
        check(inset * 2 + KeyboardLayout.LETTER_ROW2.length == KeyboardLayout.LETTER_ROW1.length.toFloat())
    }

    test("shift and backspace align the third row with the top row") {
        check(KeyboardLayout.EDGE_KEY_WEIGHT == 1.5f)
        check(
            KeyboardLayout.EDGE_KEY_WEIGHT * 2 + KeyboardLayout.LETTER_ROW3.length ==
                KeyboardLayout.LETTER_ROW1.length.toFloat()
        )
    }

    println("\n$passed keyboard layout tests passed.")
}
