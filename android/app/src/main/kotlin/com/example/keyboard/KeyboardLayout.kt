package com.example.keyboard

/**
 * Pure layout/label rules for the letter grid.
 *
 * Kept free of Android imports so the shift-label and row-alignment
 * regressions can be tested on the JVM without an emulator.
 */
internal object KeyboardLayout {
    const val LETTER_ROW1 = "qwertyuiop"
    const val LETTER_ROW2 = "asdfghjkl"
    const val LETTER_ROW3 = "zxcvbnm"
    const val NUMBERS = "1234567890"

    /** Shift and backspace each occupy the space of 1.5 letter keys. */
    const val EDGE_KEY_WEIGHT = 1.5f

    /** The label shown on a letter key, matching the current shift state. */
    fun letterLabel(letter: String, shifted: Boolean): String =
        if (shifted) letter.uppercase() else letter

    /** Empty space on each side of the 9-key home row so it stays centered. */
    fun secondRowInset(): Float =
        (LETTER_ROW1.length - LETTER_ROW2.length) / 2f
}
