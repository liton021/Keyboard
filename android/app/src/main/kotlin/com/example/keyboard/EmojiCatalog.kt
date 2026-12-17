package com.example.keyboard

import java.util.Locale

/** Unicode sequences are opaque tokens: never strip skin tone, ZWJ or selectors. */
internal class EmojiCatalog(lines: List<String>) {
    data class Entry(val text: String, val category: String, val name: String)
    val entries = lines.filter { it.isNotBlank() && !it.startsWith("# ") }.mapNotNull {
        val fields = it.split('\t', limit = 3)
        if (fields.size == 3) Entry(fields[0], fields[1], fields[2]) else null
    }
    val categories = entries.map { it.category }.distinct()
    private val byText = entries.associateBy { it.text }
    // Longest match first handles families, subdivision flags and modified people.
    private val byFirst = entries.groupBy { it.text.codePointAt(0) }
        .mapValues { (_, list) -> list.sortedByDescending { it.text.length } }
    private val families = entries.groupBy { variantKey(it.text) }

    fun contains(text: String): Boolean = text in byText
    fun entry(text: String): Entry? = byText[text]
    fun variants(text: String): List<Entry> = families[variantKey(text)].orEmpty()
    fun base(text: String): String = variants(text).firstOrNull()?.text ?: text
    fun palette(category: String, query: String = ""): List<Entry> {
        val key = query.trim().lowercase(Locale.ROOT)
        val expanded = aliases[key] ?: key
        val terms = if (expanded == "smil") listOf("smil", "grin") else listOf(expanded)
        return entries.filter { entry ->
            (category.isEmpty() || entry.category == category) &&
                (key.isEmpty() || key == entry.text || terms.any { entry.name.contains(it, true) }) &&
                (key.isNotEmpty() || entry == families[variantKey(entry.text)]?.firstOrNull())
        }
    }

    fun matchAt(text: String, offset: Int): String? =
        if (offset !in text.indices) null else byFirst[text.codePointAt(offset)]
            ?.firstOrNull { text.startsWith(it.text, offset) }?.text

    /** Returns the longest complete catalogue sequence immediately before the cursor. */
    fun suffixLength(text: String): Int = (0 until text.length).firstNotNullOfOrNull { index ->
        matchAt(text, index)?.takeIf { index + it.length == text.length }?.length
    } ?: 0

    companion object {
        fun variantKey(text: String): String = buildString {
            text.codePoints().forEach { point ->
                if (point !in 0x1F3FB..0x1F3FF && point != 0xFE0F) appendCodePoint(point)
            }
        }
        private val aliases = mapOf(
            "হাসি" to "smil", "হাসা" to "laugh", "hasi" to "smil", "hashi" to "smil",
            "ভালোবাসা" to "heart", "ভালবাসা" to "heart", "bhalobasa" to "heart", "valobasa" to "heart",
            "কান্না" to "cry", "kanna" to "cry", "ফুল" to "flower", "ful" to "flower",
            "হাত" to "hand", "hat" to "hand", "খাবার" to "food", "khabar" to "food",
            "পতাকা" to "flag", "potaka" to "flag", "বাংলাদেশ" to "bangladesh",
            "বিড়াল" to "cat", "বিড়াল" to "cat", "biral" to "cat", "রাগ" to "angry",
            "rag" to "angry", "ধন্যবাদ" to "folded hands", "thanks" to "folded hands",
            "চাঁদ" to "moon", "chad" to "moon", "আগুন" to "fire", "agun" to "fire",
        )
    }
}
