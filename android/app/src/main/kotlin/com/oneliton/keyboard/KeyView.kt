package com.oneliton.keyboard

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

/**
 * A single keyboard key. Renders a rounded-rectangle background that
 * reacts to the pressed state, without needing any XML drawables.
 */
class KeyView(context: Context) : TextView(context) {

    /** normal color to pressed color */
    var keyColors: Pair<Int, Int> = (0 to 0)
        set(value) {
            field = value
            applyBackground()
        }

    var cornerRadiusDp: Float = 10f
        set(value) {
            field = value
            applyBackground()
        }

    private val normalBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
    }

    private val pressedBg = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
    }

    private val stateBg = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), pressedBg)
        addState(intArrayOf(), normalBg)
    }

    init {
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        background = stateBg
    }

    private fun applyBackground() {
        val radius = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            cornerRadiusDp,
            resources.displayMetrics
        )
        normalBg.cornerRadius = radius
        normalBg.setColor(keyColors.first)
        pressedBg.cornerRadius = radius
        pressedBg.setColor(keyColors.second)
    }
}
