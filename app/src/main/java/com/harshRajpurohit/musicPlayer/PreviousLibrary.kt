package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.LruCache

internal object PreviousLibrary {
    private const val AUTHORITY = "com.android.externalstorage.documents"
    val folderUri: Uri get() = DocumentsContract.buildDocumentUri(AUTHORITY, OLD_FOLDER_ID)

    private fun matches(uri: Uri) =
        uri.authority == AUTHORITY &&
            DocumentsContract.isTreeUri(uri) && DocumentsContract.getTreeDocumentId(uri) == OLD_FOLDER_ID

    fun connect(context: Context, uri: Uri): Boolean {
        if (!matches(uri)) return false
        return try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private data class Key(val uri: Uri, val modified: Long, val size: Long)
    private val cache = LruCache<Key, Music>(2000)

    fun tracks(context: Context): List<DownloadStorage.Entry> {
        val resolver = context.contentResolver
        val tree = resolver.persistedUriPermissions.firstOrNull { it.isReadPermission && matches(it.uri) }
            ?.uri ?: return emptyList()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, OLD_FOLDER_ID)
        val fields = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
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
                fileSize = key.size
            )
        } catch (_: Exception) {
            null
        } finally {
            try { reader.release() } catch (_: java.io.IOException) { }
        }
    }
}
