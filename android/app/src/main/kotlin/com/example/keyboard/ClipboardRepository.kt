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
import android.os.Build
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class ClipboardEntry(
    val id: Long, val text: String?, val file: String?, val mime: String, val pinned: Boolean,
    val copiedAt: Long,
)

/** An IME-owned history, independent of the system's single current clip. Background only. */
internal class ClipboardRepository private constructor(private val app: Context, name: String = "clipboard.db") :
    SQLiteOpenHelper(app, name, null, 3) {
    @Volatile var generation = 0L
        private set
    private val storageRoot = if (name == "clipboard.db") "clipboard"
        else "clipboard-test-${name.removeSuffix(".db")}"
    private val directory = File(app.filesDir, "$storageRoot/clips")
    private val staging = File(app.cacheDir, "$storageRoot/incoming")
    private val sending = File(app.filesDir, "$storageRoot/sending")
    private val changes = MutableStateFlow(0L)
    val updates = changes.asStateFlow()
    private var lastFileCleanup = 0L
    private val thumbnails = object : android.util.LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE clips (id INTEGER PRIMARY KEY, hash TEXT UNIQUE NOT NULL, text TEXT, file TEXT, mime TEXT NOT NULL, pinned INTEGER NOT NULL DEFAULT 0, copied_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE clipboard_state (id INTEGER PRIMARY KEY, fingerprint TEXT NOT NULL, copied_at INTEGER NOT NULL DEFAULT 0)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, next: Int) {
        if (old < 2) db.execSQL("CREATE TABLE IF NOT EXISTS clipboard_state (id INTEGER PRIMARY KEY, fingerprint TEXT NOT NULL)")
        if (old < 3) db.execSQL("ALTER TABLE clipboard_state ADD COLUMN copied_at INTEGER NOT NULL DEFAULT 0")
    }

    fun capture(clip: ClipData, retentionHours: Int, newCopyEvent: Boolean = true,
        observedAt: Long = System.currentTimeMillis(), queueImage: ((() -> Unit) -> Unit)? = null,
        allowed: () -> Boolean = { true }): Boolean {
        if (!allowed() || clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true) return false
        val timestamp = if (Build.VERSION.SDK_INT >= 26) clip.description.timestamp.coerceAtLeast(0) else 0L
        val copiedAt = timestamp.takeIf { it > 0 } ?: observedAt
        val items = (0 until minOf(clip.itemCount, 8)).map(clip::getItemAt)
        val fingerprint = hash(buildString {
            for (item in items) {
                append(item.text?.take(MAX_TEXT)); append('\u0000'); append(item.uri); append('\u0001')
            }
        }.toByteArray())
        val images = mutableListOf<Uri>()
        var saved = false
        synchronized(this) {
            if (!allowed()) return false
            val db = writableDatabase
            val seen = db.rawQuery("SELECT fingerprint,copied_at FROM clipboard_state WHERE id=1", null).use {
                // Android can report the same clip again after classifying its text. A real
                // repeat copy has a new timestamp, even if its text/URI did not change.
                it.moveToFirst() && it.getString(0) == fingerprint && when {
                    timestamp > 0 && it.getLong(1) > 0 -> timestamp == it.getLong(1)
                    else -> !newCopyEvent
                }
            }
            if (seen) return false
            db.beginTransaction()
            try {
                for (item in items) {
                    val uri = item.uri
                    if (uri?.scheme == "content" && (item.text == null || clip.description.hasMimeType("image/*"))) {
                        images += uri
                        if (clip.description.hasMimeType("image/*")) continue
                    }
                    val text = item.text?.toString() ?: uri?.takeIf { it.scheme in listOf("http", "https", "mailto", "tel") }?.toString()
                    if (text != null && text.isNotBlank() && text.length <= MAX_TEXT) {
                        saved = save(text, null, "text/plain", hash(text.toByteArray()), copiedAt) || saved
                    }
                }
                db.insertWithOnConflict("clipboard_state", null, ContentValues().apply {
                    put("id", 1); put("fingerprint", fingerprint); put("copied_at", timestamp)
                }, SQLiteDatabase.CONFLICT_REPLACE)
                if (!allowed()) return false
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            if (saved) { trimRecent(retentionHours); changed() }
        }
        for (uri in images) {
            if (queueImage == null) saved = saveImage(uri, copiedAt, retentionHours, allowed) || saved
            else queueImage { saveImage(uri, copiedAt, retentionHours, allowed) }
        }
        return saved
    }

    private fun saveImage(uri: Uri, copiedAt: Long, retentionHours: Int, allowed: () -> Boolean): Boolean {
        if (!allowed()) return false
        val mime = runCatching { app.contentResolver.getType(uri) }.getOrNull()?.takeIf { it.startsWith("image/") } ?: return false
        staging.mkdirs()
        val temp = File(staging, UUID.randomUUID().toString())
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            app.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMAGE || !allowed()) return false
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            } ?: return false
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth.toLong() * bounds.outHeight > 50_000_000L) return false
            val key = digest.digest().toHex()
            return synchronized(this) {
                if (!allowed()) return false
                trimRecent(retentionHours)
                cleanupFiles(System.currentTimeMillis())
                if (touch(key, copiedAt)) { changed(); return true }
                if (imageBytes() + temp.length() > MAX_TOTAL_IMAGES) return false
                directory.mkdirs()
                val file = File(directory, temp.name)
                if (!temp.renameTo(file)) return false
                var kept = false
                try {
                    kept = save(null, file.name, mime, key, copiedAt)
                    if (kept) { trimRecent(retentionHours); changed() }
                    kept
                } finally { if (!kept) file.delete() }
            }
        } catch (_: Exception) { return false }
        finally { temp.delete() }
    }

    private fun touch(digest: String, copiedAt: Long): Boolean = writableDatabase.compileStatement(
        "UPDATE clips SET copied_at=MAX(copied_at,?) WHERE hash=?").use {
        it.bindLong(1, copiedAt); it.bindString(2, digest); it.executeUpdateDelete() > 0
    }

    private fun save(text: String?, file: String?, mime: String, digest: String, copiedAt: Long): Boolean {
        if (touch(digest, copiedAt)) return true
        return writableDatabase.insertWithOnConflict("clips", null, ContentValues().apply {
            put("hash", digest); put("text", text); put("file", file); put("mime", mime)
            put("copied_at", copiedAt)
        }, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    @Synchronized fun addText(text: String): Boolean =
        (text.isNotBlank() && text.length <= MAX_TEXT && save(text, null, "text/plain", hash(text.toByteArray()), System.currentTimeMillis()))
            .also { if (it) changed() }
    @Synchronized fun editText(id: Long, text: String): Boolean {
        if (text.isBlank() || text.length > MAX_TEXT) return false
        return runCatching { writableDatabase.update("clips", ContentValues().apply {
            put("text", text); put("hash", hash(text.toByteArray()))
        }, "id=? AND text IS NOT NULL", arrayOf(id.toString())) > 0 }.getOrDefault(false).also { if (it) changed() }
    }
    @Synchronized fun pin(ids: Set<Long>, pinned: Boolean): Boolean {
        if (ids.isEmpty()) return false
        if (pinned) {
            val current = readableDatabase.rawQuery("SELECT COUNT(*) FROM clips WHERE pinned=1", null).use { it.moveToFirst(); it.getInt(0) }
            val newPins = ids.count { id -> readableDatabase.rawQuery("SELECT pinned FROM clips WHERE id=?", arrayOf(id.toString())).use {
                it.moveToFirst() && it.getInt(0) == 0
            } }
            if (current + newPins > 100) return false
        }
        val placeholders = ids.joinToString(",") { "?" }
        val updated = writableDatabase.update("clips", ContentValues().apply { put("pinned", if (pinned) 1 else 0) },
            "id IN ($placeholders)", ids.map(Long::toString).toTypedArray()) > 0
        if (updated) changed()
        return updated
    }
    @Synchronized fun delete(ids: Set<Long>) {
        if (ids.isEmpty()) return
        remove(ids)
        changed()
    }
    private fun remove(ids: Set<Long>) {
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
        return readableDatabase.rawQuery("SELECT id,text,file,mime,pinned,copied_at FROM clips ORDER BY pinned,copied_at DESC,id DESC", null).use { cursor ->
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
    fun thumbnail(entry: ClipboardEntry): Bitmap? {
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
        trimRecent(retentionHours, now)
        cleanupFiles(now)
    }

    private fun trimRecent(retentionHours: Int, now: Long = System.currentTimeMillis()) {
        val expired = mutableSetOf<Long>()
        val cutoff = if (retentionHours > 0) now - retentionHours * 3_600_000L else Long.MIN_VALUE
        readableDatabase.rawQuery("SELECT id,copied_at FROM clips WHERE pinned=0 ORDER BY copied_at DESC,id DESC LIMIT -1 OFFSET $MIN_RECENT", null).use {
            var position = MIN_RECENT
            while (it.moveToNext()) {
                if (position++ >= MAX_RECENT || it.getLong(1) < cutoff) expired += it.getLong(0)
            }
        }
        remove(expired)
    }

    private fun cleanupFiles(now: Long) {
        if (now >= lastFileCleanup && now - lastFileCleanup < 60_000L) return
        lastFileCleanup = now
        val referenced = readableDatabase.rawQuery("SELECT file FROM clips WHERE file IS NOT NULL", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
        directory.listFiles()?.filter { it.name !in referenced && now - it.lastModified() > 3_600_000L }?.forEach { it.delete() }
        staging.listFiles()?.filter { now - it.lastModified() > 3_600_000L }?.forEach { it.delete() }
        sending.listFiles()?.filter { now - it.lastModified() > 3_600_000L }?.forEach { file ->
            runCatching { app.revokeUriPermission(FileProvider.getUriForFile(app, "${app.packageName}.clipboard", file), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            file.delete()
        }
    }
    private fun changed() { changes.value++ }
    private fun imageBytes(): Long = directory.listFiles()?.sumOf { it.length() } ?: 0L
    private fun hash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
    private fun ByteArray.toHex(): String = buildString(size * 2) {
        for (byte in this@toHex) {
            append(HEX[byte.toInt() ushr 4 and 15]); append(HEX[byte.toInt() and 15])
        }
    }

    companion object {
        private const val MAX_TEXT = 65_536
        private const val MIN_RECENT = 7
        private const val HEX = "0123456789abcdef"
        private const val MAX_RECENT = 50
        private const val MAX_IMAGE = 8 * 1024 * 1024
        private const val MAX_TOTAL_IMAGES = 50 * 1024 * 1024L
        @Volatile private var instance: ClipboardRepository? = null
        fun get(context: Context): ClipboardRepository = instance ?: synchronized(this) {
            instance ?: ClipboardRepository(context.applicationContext).also { instance = it }
        }
        fun isolated(context: Context, name: String): ClipboardRepository = ClipboardRepository(context.applicationContext, name)
    }
}
