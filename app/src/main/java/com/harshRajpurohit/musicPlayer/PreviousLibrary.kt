package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Process
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.LruCache

// Recovered tracks store the document's millisecond timestamp in generation.
// DATE_MODIFIED alone cannot distinguish replacements in the same second.
internal fun Music.matchesPreviousDocument(
    expectedName: String, id: String, name: String, mime: String, size: Long, modified: Long
): Boolean = expectedName == name && oldMusicFile(id, name, mime) &&
    size > 0 && size == fileSize && modified > 0 && modified == generation &&
    modified / 1000 == modifiedAt

internal object PreviousLibrary {
    private const val AUTHORITY = "com.android.externalstorage.documents"
    val folderUri: Uri get() = DocumentsContract.buildDocumentUri(AUTHORITY, OLD_FOLDER_ID)
    private val treeUri: Uri get() = DocumentsContract.buildTreeDocumentUri(AUTHORITY, OLD_FOLDER_ID)

    fun matches(uri: Uri) = uri == treeUri

    fun connect(context: Context, uri: Uri): Boolean {
        if (!matches(uri)) return false
        return try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /** Reconnect only the exact tree, after the user explicitly requests deletion. */
    fun acceptWriteGrant(context: Context, uri: Uri, flags: Int): Boolean {
        if (!matches(uri) || flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0) return false
        if (flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) {
            val modes = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            try {
                context.contentResolver.takePersistableUriPermission(uri, modes)
            } catch (_: SecurityException) {
                // A provider can grant this session without offering persistent access.
            }
        }
        return hasWriteGrant(context) || hasTemporaryWrite(context, uri)
    }

    fun hasWriteGrant(context: Context): Boolean =
        context.contentResolver.persistedUriPermissions.any {
            it.isReadPermission && it.isWritePermission && matches(it.uri)
        }

    private fun hasTemporaryWrite(context: Context, uri: Uri): Boolean =
        context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED

    private data class Key(val uri: Uri, val modified: Long, val size: Long)
    private val cache = LruCache<Key, Music>(2000)
    private val fields = arrayOf(
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED
    )

    fun tracks(context: Context): List<DownloadStorage.Entry> {
        val resolver = context.contentResolver
        val tree = resolver.persistedUriPermissions.firstOrNull { it.isReadPermission && matches(it.uri) }
            ?.uri ?: return emptyList()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, OLD_FOLDER_ID)
        val result = mutableListOf<DownloadStorage.Entry>()
        try {
            resolver.query(children, fields, null, null, null)?.use { rows ->
                while (rows.moveToNext()) {
                    val id = rows.getString(0) ?: continue
                    val name = rows.getString(1) ?: continue
                    val size = rows.getLong(3)
                    if (size <= 0 || !oldMusicFile(id, name, rows.getString(2).orEmpty())) continue
                    val key = Key(DocumentsContract.buildDocumentUriUsingTree(tree, id), rows.getLong(4), size)
                    val track = cache.get(key) ?: read(context, key, name)?.also { cache.put(key, it) }
                        ?: continue
                    result.add(DownloadStorage.Entry(track, key.modified / 1000))
                }
            }
        } catch (_: RuntimeException) {
            // A removed directory or revoked grant must not hide current downloads.
            return emptyList()
        }
        return result
    }

    fun fileName(track: Music): String? {
        if (!track.id.startsWith("old:")) return null
        val name = Uri.decode(track.id.removePrefix("old:"))
        if (track.id != "old:" + Uri.encode(name) || name.isBlank() || name.startsWith('.') ||
            '/' in name || '\\' in name || '\u0000' in name) return null
        val id = "$OLD_FOLDER_ID/$name"
        val document = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
        return name.takeIf { track.path == document.toString() }
    }

    /** Delete exactly one direct child. Never trust the URI or cached metadata alone. */
    fun deleteTrack(context: Context, track: Music): Boolean {
        val name = fileName(track) ?: return false
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, "$OLD_FOLDER_ID/$name")
        val resolver = context.contentResolver
        if (!hasWriteGrant(context) && !hasTemporaryWrite(context, uri)) throw SecurityException()
        fun verified(): Boolean = resolver.query(uri, fields + Document.COLUMN_FLAGS, null, null, null)?.use { row ->
            if (row.count != 1 || !row.moveToFirst()) return@use false
            if (row.getInt(5) and Document.FLAG_SUPPORTS_DELETE == 0) throw UnsupportedOperationException()
            track.matchesPreviousDocument(
                name, row.getString(0).orEmpty(), row.getString(1).orEmpty(), row.getString(2).orEmpty(),
                row.getLong(3), row.getLong(4)
            )
        } == true

        if (!verified()) return false
        val key = Key(uri, track.generation, track.fileSize)
        val fresh = read(context, key, name) ?: return false
        if (!track.matchesDownloadForDeletion(fresh)) return false
        if (resolver.openFileDescriptor(uri, "r")?.use { it.statSize } != key.size) return false
        if (!verified() || !DocumentsContract.deleteDocument(resolver, uri)) return false
        cache.remove(key)
        return true
    }

    private fun read(context: Context, key: Key, name: String): Music? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(context, key.uri)
            val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: return null
            if (duration <= 0 || reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes")
                return null
            Music(
                id = "old:" + Uri.encode(name),
                title = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.'),
                album = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty(),
                artist = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(),
                duration = duration, path = key.uri.toString(), modifiedAt = key.modified / 1000,
                // Document providers expose millisecond precision instead of a MediaStore generation.
                fileSize = key.size, generation = key.modified
            )
        } catch (_: Exception) {
            null
        } finally {
            try { reader.release() } catch (_: java.io.IOException) { }
        }
    }
}
