package com.example.keyboard

import android.content.Context
import androidx.emoji2.bundled.BundledEmojiCompatConfig
import androidx.emoji2.text.EmojiCompat
import androidx.emoji2.widget.EmojiTextView

internal object EmojiSupport {
    @Synchronized fun initialize(context: Context) {
        if (!EmojiCompat.isConfigured()) EmojiCompat.init(BundledEmojiCompatConfig(context.applicationContext))
    }
    fun text(context: Context): EmojiTextView = EmojiTextView(context)
}
