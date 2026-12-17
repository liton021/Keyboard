package com.example.keyboard

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** Divide the cell grid BEFORE applying key gutters, including fractional end cells. */
internal class ReferenceKeyRow(context: Context) : LinearLayout(context) {
    override fun shouldDelayChildPressedState() = false
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val weights = (0 until childCount).sumOf { (getChildAt(it).layoutParams as LayoutParams).weight.toDouble() }.toFloat()
        var position = 0f
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as LayoutParams
            val start = (position / weights * width).roundToInt()
            position += lp.weight
            val end = (position / weights * width).roundToInt()
            child.measure(MeasureSpec.makeMeasureSpec((end - start - lp.leftMargin - lp.rightMargin).coerceAtLeast(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((height - lp.topMargin - lp.bottomMargin).coerceAtLeast(0), MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(width, height)
    }
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val weights = (0 until childCount).sumOf { (getChildAt(it).layoutParams as LayoutParams).weight.toDouble() }.toFloat()
        var position = 0f
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as LayoutParams
            val x = (position / weights * width).roundToInt() + lp.leftMargin
            child.layout(x, lp.topMargin, x + child.measuredWidth, lp.topMargin + child.measuredHeight)
            position += lp.weight
        }
    }
}
