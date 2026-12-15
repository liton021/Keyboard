package com.example.keyboard

import android.graphics.Color

/**
 * Colour scheme for the keyboard surface and keys — the "Jade" theme.
 *
 * The look is a quiet instrument panel: one cool, low-chroma panel, keys that
 * sit a step lighter than it, and a single deep-jade accent reserved for the
 * two keys that change state (shift, return). Depth comes from a real drop
 * shadow and the tonal step, never from a 1px outline — `keyBorder` and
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
            background = Color.parseColor("#E9EDF3"),
            key = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#DCE4F0"),
            wideKey = Color.parseColor("#DCE3EE"),
            wideKeyPressed = Color.parseColor("#C4D0E2"),
            keyText = Color.parseColor("#141A24"),
            // 4.9:1 on white — the number hints are legible now.
            superColor = Color.parseColor("#5A6878"),
            keyBorder = Color.TRANSPARENT,
            wideKeyBorder = Color.TRANSPARENT,
            accent = Color.parseColor("#0E6E62"),
            accentPressed = Color.parseColor("#0A574E"),
            onAccent = Color.parseColor("#FFFFFF"),
            topEdge = Color.parseColor("#B3FFFFFF"),
            toolbarLine = Color.parseColor("#1F24303D"),
            good = Color.parseColor("#1F6B4C"),
            warn = Color.parseColor("#8A5200"),
            bad = Color.parseColor("#A32018"),
        )

        val dark = Palette(
            background = Color.parseColor("#0D1119"),
            key = Color.parseColor("#1D2532"),
            keyPressed = Color.parseColor("#3A475C"),
            wideKey = Color.parseColor("#29323F"),
            wideKeyPressed = Color.parseColor("#3E4C63"),
            keyText = Color.parseColor("#F2F6FB"),
            // 7:1 on the key fill.
            superColor = Color.parseColor("#A9B6C9"),
            keyBorder = Color.TRANSPARENT,
            wideKeyBorder = Color.TRANSPARENT,
            accent = Color.parseColor("#57D9BF"),
            accentPressed = Color.parseColor("#86E8D4"),
            onAccent = Color.parseColor("#04211C"),
            topEdge = Color.parseColor("#14FFFFFF"),
            toolbarLine = Color.parseColor("#1FFFFFFF"),
            good = Color.parseColor("#63D6A8"),
            warn = Color.parseColor("#F0B357"),
            bad = Color.parseColor("#FF9A8F"),
        )
    }
}
