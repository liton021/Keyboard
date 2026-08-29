package com.example.keyboard

import android.graphics.Color

/** Color scheme for the keyboard surface and keys (Gboard 2026 style). */
data class Palette(
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val wideKey: Int,
    val wideKeyPressed: Int,
    val keyText: Int,
    val superColor: Int
) {
    companion object {
        val light = Palette(
            background = Color.parseColor("#F1F3F4"),
            key = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#DFE2E7"),
            wideKey = Color.parseColor("#D5DCE8"),
            wideKeyPressed = Color.parseColor("#BFC9DA"),
            keyText = Color.parseColor("#1F2124"),
            superColor = Color.parseColor("#5F6368")
        )

        // Gboard dark: near-black bluish surface, grey keys, steel-blue
        // function keys.
        val dark = Palette(
            background = Color.parseColor("#14171E"),
            key = Color.parseColor("#262B34"),
            keyPressed = Color.parseColor("#3A4150"),
            wideKey = Color.parseColor("#3F4C63"),
            wideKeyPressed = Color.parseColor("#55648A"),
            keyText = Color.parseColor("#D6DBE3"),
            superColor = Color.parseColor("#8F99A8")
        )
    }
}
