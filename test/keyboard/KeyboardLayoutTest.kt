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

    test("shift tap: off -> one-shot -> caps lock -> off") {
        val S = KeyboardLayout.ShiftMode
        check(KeyboardLayout.nextShiftTap(S.OFF) == S.ONE_SHOT)
        check(KeyboardLayout.nextShiftTap(S.ONE_SHOT) == S.CAPS_LOCK)
        check(KeyboardLayout.nextShiftTap(S.CAPS_LOCK) == S.OFF)
    }

    test("one-shot shift resets to off after a character is committed") {
        val S = KeyboardLayout.ShiftMode
        check(KeyboardLayout.afterCommit(S.ONE_SHOT) == S.OFF)
        check(KeyboardLayout.afterCommit(S.CAPS_LOCK) == S.CAPS_LOCK)
        check(KeyboardLayout.afterCommit(S.OFF) == S.OFF)
    }

    test("caps lock stays on until explicitly released") {
        val S = KeyboardLayout.ShiftMode
        check(KeyboardLayout.afterCommit(S.CAPS_LOCK) == S.CAPS_LOCK)
        check(KeyboardLayout.nextShiftTap(S.CAPS_LOCK) == S.OFF)
    }

    test("long-press toggles caps lock") {
        val S = KeyboardLayout.ShiftMode
        check(KeyboardLayout.shiftLongPress(S.OFF) == S.CAPS_LOCK)
        check(KeyboardLayout.shiftLongPress(S.ONE_SHOT) == S.CAPS_LOCK)
        check(KeyboardLayout.shiftLongPress(S.CAPS_LOCK) == S.OFF)
    }

    test("auto-capitalize produces a one-shot shift") {
        check(KeyboardLayout.autoCapitalizeMode() == KeyboardLayout.ShiftMode.ONE_SHOT)
    }

    test("only off mode is unshifted") {
        check(!KeyboardLayout.ShiftMode.OFF.isShifted())
        check(KeyboardLayout.ShiftMode.ONE_SHOT.isShifted())
        check(KeyboardLayout.ShiftMode.CAPS_LOCK.isShifted())
    }

    println("\n$passed keyboard layout tests passed.")
}
