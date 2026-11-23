package com.memerec.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.util.UUID

data class ImportResult(val added: Int, val duplicates: Int, val failed: Int)

class Importer(private val context: Context, private val db: Db) {

    private val resolver = context.contentResolver

    /**
     * Photos chosen with the system photo picker. The picker's access ends when the device restarts,
     * so each photo is copied into the app right away and the copy becomes the original.
     */
    fun importPicked(uris: List<Uri>): ImportResult {
        var added = 0; var duplicates = 0; var failed = 0
        for (uri in uris) {
            try {
                val mime = resolver.getType(uri)?.takeIf { it in ImageFiles.supportedMimes } ?: run { failed++; null } ?: continue
                val file = File(ImageFiles.imagesDir(context), "${UUID.randomUUID()}.${ImageFiles.extensionFor(mime)}")
                val hash = resolver.openInputStream(uri)!!.use { ImageFiles.copyAndHash(it, file) }
                if (db.imageIdByHash(hash) != null) {
                    file.delete(); duplicates++; continue
                }
                val id = db.insertImage(
                    sourceId = null, docId = null, uri = Uri.fromFile(file).toString(), localPath = file.absolutePath,
                    hash = hash, mime = mime, size = file.length(), modified = System.currentTimeMillis(),
                    name = displayName(uri) ?: file.name,
                )
                makeThumb(id)
                added++
            } catch (e: Exception) {
                Log.w(TAG, "import failed", e)
                failed++
            }
        }
        return ImportResult(added, duplicates, failed)
    }

    /** Registers a folder the user picked. Originals stay where they are; only that folder is read. */
    fun addFolder(treeUri: Uri): Long {
        resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val rootDoc = DocumentsContract.getTreeDocumentId(treeUri)
        val name = rootDoc.substringAfterLast(':').substringAfterLast('/').ifEmpty { rootDoc }
        return db.addSource(treeUri.toString(), name)
    }

    fun hasAccess(source: SourceRow): Boolean =
        resolver.persistedUriPermissions.any { it.uri.toString() == source.uri && it.isReadPermission }

    /** Adds new files, skips unchanged ones, and marks files that disappeared. */
    fun scanFolder(source: SourceRow, onProgress: (Int) -> Unit = {}): ImportResult {
        val treeUri = Uri.parse(source.uri)
        val known = db.knownDocs(source.id)
        val seen = HashSet<String>()
        var added = 0; var duplicates = 0; var failed = 0
        val pending = ArrayDeque<String>()
        pending.add(DocumentsContract.getTreeDocumentId(treeUri))
        var visited = 0
        while (pending.isNotEmpty()) {
            val parent = pending.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parent)
            // One query per folder with just the columns we need; listing file by file is far slower.
            resolver.query(children, PROJECTION, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val docId = c.getString(0)
                    val name = c.getString(1) ?: ""
                    val mime = c.getString(2) ?: ""
                    val size = c.getLong(3)
                    val modified = c.getLong(4)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        pending.add(docId); continue
                    }
                    if (mime !in ImageFiles.supportedMimes) continue
                    seen.add(docId)
                    onProgress(++visited)
                    val old = known[docId]
                    if (old != null && old.size == size && old.modified == modified) {
                        db.setState(old.imageId, ImageState.OK)
                        continue
                    }
                    try {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val hash = resolver.openInputStream(docUri)!!.use { ImageFiles.copyAndHash(it, null) }
                        if (db.imageIdByHash(hash) != null) {
                            duplicates++; continue
                        }
                        val id = db.insertImage(
                            sourceId = source.id, docId = docId, uri = docUri.toString(), localPath = null,
                            hash = hash, mime = mime, size = size, modified = modified, name = name,
                        )
                        makeThumb(id)
                        added++
                    } catch (e: Exception) {
                        Log.w(TAG, "scan failed for one file", e)
                        failed++
                    }
                }
            }
        }
        for ((docId, doc) in known) if (docId !in seen) db.setState(doc.imageId, ImageState.MISSING)
        db.touchSource(source.id)
        return ImportResult(added, duplicates, failed)
    }

    fun removeFolder(source: SourceRow) {
        runCatching {
            resolver.releasePersistableUriPermission(Uri.parse(source.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        db.removeSource(source.id)
    }

    fun deleteImage(image: ImageRow) {
        image.localPath?.let { File(it).delete() }
        image.thumb?.let { File(it).delete() }
        db.deleteImage(image.id)
    }

    private fun makeThumb(id: Long) {
        val row = db.image(id) ?: return
        db.setThumb(id, ImageFiles.writeThumb(context, row))
    }

    private fun displayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    companion object {
        private const val TAG = "Importer"
        private val PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
    }
}
