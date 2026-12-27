package com.example.keyboard

import java.util.Locale

/** Approximate pronunciation keys for lookup only. The Avro composing text is unchanged. */
internal object BanglaPhoneticKey {
    private val romanPairs = mapOf(
        "chh" to "c", "ch" to "c", "sh" to "s", "bh" to "b", "ph" to "f", "kh" to "k",
        "gh" to "g", "jh" to "j", "th" to "t", "dh" to "d", "ng" to "n", "aa" to "a",
        "ee" to "i", "oo" to "u",
    )
    private val consonants = buildMap {
        for ((sound, letters) in mapOf('k' to "কখ", 'g' to "গঘ", 'n' to "ঙঞণন", 'c' to "চছ", 'j' to "জঝয",
            't' to "টঠতথৎ", 'd' to "ডঢদধ", 'p' to "প", 'f' to "ফ", 'b' to "বভ", 'm' to "ম",
            'r' to "রড়ঢ়", 'l' to "ল", 's' to "শষস", 'h' to "হ", 'y' to "য়")) {
            letters.forEach { put(it, sound) }
        }
    }
    private val vowels = mapOf(
        'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "i", 'উ' to "u", 'ঊ' to "u", 'ঋ' to "ri",
        'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou",
    )
    private val signs = mapOf('া' to "a", 'ি' to "i", 'ী' to "i", 'ু' to "u", 'ূ' to "u", 'ৃ' to "ri",
        'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou", '্' to "")

    fun roman(input: String): String = buildString(input.length) {
        val raw = input.lowercase(Locale.ROOT)
        var index = 0
        while (index < raw.length) {
            val size = if (raw.startsWith("chh", index)) 3 else 2
            val match = if (index + size <= raw.length) romanPairs[raw.substring(index, index + size)] else null
            if (match != null) { append(match); index += size }
            else append(when (val c = raw[index++]) { 'v', 'w' -> 'b'; 'z' -> 'j'; 'q' -> 'k'; else -> c })
        }
    }

    fun of(word: String): List<String> {
        val text = PredictionText.normalize(word).replace("ড়", "ড়").replace("ঢ়", "ঢ়").replace("য়", "য়")
        val spoken = StringBuilder(text.length + 2)
        val compact = StringBuilder(text.length + 2)
        var index = 0
        while (index < text.length) {
            val c = text[index++]
            val consonant = consonants[c]
            if (consonant != null) {
                spoken.append(consonant); compact.append(consonant)
                val next = text.getOrNull(index)
                val sign = signs[next]
                if (sign != null) { spoken.append(sign); compact.append(sign); index++ }
                else if (next != null && next in consonants) spoken.append('o')
            } else {
                val vowel = vowels[c] ?: when (c) { 'ং' -> "n"; 'ঃ' -> "h"; 'ঁ' -> ""; else -> return emptyList() }
                spoken.append(vowel); compact.append(vowel)
            }
        }
        return buildList {
            if (spoken.isNotEmpty()) {
                add(spoken.toString())
                if (spoken.toString() != compact.toString()) add(compact.toString())
                if (text.lastOrNull()?.let(consonants::containsKey) == true) add("${spoken}o")
            }
        }
    }
}
