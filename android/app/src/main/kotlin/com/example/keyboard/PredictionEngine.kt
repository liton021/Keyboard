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
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)
    fun wordPart(char: Char): Boolean = char.isLetter() || when (Character.getType(char)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> char == '\'' || char == '’'
    }
    fun learnable(word: String): Boolean = word.length in 1..48 && word.any(Char::isLetter) && word.all(::wordPart)
    fun tokens(text: String, emoji: EmojiCatalog? = null): List<String> {
        val result = mutableListOf<String>()
        var index = 0
        while (index < text.length) {
            val match = emoji?.matchAt(text, index)
            when {
                match != null -> { result += match; index += match.length }
                wordPart(text[index]) -> {
                    val start = index++
                    while (index < text.length && wordPart(text[index])) index++
                    result += normalize(text.substring(start, index))
                }
                text[index] in ".!?।\n\r" -> { result.clear(); index++ }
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

/** Prefix + backoff 3-gram model. Starter data is authored project data, not user history. */
internal class PredictionEngine(
    private val dictionary: SuggestionEngine,
    phrases: List<String>,
    private val emoji: EmojiCatalog,
) {
    private val starter = PersonalLexicon()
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
    }

    fun predict(language: KeyboardLanguage, prefix: String, context: List<String>, personal: PersonalLexicon?, now: Long): List<Prediction> {
        val key = PredictionText.normalize(prefix)
        if (key.length > 64 || (key.isEmpty() && context.isEmpty())) return emptyList()
        val scores = LinkedHashMap<Prediction, Double>()
        val blocked = personal?.suppressed.orEmpty()
        if (key.isNotEmpty()) dictionary.completions(language, prefix, 24).forEachIndexed { index, word ->
            if (PredictionText.normalize(word) !in blocked) scores[Prediction(word)] = 30.0 - index * 0.5
        }
        val fullContext = PredictionText.context(context)
        val lastContext = PredictionText.context(context.takeLast(1))
        fun add(entries: List<LearnedEntry>, learned: Boolean) {
            for (entry in entries) {
                if (entry.count <= 0 || entry.text in blocked) continue
                val isEmoji = entry.kind == CandidateKind.EMOJI
                if (key.isNotEmpty() && (isEmoji || !entry.text.startsWith(key) || entry.text == key)) continue
                if (!isEmoji && (language == KeyboardLanguage.BANGLA) != entry.text.any { it in '\u0980'..'\u09ff' }) continue
                val contextScore = when {
                    entry.context.isEmpty() -> if (key.isEmpty()) continue else 0.0
                    entry.context == fullContext && context.size >= 2 -> 160.0
                    entry.context == lastContext && context.isNotEmpty() -> 95.0
                    else -> continue
                }
                // Unseen names need repeated passive use or an explicit acceptance.
                if (learned && entry.context.isEmpty() && entry.count < 2 && entry.accepted == 0) continue
                val ageDays = ((now - entry.lastUsed).coerceAtLeast(0) / 86_400_000.0)
                val frequency = ln(1.0 + entry.count) * if (learned) 25 else 8
                val recency = if (learned) 20.0 / (1.0 + ageDays / 14.0) else 0.0
                val score = contextScore + frequency + recency + entry.accepted.coerceAtMost(10) * 5 + if (learned) 35 else 38
                val prediction = Prediction(if (isEmoji) entry.text else PredictionText.applyCase(entry.text, prefix), entry.kind)
                scores[prediction] = max(scores[prediction] ?: 0.0, score)
            }
        }
        add(starter.candidates(key, context), false)
        personal?.let { add(it.candidates(key, context), true) }
        val ranked = scores.entries.sortedByDescending { it.value }.map { it.key }.distinctBy { PredictionText.normalize(it.text) }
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
}
