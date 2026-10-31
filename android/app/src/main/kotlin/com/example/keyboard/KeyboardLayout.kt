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

    /** Shift modes: off, one-shot (single capital), caps lock (stays on). */
    enum class ShiftMode { OFF, ONE_SHOT, CAPS_LOCK }

    /** Whether a shift mode produces uppercase letters. */
    fun ShiftMode.isShifted(): Boolean = this != ShiftMode.OFF

    /**
     * Transition on a shift tap.
     *
     * State machine (Gboard-style):
     *   OFF        -> ONE_SHOT   (single capital, then back to lower)
     *   ONE_SHOT   -> CAPS_LOCK  (second tap locks uppercase)
     *   CAPS_LOCK  -> OFF        (tap again to release)
     *
     * Timing-independent: two consecutive taps (without typing in between)
     * promote to caps lock, matching "1 click = one upper, 2 clicks = hold".
     */
    fun nextShiftTap(mode: ShiftMode): ShiftMode = when (mode) {
        ShiftMode.OFF -> ShiftMode.ONE_SHOT
        ShiftMode.ONE_SHOT -> ShiftMode.CAPS_LOCK
        ShiftMode.CAPS_LOCK -> ShiftMode.OFF
    }

    /** Transition on a shift long-press: toggle caps lock. */
    fun shiftLongPress(mode: ShiftMode): ShiftMode =
        if (mode == ShiftMode.CAPS_LOCK) ShiftMode.OFF else ShiftMode.CAPS_LOCK

    /** Reset one-shot shift after a character is committed. */
    fun afterCommit(mode: ShiftMode): ShiftMode =
        if (mode == ShiftMode.ONE_SHOT) ShiftMode.OFF else mode

    /** Auto-capitalize sets a one-shot shift. */
    fun autoCapitalizeMode(): ShiftMode = ShiftMode.ONE_SHOT
}
