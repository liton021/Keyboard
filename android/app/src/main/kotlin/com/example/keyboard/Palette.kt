package com.example.keyboard

import android.graphics.Color

/** Color scheme for the keyboard surface and rectangular keys. */
data class Palette(
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val wideKey: Int,
    val wideKeyPressed: Int,
    val keyText: Int,
    val superColor: Int,
    val keyBorder: Int,
    val wideKeyBorder: Int,
    val accent: Int,
    val accentPressed: Int,
    val onAccent: Int
) {
    companion object {
        val light = Palette(
            background = Color.parseColor("#EEF1F5"),
            key = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#D7DEE8"),
            wideKey = Color.parseColor("#DDE4EE"),
            wideKeyPressed = Color.parseColor("#C7D2E2"),
            keyText = Color.parseColor("#18202B"),
            superColor = Color.parseColor("#5A6675"),
            keyBorder = Color.parseColor("#D8DEE7"),
            wideKeyBorder = Color.parseColor("#C9D3E0"),
            accent = Color.parseColor("#356AE6"),
            accentPressed = Color.parseColor("#2857C4"),
            onAccent = Color.parseColor("#FFFFFF")
        )

        val dark = Palette(
            background = Color.parseColor("#11151C"),
            key = Color.parseColor("#232A35"),
            keyPressed = Color.parseColor("#364152"),
            wideKey = Color.parseColor("#303A49"),
            wideKeyPressed = Color.parseColor("#46556C"),
            keyText = Color.parseColor("#F2F5F9"),
            superColor = Color.parseColor("#A8B3C2"),
            keyBorder = Color.parseColor("#343E4D"),
            wideKeyBorder = Color.parseColor("#414D60"),
            accent = Color.parseColor("#4F7BE8"),
            accentPressed = Color.parseColor("#3D63C0"),
            onAccent = Color.parseColor("#FFFFFF")
        )
    }
}
