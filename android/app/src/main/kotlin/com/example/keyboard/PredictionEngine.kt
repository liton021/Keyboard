package com.example.keyboard

import java.text.Normalizer
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max

internal enum class CandidateKind { WORD, EMOJI }
internal data class Prediction(val text: String, val kind: CandidateKind = CandidateKind.WORD)
internal data class LearningEvent(val context: List<String>, val prediction: Prediction, val accepted: Boolean, val time: Long)
internal data class LearnedEntry(
    val context: String, val text: String, val kind: CandidateKind,
    var count: Int = 0, var accepted: Int = 0, var lastUsed: Long = 0L,
)

/** Shared normalization/token boundaries for ranking, storage and typing context. */
internal object PredictionText {
    fun normalize(text: String): String {
        val clean = if (text.any { it in '\u0980'..'\u09ff' }) text.replace("\u200c", "").replace("\u200d", "") else text
        return Normalizer.normalize(clean.replace('’', '\''), Normalizer.Form.NFC).lowercase(Locale.ROOT)
    }
    fun wordPart(char: Char): Boolean = char.isLetter() || when (Character.getType(char)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> char == '\'' || char == '’' || char == '\u200c' || char == '\u200d'
    }
    fun learnable(word: String): Boolean = word.length in 1..48 && word.any(Char::isLetter) && word.all(::wordPart)
    fun tokens(text: String, emoji: EmojiCatalog? = null): List<String> {
        val result = mutableListOf<String>()
        var index = 0
        while (index < text.length) {
            val match = emoji?.matchAt(text, index)
            when {
                match != null -> { result += match; index += match.length }
                wordPart(text[index]) || text[index].isDigit() -> {
                    val start = index++
                    while (index < text.length && (wordPart(text[index]) || text[index].isDigit())) index++
                    val token = text.substring(start, index)
                    if (learnable(token)) result += normalize(token) else result.clear()
                }
                text[index] in ".!?।\n\r…" -> { result.clear(); index++ }
                else -> index++
            }
        }
        return result.takeLast(2)
    }
    fun context(tokens: List<String>): String = tokens.takeLast(2).joinToString("\u001f") { normalize(it) }
    fun applyCase(word: String, prefix: String): String = when {
        prefix.any(Char::isLetter) && prefix.filter(Char::isLetter).all(Char::isUpperCase) -> word.uppercase(Locale.ROOT)
        prefix.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.titlecase(Locale.ROOT) }
        else -> word
    }
}

/** Mutable only on the personal repository's serialized worker/lock. No editor text history. */
internal class PersonalLexicon(entries: List<LearnedEntry> = emptyList(), blocked: Set<String> = emptySet()) {
    private val records = entries.associateByTo(LinkedHashMap()) { key(it.context, it.text, it.kind) }
    private val contexts = mutableMapOf<String, MutableMap<String, LearnedEntry>>()
    private val words = java.util.TreeMap<String, LearnedEntry>()
    val suppressed = blocked.toMutableSet()
    init { reindex() }
    fun values(): List<LearnedEntry> = records.values.toList()
    fun candidates(prefix: String, context: List<String>): List<LearnedEntry> = buildList {
        if (prefix.isNotEmpty()) addAll(words.subMap(prefix, true, prefix + '\uffff', true).values)
        listOf(context.takeLast(1), context.takeLast(2)).filter { it.isNotEmpty() }.distinct().forEach {
            addAll(contexts[PredictionText.context(it)]?.values.orEmpty())
        }
    }.distinct()
    private fun reindex() {
        contexts.clear(); words.clear()
        records.values.forEach(::index)
    }
    private fun index(entry: LearnedEntry) {
        contexts.getOrPut(entry.context) { LinkedHashMap() }[entry.text] = entry
        if (entry.context.isEmpty()) words[entry.text] = entry
    }

    fun apply(event: LearningEvent, delta: Int = 1): List<LearnedEntry> {
        val token = PredictionText.normalize(event.prediction.text)
        if (token in suppressed || (event.prediction.kind == CandidateKind.WORD && !PredictionText.learnable(token))) return emptyList()
        val contexts = listOf(emptyList(), event.context.takeLast(1), event.context.takeLast(2)).distinct()
        return contexts.map { context ->
            val ctx = PredictionText.context(context)
            records.getOrPut(key(ctx, token, event.prediction.kind)) {
                LearnedEntry(ctx, token, event.prediction.kind).also(::index)
            }.apply {
                count = max(0, count + delta)
                accepted = max(0, accepted + if (event.accepted) delta else 0)
                if (delta > 0) lastUsed = event.time
            }
        }
    }

    fun forget(text: String) {
        val token = PredictionText.normalize(text)
        suppressed += token
        records.entries.removeAll { (_, entry) -> entry.text == token || token in entry.context.split('\u001f') }
        reindex()
    }
    fun clear() { records.clear(); suppressed.clear(); reindex() }
    fun prune(): List<LearnedEntry> {
        val removed = records.values.sortedByDescending { it.lastUsed }.drop(70_000)
        removed.forEach { records.remove(key(it.context, it.text, it.kind)) }
        if (removed.isNotEmpty()) reindex()
        return removed
    }
    private fun key(context: String, text: String, kind: CandidateKind): String = "$context\t${kind.name}\t$text"
}

/** Word-frequency and context backoff with a conversational and personal prior. */
internal class PredictionEngine(
    private val dictionary: SuggestionEngine,
    phrases: List<String>,
    private val emoji: EmojiCatalog,
    private val english: ContextModel = ContextModel(),
    private val bangla: ContextModel = ContextModel(),
    banglaVocabulary: List<String> = emptyList(),
) {
    private val starter = PersonalLexicon()
    private val phonetic: PrefixIndex
    init {
        for (line in phrases.filter { it.isNotBlank() && !it.startsWith("#") }) {
            val context = mutableListOf<String>()
            for (token in line.split(' ').filter(String::isNotBlank)) {
                val kind = if (emoji.contains(token)) CandidateKind.EMOJI else CandidateKind.WORD
                starter.apply(LearningEvent(context.toList(), Prediction(token, kind), false, 0))
                context += token
                if (context.size > 2) context.removeAt(0)
            }
        }
        val words = bangla.words.keys + starter.values().asSequence().filter { it.context.isEmpty() && it.text.any { c -> c in '\u0980'..'\u09ff' } }
            .map { it.text }.toList() + banglaVocabulary.take(4000).map(PredictionText::normalize)
        phonetic = PrefixIndex(words.distinct(), BanglaPhoneticKey::of)
    }

    fun predict(language: KeyboardLanguage, prefix: String, context: List<String>, personal: PersonalLexicon?, now: Long,
        rawPrefix: String = ""): List<Prediction> {
        val key = PredictionText.normalize(prefix)
        if (key.length > 64 || (key.isEmpty() && context.isEmpty())) return emptyList()
        val scores = LinkedHashMap<String, Ranked>()
        val blocked = personal?.suppressed.orEmpty()
        val isBangla = language == KeyboardLanguage.BANGLA
        val corpus = if (isBangla) bangla else english
        val sound = if (isBangla && rawPrefix.length >= 2) BanglaPhoneticKey.roman(rawPrefix) else ""
        val matches = HashMap<String, Double>()
        fun match(word: String): Double = matches.getOrPut(word) {
            when {
                key.isEmpty() -> 0.0
                word == key -> Double.NEGATIVE_INFINITY
                word.startsWith(key) -> 0.0
                sound.isNotEmpty() -> {
                    val keys = BanglaPhoneticKey.of(word)
                    when {
                        sound in keys -> -2.0
                        keys.any { it.startsWith(sound) } -> -5.0
                        else -> Double.NEGATIVE_INFINITY
                    }
                }
                else -> Double.NEGATIVE_INFINITY
            }
        }
        fun put(text: String, kind: CandidateKind, score: Double, layer: Layer) {
            val word = PredictionText.normalize(text)
            if (word in blocked || (kind == CandidateKind.WORD && isBangla != word.any { it in '\u0980'..'\u09ff' })) return
            val adjusted = score + if (kind == CandidateKind.WORD) match(word) else if (key.isEmpty()) 0.0 else return
            if (!adjusted.isFinite()) return
            val ranked = scores.getOrPut(word) {
                Ranked(Prediction(if (isBangla || kind == CandidateKind.EMOJI) text else PredictionText.applyCase(text, prefix), kind))
            }
            ranked.add(layer, adjusted)
        }
        val fullContext = PredictionText.context(context)
        val lastContext = PredictionText.context(context.takeLast(1))
        fun frequency(word: String) = 32.0 + 4.0 * ln(1.0 + (corpus.words[word] ?: 0))
        if (key.isNotEmpty()) {
            dictionary.completions(language, key, 12).forEachIndexed { index, word -> put(word, CandidateKind.WORD, 33.0 - index, Layer.DICTIONARY) }
            for (word in corpus.completions(key)) put(word, CandidateKind.WORD, frequency(word), Layer.CORPUS)
            for (candidate in phonetic.matches(sound, 24, includeExact = true)) {
                val word = candidate.word
                // An unfinished Avro syllable can look quite different from the
                // intended spelling. Prefer near sounds over longer names/inflections.
                val completionCost = (candidate.key.length - sound.length).coerceIn(0, 10) * 2.5
                val soundBonus = if (candidate.key == sound) 18.0 else 6.0
                put(word, CandidateKind.WORD, frequency(word) + soundBonus - completionCost, Layer.CORPUS)
            }
        }
        fun addCorpus(entries: List<ContextModel.Count>, base: Double) {
            for ((word, uses) in entries) put(word, CandidateKind.WORD, base + 7 * ln(1.0 + uses), Layer.CORPUS)
        }
        if (context.isNotEmpty()) addCorpus(corpus.after(lastContext, false), 67.0)
        if (context.size >= 2) addCorpus(corpus.after(fullContext, true), 109.0)
        fun add(entries: List<LearnedEntry>, learned: Boolean) {
            for (entry in entries) {
                if (entry.count <= 0) continue
                val contextScore = when {
                    entry.context.isEmpty() -> if (key.isEmpty()) continue else if (learned) 62.0 else 39.0
                    entry.context == fullContext && context.size >= 2 -> if (learned) 174.0 else 133.0
                    entry.context == lastContext && context.isNotEmpty() -> if (learned) 122.0 else 88.0
                    else -> continue
                }
                // Unseen names need repeated passive use or an explicit acceptance.
                if (learned && entry.context.isEmpty() && entry.count < 2 && entry.accepted == 0) continue
                val ageDays = ((now - entry.lastUsed).coerceAtLeast(0) / 86_400_000.0)
                val usage = ln(1.0 + entry.count) * (if (learned) 13 else 5)
                val recency = if (learned) 14.0 / (1.0 + ageDays / 14.0) else 0.0
                val score = contextScore + usage + recency + entry.accepted.coerceAtMost(8) * 4
                put(entry.text, entry.kind, score, if (learned) Layer.PERSONAL else Layer.CONVERSATION)
            }
        }
        add(starter.candidates(key, context), false)
        personal?.let { add(it.candidates(key, context), true) }
        val ranked = scores.values.sortedByDescending(Ranked::score).map { it.prediction }
        // A normal text context keeps useful word choices beside an emoji.
        val result = mutableListOf<Prediction>()
        for (candidate in ranked) {
            if (candidate.kind == CandidateKind.EMOJI && result.any { it.kind == CandidateKind.EMOJI } &&
                context.lastOrNull()?.let(emoji::contains) != true && ranked.any { it.kind == CandidateKind.WORD }) continue
            result += candidate
            if (result.size == if (prefix.isEmpty()) 3 else 2) break
        }
        return result
    }

    private enum class Layer { DICTIONARY, CORPUS, CONVERSATION, PERSONAL }
    private class Ranked(val prediction: Prediction) {
        private val signals = DoubleArray(Layer.entries.size)
        fun add(layer: Layer, score: Double) { signals[layer.ordinal] = max(signals[layer.ordinal], score) }
        fun score(): Double = signals.max() +
            (if (signals[Layer.CORPUS.ordinal] > 0 && signals[Layer.CONVERSATION.ordinal] > 0) 9.0 else 0.0)
    }
}
