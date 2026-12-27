package com.example.keyboard

/** Immutable corpus ranks. The asset stores counts, not complete sentences. */
internal class ContextModel(lines: Sequence<String> = emptySequence()) {
    data class Count(val word: String, val uses: Int)

    val words: Map<String, Int>
    private val prefix: PrefixIndex
    private val bigrams = HashMap<String, List<Count>>()
    private val trigrams = HashMap<String, List<Count>>()

    init {
        val counts = LinkedHashMap<String, Int>()
        val vocabulary = HashMap<String, String>()
        fun shared(word: String) = vocabulary.getOrPut(word) { word }
        for (line in lines) {
            if (line.isEmpty() || line[0] == '#') continue
            val parts = line.split('\t')
            if (parts.size < 3) continue
            if (parts[0] == "U") {
                parts[2].toIntOrNull()?.let { counts[shared(parts[1])] = it }
            } else {
                val entries = parts.drop(2).mapNotNull { field ->
                    val word = field.substringBefore(':')
                    field.substringAfter(':', "").toIntOrNull()?.let { Count(shared(word), it) }
                }
                if (parts[0] == "1") bigrams[shared(parts[1])] = entries
                if (parts[0] == "2") trigrams[parts[1].replace(' ', '\u001f')] = entries
            }
        }
        words = counts
        prefix = PrefixIndex(counts.keys.toList())
    }

    fun completions(key: String) = prefix.matches(key, 20).map { it.word }
    fun after(context: String, twoWords: Boolean): List<Count> = (if (twoWords) trigrams else bigrams)[context].orEmpty()
}
