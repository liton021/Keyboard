package com.oneliton.keyboard

import android.graphics.Color

/** Color scheme for the keyboard surface and keys. */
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
            keyPressed = Color.parseColor("#DDE0E4"),
            wideKey = Color.parseColor("#E3E6EA"),
            wideKeyPressed = Color.parseColor("#CDD1D8"),
            keyText = Color.parseColor("#202124")
        )

        val dark = Palette(
            background = Color.parseColor("#0F1115"),
            key = Color.parseColor("#1F2329"),
            keyPressed = Color.parseColor("#3A3F47"),
            wideKey = Color.parseColor("#2A2F37"),
            wideKeyPressed = Color.parseColor("#454C56"),
            keyText = Color.parseColor("#E8EAED")
        )
    }
}
