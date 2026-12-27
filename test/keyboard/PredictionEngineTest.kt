import android.text.InputType
import com.example.keyboard.*
import java.io.File

fun main(args: Array<String>) {
    require(args.size == 7)
    val catalog = EmojiCatalog(File(args[0]).readLines())
    val bangla = File(args[3]).readLines()
    val engine = PredictionEngine(SuggestionEngine(File(args[2]).readLines(), bangla),
        File(args[1]).readLines(), catalog, File(args[4]).useLines { ContextModel(it) },
        File(args[5]).useLines { ContextModel(it) }, bangla)
    val phonetic = PhoneticEngine(AvroGrammar.parse(File(args[6]).readText()))
    var passed = 0
    fun test(name: String, block: () -> Unit) { block(); passed++; println("PASS  $name") }
    val now = 2_000_000_000_000L
    fun predict(context: String, prefix: String = "", personal: PersonalLexicon? = null, language: KeyboardLanguage = KeyboardLanguage.ENGLISH) =
        engine.predict(language, prefix, PredictionText.tokens(context, catalog), personal, now)

    test("full Unicode catalogue preserves tones, families, flags and ZWJ deletion") {
        check(catalog.entries.size == 3944)
        check(catalog.categories.size == 9)
        for (emoji in listOf("👍🏽", "👨‍👩‍👧‍👦", "🇧🇩", "🐦‍🔥", "🫩")) {
            check(catalog.contains(emoji)) { "Missing $emoji" }
            check(catalog.suffixLength("hello$emoji") == emoji.length)
        }
        check(catalog.variants("👍").size == 6)
        check(catalog.palette("", "হাসি").any { it.text == "😀" })
        check(catalog.palette("", "bangladesh").single().text == "🇧🇩")
    }
    test("starter context handles partial words, next words and three scripts") {
        check(predict("", "hel").any { it.text == "hello" })
        check(predict("how are ").first().text == "you")
        val romanNext = predict("onek ").map { it.text }
        check(romanNext.first() == "din" && romanNext.all { it in setOf("din", "besi", "kichu", "bhalo", "valo") }) {
            "Unhelpful Roman Bangla continuations: $romanNext"
        }
        check(predict("tahole kal sokale ").any { it.text == "phone" })
        check(predict("ami basay ", "pou").first().text == "pouchhe")
        check(predict("আমি ভালো ", language = KeyboardLanguage.BANGLA).any { it.text == "আছি" })
        check(predict("good night ").any { it.text == "🌙" && it.kind == CandidateKind.EMOJI })
        check(predict("").isEmpty())
        check(predict("old message. ").isEmpty())
    }
    test("personal word and two-word context outrank generic suggestions") {
        val personal = PersonalLexicon()
        repeat(4) {
            personal.apply(LearningEvent(listOf("let", "us"), Prediction("stargaze"), false, now))
            personal.apply(LearningEvent(listOf("can", "you"), Prediction("stargaze"), true, now))
        }
        check(predict("can you ", personal = personal).first().text == "stargaze")
        check(predict("", "Star", personal).first().text == "Stargaze")
        check(predict("unrelated ", personal = personal).none { it.text == "stargaze" })
        check(predict("can you ", personal = null).none { it.text == "stargaze" })
    }
    test("Bangla phonetic lookup resolves unfinished or alternate Roman spellings") {
        for ((input, expected) in listOf("ban" to "বাংলা", "bhalo" to "ভালো", "shustho" to "সুস্থ", "kot" to "কত")) {
            val display = phonetic.convert(input)
            if (display == expected) continue
            val suggestions = engine.predict(KeyboardLanguage.BANGLA, display, emptyList(), null, now, input)
            check(suggestions.any { it.text == expected }) { "$input → $display: expected $expected, got $suggestions" }
        }
        val input = "bhal"
        val suggestions = engine.predict(KeyboardLanguage.BANGLA, phonetic.convert(input), listOf("আমি"), null, now, input)
        check(suggestions.any { it.text == "ভালো" }) { "Contextual Bangla completion missing: $suggestions" }
    }
    test("corpus covers context beyond the authored conversations without random words") {
        for ((before, expected, language) in listOf(
            Triple("টেবিলে এক কাপ ", "চা", KeyboardLanguage.BANGLA),
            Triple("দয়া করে দরজা ", "বন্ধ", KeyboardLanguage.BANGLA),
            Triple("we got there at the ", "time", KeyboardLanguage.ENGLISH),
        )) {
            val result = predict(before, language = language)
            check(result.any { it.text == expected }) { "'$before' → $result, expected $expected" }
        }
        check(predict("xzyvpkrr ").isEmpty())
        check(PredictionText.tokens("keep fixture123", catalog).isEmpty())
        check(PredictionText.tokens("বাড়ি\u200d গেছি", catalog) == listOf("বাড়ি", "গেছি"))
    }
    test("word-to-emoji, two-word-to-emoji and emoji-to-emoji learn exact variants") {
        val personal = PersonalLexicon()
        val event = LearningEvent(listOf("great", "news"), Prediction("👍🏽", CandidateKind.EMOJI), true, now)
        repeat(3) { personal.apply(event) }
        check(predict("great news ", personal = personal).first().text == "👍🏽")
        personal.apply(LearningEvent(listOf("👍🏽"), Prediction("🎉", CandidateKind.EMOJI), true, now))
        check(predict("👍🏽", personal = personal).first().text == "🎉")
        check(PredictionText.tokens("great news👍🏽", catalog) == listOf("news", "👍🏽"))
    }
    test("undo, forget, canonical normalization and untrusted tokens") {
        val personal = PersonalLexicon()
        val event = LearningEvent(listOf("hello"), Prediction("moonwalk"), true, now)
        personal.apply(event); personal.apply(event, -1)
        check(predict("hello ", personal = personal).none { it.text == "moonwalk" })
        personal.apply(event); personal.forget("moonwalk")
        check(predict("hello ", personal = personal).none { it.text == "moonwalk" })
        personal.apply(LearningEvent(emptyList(), Prediction("password123"), true, now))
        check(personal.values().none { it.text == "password123" })
        check(PredictionText.normalize("cafe\u0301") == "café")
        check(!EditorPolicy.fromInputType(InputType.TYPE_CLASS_TEXT, 0x1000000).personalized)
        check(!EditorPolicy.fromInputType(InputType.TYPE_CLASS_TEXT, 0x1000000).clipboard)
        check(EditorPolicy.fromInputType(InputType.TYPE_CLASS_TEXT, 0x1000000).suggestions)
        val noSuggestions = EditorPolicy.fromInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        check(noSuggestions.clipboard && !noSuggestions.suggestions)
        personal.clear()
        check(personal.values().isEmpty() && personal.suppressed.isEmpty())
    }
    test("held-out continuation prompts have useful top-three results") {
        // These prompts are independent test sentences, rather than a replay of training lines.
        val examples = listOf(
            Triple("hello everyone how are ", "you", KeyboardLanguage.ENGLISH),
            Triple("tomorrow i will ", "call", KeyboardLanguage.ENGLISH),
            Triple("could you tell me where are ", "you", KeyboardLanguage.ENGLISH),
            Triple("actually can you ", "help", KeyboardLanguage.ENGLISH),
            Triple("alright let me ", "know", KeyboardLanguage.ENGLISH),
            Triple("today thank you ", "very", KeyboardLanguage.ENGLISH),
            Triple("hmm amar mone ", "hoy", KeyboardLanguage.ENGLISH),
            Triple("achcha onek din ", "por", KeyboardLanguage.ENGLISH),
            Triple("accha tumi kemon ", "acho", KeyboardLanguage.ENGLISH),
            Triple("shono ektu pore ", "aschi", KeyboardLanguage.ENGLISH),
            Triple("আচ্ছা আমি ভালো ", "আছি", KeyboardLanguage.BANGLA),
            Triple("আজ তুমি কেমন ", "আছো", KeyboardLanguage.BANGLA),
            Triple("আচ্ছা আমার মনে ", "হয়", KeyboardLanguage.BANGLA),
            Triple("তাহলে একটু পরে ", "আসছি", KeyboardLanguage.BANGLA),
            Triple("আচ্ছা অনেক দিন ", "পর", KeyboardLanguage.BANGLA),
        )
        val hits = examples.count { (context, expected, language) -> predict(context, language = language).any { it.text == expected } }
        println("Top-3 continuation coverage: $hits/${examples.size} on targeted regression prompts")
        check(hits >= 13) { "Too few useful starter continuations: $hits/${examples.size}" }
    }
    println("\n$passed prediction/emoji suites passed.")
}
