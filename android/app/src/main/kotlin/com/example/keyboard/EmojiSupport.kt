package com.example.keyboard

import android.content.Context
import androidx.emoji2.bundled.BundledEmojiCompatConfig
import androidx.emoji2.text.EmojiCompat
import androidx.emoji2.widget.EmojiTextView

internal object EmojiSupport {
    @Synchronized fun initialize(context: Context) {
        if (!EmojiCompat.isConfigured()) EmojiCompat.init(BundledEmojiCompatConfig(context.applicationContext)
            // Emoji2 1.7 otherwise skips its bundled font on Android 35+.
            .setUseAfterUpdatableSystemFonts(true)
            .setReplaceAll(true))
    }
    fun text(context: Context): EmojiTextView = EmojiTextView(context)
}
