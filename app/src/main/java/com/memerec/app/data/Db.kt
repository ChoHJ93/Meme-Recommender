package com.memerec.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.memerec.matching.SituationDictionary
import com.memerec.matching.TextNormalizer

/** Where a tag on an image came from. Lower value = more trusted, shown first. */
object TagSource {
    const val USER = 0
    const val AI = 1
    const val DICTIONARY = 2
    const val OCR = 3
    const val FILE_NAME = 4

    /** File-name tags are for search only; they never trigger a suggestion. */
    const val MAX_AUTO_MATCH = OCR
}

object ImageState {
    const val OK = 0
    const val MISSING = 1

    /** Taken off the list by the user. The row stays so a folder rescan does not bring the file back. */
    const val REMOVED = 2
}

data class ImageRow(
    val id: Long,
    val uri: String,
    val localPath: String?,
    val mime: String,
    val name: String,
    val thumb: String?,
    val ocr: String?,
    val tagStatus: Int,
    val state: Int,
    val favorite: Boolean,
    val useCount: Int,
    val lastUsed: Long,
)

data class TagLink(val tagId: Long, val name: String, val source: Int, val autoMatch: Boolean)

data class SourceRow(val id: Long, val uri: String, val name: String, val lastSync: Long)

data class KnownDoc(val imageId: Long, val size: Long, val modified: Long)

class Db(context: Context) : SQLiteOpenHelper(context.applicationContext, "memes.db", null, 5) {

    init {
        // The app and the keyboard process read at the same time; WAL lets readers work during writes.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE sources(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uri TEXT NOT NULL UNIQUE,
                name TEXT NOT NULL,
                last_sync INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL(
            """CREATE TABLE images(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source_id INTEGER REFERENCES sources(id) ON DELETE CASCADE,
                doc_id TEXT,
                uri TEXT NOT NULL,
                local_path TEXT,
                hash TEXT NOT NULL UNIQUE,
                mime TEXT NOT NULL,
                size INTEGER NOT NULL DEFAULT 0,
                modified INTEGER NOT NULL DEFAULT 0,
                name TEXT NOT NULL DEFAULT '',
                thumb TEXT,
                ocr TEXT,
                tag_status INTEGER NOT NULL DEFAULT 0,
                state INTEGER NOT NULL DEFAULT 0,
                favorite INTEGER NOT NULL DEFAULT 0,
                use_count INTEGER NOT NULL DEFAULT 0,
                last_used INTEGER NOT NULL DEFAULT 0,
                added INTEGER NOT NULL DEFAULT 0,
                phash TEXT)"""
        )
        db.execSQL("CREATE INDEX images_source_doc ON images(source_id, doc_id)")
        db.execSQL(
            """CREATE TABLE tags(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                norm TEXT NOT NULL UNIQUE,
                auto_match INTEGER NOT NULL DEFAULT 1)"""
        )
        db.execSQL(
            """CREATE TABLE image_tags(
                image_id INTEGER NOT NULL REFERENCES images(id) ON DELETE CASCADE,
                tag_id INTEGER NOT NULL REFERENCES tags(id) ON DELETE CASCADE,
                source INTEGER NOT NULL,
                hidden INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(image_id, tag_id))"""
        )
        db.execSQL("CREATE INDEX image_tags_tag ON image_tags(tag_id)")
        createQuickTags(db)
        createSettings(db)
        createKept(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createQuickTags(db)
        if (oldVersion < 3) db.execSQL("ALTER TABLE images ADD COLUMN phash TEXT")
        if (oldVersion < 4) createSettings(db)
        if (oldVersion < 5) createKept(db)
    }

    /**
     * What the keyboard keeps besides its options: recently used emoji, pinned clipboard text, shortcuts and
     * the symbol favourites. Resetting the options leaves these alone; each kind is cleared on its own.
     */
    private fun createKept(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE kept(
                kind TEXT NOT NULL,
                key TEXT NOT NULL,
                value TEXT NOT NULL DEFAULT '',
                at INTEGER NOT NULL,
                PRIMARY KEY(kind, key))"""
        )
    }

    // ---- what the keyboard keeps ----

    /** The entries of [kind] as key to value, newest first. */
    fun kept(kind: String): List<Pair<String, String>> =
        readableDatabase.rawQuery("SELECT key, value FROM kept WHERE kind=? ORDER BY at DESC, rowid DESC", arrayOf(kind)).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) }
        }

    /** Adds or renews an entry. With [limit], only the newest [limit] entries of the kind stay. */
    fun keep(kind: String, key: String, value: String = "", limit: Int = 0) {
        val db = writableDatabase
        db.execSQL(
            "INSERT OR REPLACE INTO kept(kind, key, value, at) VALUES(?,?,?,?)",
            arrayOf<Any>(kind, key, value, System.currentTimeMillis()),
        )
        if (limit > 0) {
            db.execSQL(
                "DELETE FROM kept WHERE kind=? AND key NOT IN (SELECT key FROM kept WHERE kind=? ORDER BY at DESC, rowid DESC LIMIT ?)",
                arrayOf<Any>(kind, kind, limit),
            )
        }
    }

    fun dropKept(kind: String, key: String) {
        writableDatabase.execSQL("DELETE FROM kept WHERE kind=? AND key=?", arrayOf<Any>(kind, key))
    }

    fun clearKept(kind: String) {
        writableDatabase.execSQL("DELETE FROM kept WHERE kind=?", arrayOf<Any>(kind))
    }

    /** Keyboard options. A table rather than preferences because the keyboard runs in another process. */
    private fun createSettings(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE settings(key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)")
    }

    // ---- keyboard settings ----

    fun settings(): Map<String, String> =
        readableDatabase.rawQuery("SELECT key, value FROM settings", null).use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1)) }
        }

    fun putSetting(key: String, value: String) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO settings(key, value) VALUES(?,?)", arrayOf<Any>(key, value))
    }

    fun clearSettings() {
        writableDatabase.execSQL("DELETE FROM settings")
    }

    /** The one-tap choices on the quick tagging screen. Starts as the built-in situations; the user edits it. */
    private fun createQuickTags(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE quick_tags(
                name TEXT NOT NULL,
                norm TEXT NOT NULL PRIMARY KEY,
                sort INTEGER NOT NULL)"""
        )
        SituationDictionary.groups.forEachIndexed { index, group ->
            db.execSQL(
                "INSERT OR IGNORE INTO quick_tags(name, norm, sort) VALUES(?,?,?)",
                arrayOf<Any>(group.name, TextNormalizer.surface(group.name), index)
            )
        }
    }

    // ---- sources ----

    fun addSource(uri: String, name: String): Long {
        val values = ContentValues().apply { put("uri", uri); put("name", name) }
        val id = writableDatabase.insertWithOnConflict("sources", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        if (id != -1L) return id
        return readableDatabase.rawQuery("SELECT id FROM sources WHERE uri=?", arrayOf(uri)).use {
            it.moveToFirst(); it.getLong(0)
        }
    }

    fun sources(): List<SourceRow> =
        readableDatabase.rawQuery("SELECT id, uri, name, last_sync FROM sources ORDER BY id", null).use { c ->
            val out = ArrayList<SourceRow>()
            while (c.moveToNext()) out.add(SourceRow(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
            out
        }

    fun touchSource(id: Long) {
        writableDatabase.execSQL("UPDATE sources SET last_sync=? WHERE id=?", arrayOf<Any>(System.currentTimeMillis(), id))
    }

    fun removeSource(id: Long) {
        writableDatabase.delete("sources", "id=?", arrayOf(id.toString()))
    }

    // ---- images ----

    fun imageIdByHash(hash: String): Long? =
        readableDatabase.rawQuery("SELECT id FROM images WHERE hash=?", arrayOf(hash)).use {
            if (it.moveToFirst()) it.getLong(0) else null
        }

    fun knownDocs(sourceId: Long): Map<String, KnownDoc> =
        readableDatabase.rawQuery(
            "SELECT doc_id, id, size, modified FROM images WHERE source_id=?", arrayOf(sourceId.toString())
        ).use { c ->
            val out = HashMap<String, KnownDoc>()
            while (c.moveToNext()) out[c.getString(0)] = KnownDoc(c.getLong(1), c.getLong(2), c.getLong(3))
            out
        }

    fun insertImage(
        sourceId: Long?, docId: String?, uri: String, localPath: String?, hash: String,
        mime: String, size: Long, modified: Long, name: String,
    ): Long {
        val values = ContentValues().apply {
            put("source_id", sourceId); put("doc_id", docId); put("uri", uri); put("local_path", localPath)
            put("hash", hash); put("mime", mime); put("size", size); put("modified", modified)
            put("name", name); put("added", System.currentTimeMillis())
        }
        return writableDatabase.insertOrThrow("images", null, values)
    }

    fun setThumb(id: Long, path: String) {
        writableDatabase.execSQL("UPDATE images SET thumb=? WHERE id=?", arrayOf<Any>(path, id))
    }

    /** A file seen again in its folder. Does not undo a removal by the user. */
    fun markPresent(id: Long) {
        writableDatabase.execSQL(
            "UPDATE images SET state=${ImageState.OK} WHERE id=? AND state=${ImageState.MISSING}", arrayOf<Any>(id)
        )
    }

    /** A file no longer found in its folder. */
    fun markMissing(id: Long) {
        writableDatabase.execSQL(
            "UPDATE images SET state=${ImageState.MISSING} WHERE id=? AND state=${ImageState.OK}", arrayOf<Any>(id)
        )
    }

    /**
     * Takes an image off the list. One that came from a folder is kept as a hidden row,
     * otherwise the next folder scan would add the same file again. Returns true if the row is gone.
     */
    fun removeFromList(id: Long): Boolean {
        val db = writableDatabase
        db.delete("image_tags", "image_id=?", arrayOf(id.toString()))
        db.execSQL(
            "UPDATE images SET state=${ImageState.REMOVED}, thumb=NULL WHERE id=? AND source_id IS NOT NULL",
            arrayOf<Any>(id)
        )
        return db.delete("images", "id=? AND source_id IS NULL", arrayOf(id.toString())) > 0
    }

    fun setPhash(id: Long, hash: String) {
        writableDatabase.execSQL("UPDATE images SET phash=? WHERE id=?", arrayOf<Any>(hash, id))
    }

    /** (id, thumbnail path) of listed images that have no fingerprint yet. */
    fun imagesWithoutPhash(): List<Pair<Long, String>> =
        readableDatabase.rawQuery(
            "SELECT id, thumb FROM images WHERE phash IS NULL AND thumb IS NOT NULL AND state<>${ImageState.REMOVED}",
            null
        ).use { c ->
            val out = ArrayList<Pair<Long, String>>()
            while (c.moveToNext()) out.add(c.getLong(0) to c.getString(1))
            out
        }

    /** (id, fingerprint) of every listed image, newest first. */
    fun phashes(): List<Pair<Long, String>> =
        readableDatabase.rawQuery(
            """SELECT id, phash FROM images WHERE phash IS NOT NULL AND state<>${ImageState.REMOVED}
               ORDER BY added DESC, id DESC""",
            null
        ).use { c ->
            val out = ArrayList<Pair<Long, String>>()
            while (c.moveToNext()) out.add(c.getLong(0) to c.getString(1))
            out
        }

    /** Moves what the user would lose by dropping [otherId] onto [keepId]: tags, favourite, use counts. */
    fun mergeInto(keepId: Long, otherId: Long) {
        // File-name tags describe the other file, not the picture, so they are not carried over.
        for (tag in tagsFor(otherId)) if (tag.source != TagSource.FILE_NAME) addTag(keepId, tag.name, tag.source)
        writableDatabase.execSQL(
            """UPDATE images SET
                 use_count = use_count + (SELECT use_count FROM images WHERE id=?2),
                 last_used = MAX(last_used, (SELECT last_used FROM images WHERE id=?2)),
                 favorite = MAX(favorite, (SELECT favorite FROM images WHERE id=?2))
               WHERE id=?1""",
            arrayOf<Any>(keepId, otherId)
        )
    }

    fun setFavorite(id: Long, favorite: Boolean) {
        writableDatabase.execSQL("UPDATE images SET favorite=? WHERE id=?", arrayOf<Any>(if (favorite) 1 else 0, id))
    }

    fun setOcrResult(id: Long, ocr: String, status: Int) {
        writableDatabase.execSQL("UPDATE images SET ocr=?, tag_status=? WHERE id=?", arrayOf<Any>(ocr, status, id))
    }

    fun resetTagging(id: Long) {
        writableDatabase.execSQL("UPDATE images SET tag_status=0 WHERE id=?", arrayOf<Any>(id))
    }

    fun image(id: Long): ImageRow? =
        readableDatabase.rawQuery("SELECT $IMAGE_COLS FROM images i WHERE i.id=?", arrayOf(id.toString())).use {
            if (it.moveToFirst()) it.toImage() else null
        }

    /** Library listing. [query] matches tag names, OCR text and file names. */
    fun images(query: String, untaggedOnly: Boolean): List<ImageRow> {
        val where = arrayListOf("i.state<>${ImageState.REMOVED}")
        val args = ArrayList<String>()
        val q = TextNormalizer.surface(query)
        if (q.isNotEmpty()) {
            where.add(
                """(i.id IN (SELECT it.image_id FROM image_tags it JOIN tags t ON t.id=it.tag_id
                        WHERE it.hidden=0 AND t.norm LIKE ?)
                    OR REPLACE(LOWER(IFNULL(i.ocr,'')),' ','') LIKE ?
                    OR LOWER(i.name) LIKE ?)"""
            )
            repeat(3) { args.add("%$q%") }
        }
        if (untaggedOnly) where.add("i.id NOT IN (SELECT image_id FROM image_tags WHERE hidden=0)")
        val sql = "SELECT $IMAGE_COLS FROM images i" +
            " WHERE " + where.joinToString(" AND ") +
            " ORDER BY i.added DESC, i.id DESC"
        return readableDatabase.rawQuery(sql, args.toTypedArray()).use { it.toImages() }
    }

    fun pendingTagging(limit: Int): List<ImageRow> =
        readableDatabase.rawQuery(
            "SELECT $IMAGE_COLS FROM images i WHERE i.tag_status=0 AND i.state=0 ORDER BY i.id LIMIT $limit", null
        ).use { it.toImages() }

    /** Images the user has not tagged by hand yet, newest first. Automatic tags do not count. */
    fun imagesWithoutUserTag(): List<ImageRow> =
        readableDatabase.rawQuery(
            """SELECT $IMAGE_COLS FROM images i WHERE i.state=0 AND i.id NOT IN
               (SELECT image_id FROM image_tags WHERE source=${TagSource.USER} AND hidden=0)
               ORDER BY i.added DESC, i.id DESC""",
            null
        ).use { it.toImages() }

    fun quickTags(): List<String> =
        readableDatabase.rawQuery("SELECT name FROM quick_tags ORDER BY sort", null).use { c ->
            val out = ArrayList<String>()
            while (c.moveToNext()) out.add(c.getString(0))
            out
        }

    /** Puts [name] at the front of the quick tagging choices, unless it is already among them. */
    fun addQuickTag(name: String) {
        val display = name.trim()
        val norm = TextNormalizer.surface(display)
        if (norm.isEmpty()) return
        writableDatabase.execSQL(
            """INSERT OR IGNORE INTO quick_tags(name, norm, sort)
               VALUES(?, ?, (SELECT IFNULL(MIN(sort), 0) - 1 FROM quick_tags))""",
            arrayOf<Any>(display, norm)
        )
    }

    fun removeQuickTag(name: String) {
        writableDatabase.delete("quick_tags", "norm=?", arrayOf(TextNormalizer.surface(name)))
    }

    /** Pair of (already tagged, total). */
    fun taggingCounts(): Pair<Int, Int> =
        readableDatabase.rawQuery(
            "SELECT IFNULL(SUM(CASE WHEN tag_status<>0 THEN 1 ELSE 0 END),0), COUNT(*) FROM images WHERE state=0", null
        ).use { it.moveToFirst(); it.getInt(0) to it.getInt(1) }

    fun imageCount(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM images WHERE state<>${ImageState.REMOVED}", null).use { it.moveToFirst(); it.getInt(0) }

    // ---- tags ----

    /**
     * Adds [name] to an image. A user tag always wins: it replaces an automatic tag and un-hides it.
     * An automatic tag never brings back one the user removed (hidden).
     */
    fun addTag(imageId: Long, name: String, source: Int): Boolean {
        val display = name.trim()
        val norm = TextNormalizer.surface(display)
        if (norm.isEmpty()) return false
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO tags(name, norm) VALUES(?, ?)", arrayOf<Any>(display, norm))
        val tagId = db.rawQuery("SELECT id FROM tags WHERE norm=?", arrayOf(norm)).use { it.moveToFirst(); it.getLong(0) }
        val existing = db.rawQuery(
            "SELECT source FROM image_tags WHERE image_id=? AND tag_id=?", arrayOf(imageId.toString(), tagId.toString())
        ).use { if (it.moveToFirst()) it.getInt(0) else null }
        when {
            existing == null ->
                db.execSQL("INSERT INTO image_tags(image_id, tag_id, source) VALUES(?,?,?)", arrayOf<Any>(imageId, tagId, source))
            source == TagSource.USER ->
                db.execSQL(
                    "UPDATE image_tags SET source=?, hidden=0 WHERE image_id=? AND tag_id=?",
                    arrayOf<Any>(source, imageId, tagId)
                )
            source < existing ->
                db.execSQL("UPDATE image_tags SET source=? WHERE image_id=? AND tag_id=?", arrayOf<Any>(source, imageId, tagId))
        }
        return true
    }

    /** Removes a tag from an image. It is kept as hidden so re-tagging does not bring it back. */
    fun removeTag(imageId: Long, tagId: Long) {
        writableDatabase.execSQL("UPDATE image_tags SET hidden=1 WHERE image_id=? AND tag_id=?", arrayOf<Any>(imageId, tagId))
    }

    fun setAutoMatch(tagId: Long, enabled: Boolean) {
        writableDatabase.execSQL("UPDATE tags SET auto_match=? WHERE id=?", arrayOf<Any>(if (enabled) 1 else 0, tagId))
    }

    fun tagsFor(imageId: Long): List<TagLink> =
        readableDatabase.rawQuery(
            """SELECT t.id, t.name, it.source, t.auto_match FROM image_tags it JOIN tags t ON t.id=it.tag_id
               WHERE it.image_id=? AND it.hidden=0 ORDER BY it.source, t.name""",
            arrayOf(imageId.toString())
        ).use { c ->
            val out = ArrayList<TagLink>()
            while (c.moveToNext()) out.add(TagLink(c.getLong(0), c.getString(1), c.getInt(2), c.getInt(3) == 1))
            out
        }

    /** Tags that may trigger a suggestion: enabled, and used by at least one available image. */
    fun matchableTags(): List<Pair<Long, String>> =
        readableDatabase.rawQuery(
            """SELECT DISTINCT t.id, t.name FROM tags t
               JOIN image_tags it ON it.tag_id=t.id JOIN images i ON i.id=it.image_id
               WHERE t.auto_match=1 AND it.hidden=0 AND it.source<=${TagSource.MAX_AUTO_MATCH} AND i.state=0""",
            null
        ).use { c ->
            val out = ArrayList<Pair<Long, String>>()
            while (c.moveToNext()) out.add(c.getLong(0) to c.getString(1))
            out
        }

    /** Images for one tag: most trusted tag source first, then most used, then most recent. */
    fun imagesForTag(tagId: Long, limit: Int): List<ImageRow> =
        readableDatabase.rawQuery(
            """SELECT $IMAGE_COLS FROM image_tags it JOIN images i ON i.id=it.image_id
               WHERE it.tag_id=? AND it.hidden=0 AND it.source<=${TagSource.MAX_AUTO_MATCH} AND i.state=0
               ORDER BY it.source, i.use_count DESC, i.last_used DESC, i.id DESC LIMIT $limit""",
            arrayOf(tagId.toString())
        ).use { it.toImages() }

    fun recentImages(limit: Int): List<ImageRow> =
        readableDatabase.rawQuery(
            "SELECT $IMAGE_COLS FROM images i WHERE i.state=0 AND i.last_used>0 ORDER BY i.last_used DESC LIMIT $limit", null
        ).use { it.toImages() }

    fun favoriteImages(limit: Int): List<ImageRow> =
        readableDatabase.rawQuery(
            "SELECT $IMAGE_COLS FROM images i WHERE i.state=0 AND i.favorite=1 ORDER BY i.use_count DESC, i.id DESC LIMIT $limit",
            null
        ).use { it.toImages() }

    fun newestImages(limit: Int): List<ImageRow> =
        readableDatabase.rawQuery(
            "SELECT $IMAGE_COLS FROM images i WHERE i.state=0 ORDER BY i.added DESC, i.id DESC LIMIT $limit", null
        ).use { it.toImages() }

    fun recordUse(imageId: Long, time: Long) {
        writableDatabase.execSQL(
            "UPDATE images SET use_count=use_count+1, last_used=MAX(last_used, ?) WHERE id=?", arrayOf<Any>(time, imageId)
        )
    }

    private fun Cursor.toImages(): List<ImageRow> {
        val out = ArrayList<ImageRow>(count)
        while (moveToNext()) out.add(toImage())
        return out
    }

    private fun Cursor.toImage() = ImageRow(
        id = getLong(0), uri = getString(1), localPath = getString(2), mime = getString(3), name = getString(4),
        thumb = getString(5), ocr = getString(6), tagStatus = getInt(7), state = getInt(8),
        favorite = getInt(9) == 1, useCount = getInt(10), lastUsed = getLong(11),
    )

    companion object {
        const val KEPT_EMOJI = "emoji"
        const val KEPT_CLIP = "clip"
        const val KEPT_SHORTCUT = "shortcut"
        const val KEPT_SYMBOLS = "symbols"
        private const val IMAGE_COLS =
            "i.id, i.uri, i.local_path, i.mime, i.name, i.thumb, i.ocr, i.tag_status, i.state, i.favorite, i.use_count, i.last_used"
    }
}
