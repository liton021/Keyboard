package android.view

import android.content.Context
import android.graphics.drawable.StateListDrawable

open class View(private val context: Context) {
    val resources get() = context.resources
    var background: StateListDrawable? = null
    fun getContext(): Context = context
}

object Gravity {
    const val CENTER = 17
    const val TOP = 48
    const val END = 0x00800005
}
