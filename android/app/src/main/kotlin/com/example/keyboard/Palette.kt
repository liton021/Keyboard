package com.example.keyboard

import android.graphics.Color

/** Color scheme for the keyboard surface and keys (Gboard-inspired). */
data class Palette(
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val wideKey: Int,
    val wideKeyPressed: Int,
    val keyText: Int
) {
    companion object {
        val light = Palette(
            background = Color.parseColor("#F1F3F4"),
            key = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#DFE2E7"),
            wideKey = Color.parseColor("#E4E6EA"),
            wideKeyPressed = Color.parseColor("#CDD1D8"),
            keyText = Color.parseColor("#1F2124")
        )

        // Gboard dark: very dark bluish surface, soft blue-grey keys.
        val dark = Palette(
            background = Color.parseColor("#12151C"),
            key = Color.parseColor("#232833"),
            keyPressed = Color.parseColor("#3A4150"),
            wideKey = Color.parseColor("#2C323E"),
            wideKeyPressed = Color.parseColor("#454D5C"),
            keyText = Color.parseColor("#DDE1E7")
        )
    }
}
