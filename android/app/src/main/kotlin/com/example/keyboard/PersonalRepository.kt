package com.example.keyboard

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** All methods that touch storage are called on a background executor/Dispatchers.IO. */
internal class PersonalRepository private constructor(context: Context, name: String = "personal_typing.db") :
    SQLiteOpenHelper(context.applicationContext, name, null, 1) {
    private var loaded: PersonalLexicon? = null
    private var writes = 0
    @Volatile var generation = 0L
        private set
    @Volatile var recentGeneration = 0L
        private set
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE ngrams (context TEXT NOT NULL, token TEXT NOT NULL, kind TEXT NOT NULL, uses INTEGER NOT NULL, accepted INTEGER NOT NULL, used_at INTEGER NOT NULL, PRIMARY KEY(context,token,kind))")
        db.execSQL("CREATE TABLE blocked (token TEXT PRIMARY KEY NOT NULL)")
        db.execSQL("CREATE TABLE recent_emoji (token TEXT PRIMARY KEY NOT NULL, uses INTEGER NOT NULL, used_at INTEGER NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, next: Int) = Unit

    private fun lexicon(): PersonalLexicon = loaded ?: run {
        val entries = mutableListOf<LearnedEntry>()
        readableDatabase.rawQuery("SELECT context,token,kind,uses,accepted,used_at FROM ngrams", null).use { cursor ->
            while (cursor.moveToNext()) entries += LearnedEntry(cursor.getString(0), cursor.getString(1),
                CandidateKind.valueOf(cursor.getString(2)), cursor.getInt(3), cursor.getInt(4), cursor.getLong(5))
        }
        val blocked = mutableSetOf<String>()
        readableDatabase.rawQuery("SELECT token FROM blocked", null).use { while (it.moveToNext()) blocked += it.getString(0) }
        PersonalLexicon(entries, blocked).also { loaded = it }
    }

    @Synchronized fun predict(engine: PredictionEngine, language: KeyboardLanguage, prefix: String,
        context: List<String>, personalized: Boolean, rawPrefix: String = ""): List<Prediction> =
        engine.predict(language, prefix, context, if (personalized) lexicon() else null, System.currentTimeMillis(), rawPrefix)

    @Synchronized fun learn(event: LearningEvent, delta: Int = 1, expectedGeneration: Long = generation) {
        if (expectedGeneration != generation) return
        val changes = lexicon().apply(event, delta)
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (entry in changes) db.insertWithOnConflict("ngrams", null, ContentValues().apply {
                put("context", entry.context); put("token", entry.text); put("kind", entry.kind.name)
                put("uses", entry.count); put("accepted", entry.accepted); put("used_at", entry.lastUsed)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            val removed = if (++writes % 128 == 0) lexicon().prune() else emptyList()
            removed.forEach { db.delete("ngrams", "context=? AND token=? AND kind=?", arrayOf(it.context, it.text, it.kind.name)) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized fun rememberEmoji(text: String, expectedGeneration: Long = recentGeneration) {
        if (expectedGeneration != recentGeneration) return
        writableDatabase.execSQL("INSERT OR REPLACE INTO recent_emoji(token,uses,used_at) VALUES (?,COALESCE((SELECT uses FROM recent_emoji WHERE token=?),0)+1,?)",
            arrayOf(text, text, System.currentTimeMillis()))
        writableDatabase.execSQL("DELETE FROM recent_emoji WHERE token NOT IN (SELECT token FROM recent_emoji ORDER BY used_at DESC LIMIT 90)")
    }
    @Synchronized fun recentEmoji(): List<String> = mutableListOf<String>().also { result ->
        readableDatabase.rawQuery("SELECT token FROM recent_emoji ORDER BY used_at DESC", null).use {
            while (it.moveToNext()) result += it.getString(0)
        }
    }
    @Synchronized fun preferredVariant(base: String): String? = recentEmoji().firstOrNull { EmojiCatalog.variantKey(it) == EmojiCatalog.variantKey(base) }
    @Synchronized fun forget(text: String) {
        lexicon().forget(text)
        writableDatabase.beginTransaction()
        try {
            writableDatabase.delete("ngrams", null, null)
            lexicon().values().forEach { entry -> writableDatabase.insert("ngrams", null, ContentValues().apply {
                put("context", entry.context); put("token", entry.text); put("kind", entry.kind.name)
                put("uses", entry.count); put("accepted", entry.accepted); put("used_at", entry.lastUsed)
            }) }
            writableDatabase.insertWithOnConflict("blocked", null, ContentValues().apply { put("token", PredictionText.normalize(text)) }, SQLiteDatabase.CONFLICT_IGNORE)
            writableDatabase.setTransactionSuccessful()
        } finally { writableDatabase.endTransaction() }
    }
    @Synchronized fun clearLearning() {
        generation++
        writableDatabase.delete("ngrams", null, null)
        writableDatabase.delete("blocked", null, null)
        loaded = PersonalLexicon()
    }
    @Synchronized fun clearRecents() { recentGeneration++; writableDatabase.delete("recent_emoji", null, null) }

    companion object {
        @Volatile private var instance: PersonalRepository? = null
        fun get(context: Context): PersonalRepository = instance ?: synchronized(this) {
            instance ?: PersonalRepository(context).also { instance = it }
        }
        fun isolated(context: Context, name: String): PersonalRepository = PersonalRepository(context, name)
    }
}
