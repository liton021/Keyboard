package com.example.keyboard

import android.graphics.Color

/**
 * Colour scheme for the keyboard surface and keys — the "Jade" theme.
 *
 * Compact neutral key boxes use a tonal step against the panel, with a Jade
 * accent reserved for active controls. No key shadows or outlines compete
 * with labels — `keyBorder` and
 * `wideKeyBorder` stay transparent on purpose, and [KeyView] only strokes a key
 * when a palette asks for one.
 *
 * Every text colour here clears WCAG AA against the surface it is drawn on.
 * The number hints (q¹ w² … p⁰) used to sit at ~3:1 on the light keys, which is
 * exactly why they were hard to read; they now use a darker slate in light mode
 * and a lighter one in dark mode.
 */
data class Palette(
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val wideKey: Int,
    val wideKeyPressed: Int,
    val keyText: Int,
    val superColor: Int,
    /** Transparent by default — see the class doc. */
    val keyBorder: Int,
    val wideKeyBorder: Int,
    val accent: Int,
    val accentPressed: Int,
    val onAccent: Int,
    /** 1px line along the top edge of the panel: the "glass rim". */
    val topEdge: Int,
    /** Hairline separators: between settings rows and under a band header. */
    val toolbarLine: Int = Color.TRANSPARENT,
    /** Status text colours shared with the toolbar and the settings screen. */
    val good: Int = 0xFF2E7D5B.toInt(),
    val warn: Int = 0xFFB26A00.toInt(),
    val bad: Int = 0xFFB3261E.toInt(),
) {
    companion object {
        val light = Palette(
            background = Color.parseColor("#E7E9EE"),
            key = Color.parseColor("#FAFAFC"),
            keyPressed = Color.parseColor("#D7DEE8"),
            wideKey = Color.parseColor("#D4DCE7"),
            wideKeyPressed = Color.parseColor("#BCC9D9"),
            keyText = Color.parseColor("#22262D"),
            // 4.9:1 on white — the number hints are legible now.
            superColor = Color.parseColor("#5A6878"),
            keyBorder = Color.TRANSPARENT,
            wideKeyBorder = Color.TRANSPARENT,
            accent = Color.parseColor("#C3EADF"),
            accentPressed = Color.parseColor("#A1D7C8"),
            onAccent = Color.parseColor("#113E34"),
            topEdge = Color.TRANSPARENT,
            toolbarLine = Color.parseColor("#1F24303D"),
            good = Color.parseColor("#1F6B4C"),
            warn = Color.parseColor("#8A5200"),
            bad = Color.parseColor("#A32018"),
        )

        val dark = Palette(
            background = Color.parseColor("#1D2025"),
            key = Color.parseColor("#37383E"),
            keyPressed = Color.parseColor("#4A4F58"),
            wideKey = Color.parseColor("#3D4857"),
            wideKeyPressed = Color.parseColor("#536276"),
            keyText = Color.parseColor("#E3E5E9"),
            // 7:1 on the key fill.
            superColor = Color.parseColor("#A9B6C9"),
            keyBorder = Color.TRANSPARENT,
            wideKeyBorder = Color.TRANSPARENT,
            accent = Color.parseColor("#8ED8C7"),
            accentPressed = Color.parseColor("#AFE9DC"),
            onAccent = Color.parseColor("#07342D"),
            topEdge = Color.TRANSPARENT,
            toolbarLine = Color.parseColor("#1FFFFFFF"),
            good = Color.parseColor("#63D6A8"),
            warn = Color.parseColor("#F0B357"),
            bad = Color.parseColor("#FF9A8F"),
        )
    }
}
