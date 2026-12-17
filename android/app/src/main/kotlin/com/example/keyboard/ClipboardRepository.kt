package com.example.keyboard

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import java.util.UUID

internal data class ClipboardEntry(
    val id: Long, val text: String?, val file: String?, val mime: String, val pinned: Boolean,
    val copiedAt: Long, val thumbnail: Bitmap? = null,
)

/** An IME-owned history, independent of the system's single current clip. Background only. */
internal class ClipboardRepository private constructor(private val app: Context, name: String = "clipboard.db") :
    SQLiteOpenHelper(app, name, null, 2) {
    @Volatile var generation = 0L
        private set
    private val storageRoot = if (name == "clipboard.db") "clipboard"
        else "clipboard-test-${name.removeSuffix(".db")}"
    private val directory = File(app.filesDir, "$storageRoot/clips")
    private val sending = File(app.filesDir, "$storageRoot/sending")
    private val thumbnails = object : android.util.LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE clips (id INTEGER PRIMARY KEY, hash TEXT UNIQUE NOT NULL, text TEXT, file TEXT, mime TEXT NOT NULL, pinned INTEGER NOT NULL DEFAULT 0, copied_at INTEGER NOT NULL)")
        createState(db)
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, next: Int) { if (old < 2) createState(db) }
    private fun createState(db: SQLiteDatabase) { db.execSQL("CREATE TABLE IF NOT EXISTS clipboard_state (id INTEGER PRIMARY KEY, fingerprint TEXT NOT NULL)") }

    @Synchronized fun capture(clip: ClipData, retentionHours: Int, newCopyEvent: Boolean = true, allowed: () -> Boolean = { true }): Boolean {
        if (!allowed() || clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true) return false
        cleanup(retentionHours)
        val fingerprint = hash(buildString {
            for (index in 0 until minOf(clip.itemCount, 8)) {
                val item = clip.getItemAt(index)
                append(item.text?.take(MAX_TEXT)); append('\u0000'); append(item.uri); append('\u0001')
            }
        }.toByteArray())
        val seen = readableDatabase.rawQuery("SELECT fingerprint FROM clipboard_state WHERE id=1", null).use { it.moveToFirst() && it.getString(0) == fingerprint }
        if (!newCopyEvent && seen) return false
        var saved = false
        for (index in 0 until minOf(clip.itemCount, 8)) {
            if (!allowed()) break
            val item = clip.getItemAt(index)
            val clipText = item.text
            val uri = item.uri
            val mime = uri?.let { runCatching { app.contentResolver.getType(it) }.getOrNull() }
            if (uri != null && mime?.startsWith("image/") == true && uri.scheme == "content") {
                saved = saveImage(uri, mime, allowed) || saved
            } else if (clipText != null && clipText.length <= MAX_TEXT) {
                val text = clipText.toString()
                if (text.isNotBlank() && allowed()) saved = save(text, null, "text/plain", hash(text.toByteArray())) || saved
            }
        }
        if (allowed()) writableDatabase.insertWithOnConflict("clipboard_state", null, ContentValues().apply {
            put("id", 1); put("fingerprint", fingerprint)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        cleanup(retentionHours)
        return saved
    }

    private fun saveImage(uri: Uri, mime: String, allowed: () -> Boolean): Boolean {
        directory.mkdirs()
        val file = File(directory, UUID.randomUUID().toString())
        try {
            app.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMAGE || !allowed()) return false
                        output.write(buffer, 0, count)
                    }
                }
            } ?: return false
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth.toLong() * bounds.outHeight > 50_000_000L) return false
            val digest = hash(file.readBytes())
            val existing = writableDatabase.rawQuery("SELECT id FROM clips WHERE hash=?", arrayOf(digest)).use { it.moveToFirst() }
            if (existing) {
                writableDatabase.execSQL("UPDATE clips SET copied_at=? WHERE hash=?", arrayOf(System.currentTimeMillis(), digest))
                return true
            }
            if (imageBytes() > MAX_TOTAL_IMAGES || !allowed()) return false
            if (save(null, file.name, mime, digest)) {
                // Mark ownership by the database; finally removes only unreferenced work.
                return true
            }
            return false
        } catch (_: Exception) { return false }
        finally {
            val referenced = runCatching { readableDatabase.rawQuery("SELECT id FROM clips WHERE file=?", arrayOf(file.name)).use { it.moveToFirst() } }.getOrDefault(false)
            if (!referenced) file.delete()
        }
    }

    private fun save(text: String?, file: String?, mime: String, digest: String): Boolean {
        writableDatabase.execSQL("UPDATE clips SET copied_at=? WHERE hash=?", arrayOf(System.currentTimeMillis(), digest))
        return writableDatabase.insertWithOnConflict("clips", null, ContentValues().apply {
            put("hash", digest); put("text", text); put("file", file); put("mime", mime)
            put("copied_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_IGNORE) != -1L || readableDatabase.rawQuery("SELECT id FROM clips WHERE hash=?", arrayOf(digest)).use { it.moveToFirst() }
    }

    @Synchronized fun addText(text: String): Boolean = text.isNotBlank() && text.length <= MAX_TEXT && save(text, null, "text/plain", hash(text.toByteArray()))
    @Synchronized fun editText(id: Long, text: String): Boolean {
        if (text.isBlank() || text.length > MAX_TEXT) return false
        return runCatching { writableDatabase.update("clips", ContentValues().apply {
            put("text", text); put("hash", hash(text.toByteArray()))
        }, "id=? AND text IS NOT NULL", arrayOf(id.toString())) > 0 }.getOrDefault(false)
    }
    @Synchronized fun pin(ids: Set<Long>, pinned: Boolean): Boolean {
        if (pinned) {
            val current = readableDatabase.rawQuery("SELECT COUNT(*) FROM clips WHERE pinned=1", null).use { it.moveToFirst(); it.getInt(0) }
            val newPins = ids.count { id -> readableDatabase.rawQuery("SELECT pinned FROM clips WHERE id=?", arrayOf(id.toString())).use {
                it.moveToFirst() && it.getInt(0) == 0
            } }
            if (current + newPins > 100) return false
        }
        ids.forEach { writableDatabase.update("clips", ContentValues().apply { put("pinned", if (pinned) 1 else 0) }, "id=?", arrayOf(it.toString())) }
        return true
    }
    @Synchronized fun delete(ids: Set<Long>) {
        ids.forEach { id ->
            readableDatabase.rawQuery("SELECT file FROM clips WHERE id=?", arrayOf(id.toString())).use {
                if (it.moveToFirst() && !it.isNull(0)) {
                    thumbnails.remove(it.getString(0))
                    File(directory, it.getString(0)).delete()
                }
            }
            writableDatabase.delete("clips", "id=?", arrayOf(id.toString()))
        }
    }
    @Synchronized fun clear() {
        generation++
        val ids = readableDatabase.rawQuery("SELECT id FROM clips", null).use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }
        delete(ids)
    }
    @Synchronized fun list(retentionHours: Int): List<ClipboardEntry> {
        cleanup(retentionHours)
        return readableDatabase.rawQuery("SELECT id,text,file,mime,pinned,copied_at FROM clips ORDER BY pinned,copied_at DESC", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val file = if (cursor.isNull(2)) null else cursor.getString(2)
                    add(ClipboardEntry(cursor.getLong(0), if (cursor.isNull(1)) null else cursor.getString(1), file,
                        cursor.getString(3), cursor.getInt(4) != 0, cursor.getLong(5)))
                }
            }
        }
    }

    /** Decode only visible cards, with a bounded cache independent of history length. */
    @Synchronized fun thumbnail(entry: ClipboardEntry): Bitmap? {
        val filename = entry.file ?: return null
        thumbnails.get(filename)?.let { return it }
        val path = File(directory, filename).path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 320) inSampleSize *= 2
        }
        return runCatching { BitmapFactory.decodeFile(path, options) }.getOrNull()?.also { thumbnails.put(filename, it) }
    }

    /** A send owns a separate file so deleting a history card cannot break an in-flight paste. */
    @Synchronized fun prepareImage(entry: ClipboardEntry): Uri? {
        val source = entry.file?.let { File(directory, it) }?.takeIf(File::isFile) ?: return null
        sending.mkdirs()
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(entry.mime) ?: "img"
        val destination = File(sending, "${UUID.randomUUID()}.$extension")
        source.copyTo(destination)
        return FileProvider.getUriForFile(app, "${app.packageName}.clipboard", destination)
    }
    @Synchronized fun cleanup(retentionHours: Int, now: Long = System.currentTimeMillis()) {
        val expired = mutableSetOf<Long>()
        if (retentionHours > 0) readableDatabase.rawQuery("SELECT id FROM clips WHERE pinned=0 AND copied_at<?", arrayOf((now - retentionHours * 3_600_000L).toString())).use {
            while (it.moveToNext()) expired += it.getLong(0)
        }
        readableDatabase.rawQuery("SELECT id FROM clips WHERE pinned=0 ORDER BY copied_at DESC LIMIT -1 OFFSET 50", null).use {
            while (it.moveToNext()) expired += it.getLong(0)
        }
        delete(expired)
        val referenced = readableDatabase.rawQuery("SELECT file FROM clips WHERE file IS NOT NULL", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
        directory.listFiles()?.filter { it.name !in referenced && now - it.lastModified() > 3_600_000L }?.forEach { it.delete() }
        sending.listFiles()?.filter { now - it.lastModified() > 3_600_000L }?.forEach { file ->
            runCatching { app.revokeUriPermission(FileProvider.getUriForFile(app, "${app.packageName}.clipboard", file), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            file.delete()
        }
    }
    private fun imageBytes(): Long = directory.listFiles()?.sumOf { it.length() } ?: 0L
    private fun hash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        private const val MAX_TEXT = 65_536
        private const val MAX_IMAGE = 8 * 1024 * 1024
        private const val MAX_TOTAL_IMAGES = 50 * 1024 * 1024L
        @Volatile private var instance: ClipboardRepository? = null
        fun get(context: Context): ClipboardRepository = instance ?: synchronized(this) {
            instance ?: ClipboardRepository(context.applicationContext).also { instance = it }
        }
        fun isolated(context: Context, name: String): ClipboardRepository = ClipboardRepository(context.applicationContext, name)
    }
}
