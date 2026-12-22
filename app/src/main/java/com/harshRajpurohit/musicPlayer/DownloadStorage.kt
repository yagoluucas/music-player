package com.harshRajpurohit.musicPlayer

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException

/** The library and duplicate detection share the same ownership checks. */
internal class DownloadStorage(private val context: Context) {
    private val resolver = context.contentResolver
    private val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    } else Media.EXTERNAL_CONTENT_URI

    private val fields = arrayOf(
        Media._ID, Media.TITLE, Media.ALBUM, Media.ARTIST, Media.DURATION,
        Media.DATE_MODIFIED, Media.SIZE, Media.DATE_ADDED
    )

    fun existingIds(): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // The scanner may still be indexing the last completed legacy download.
            return LegacyDownloads(context).files().values.mapTo(mutableSetOf()) { it.videoId }
        }
        val ids = mutableSetOf<String>()
        queryScoped { _, name -> ids.add(name.videoId) }
        return ids
    }

    data class Entry(val music: Music, val size: Long, val dateAdded: Long)

    fun tracks(order: Int): ArrayList<Music> {
        val entries = mutableListOf<Entry>()
        fun add(row: Cursor, name: DownloadName) {
            val id = row.getLong(0)
            val music = Music(
                id = id.toString(),
                title = name.displayTitle(row.getString(1)),
                album = row.getString(2).orEmpty(),
                artist = row.getString(3).orEmpty(),
                duration = row.getLong(4),
                path = ContentUris.withAppendedId(collection, id).toString(),
                modifiedAt = row.getLong(5)
            )
            entries.add(Entry(music, row.getLong(6), row.getLong(7)))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) queryScoped(::add)
        else queryLegacy(::add)
        entries.addAll(PreviousLibrary.tracks(context))

        val sort = when (order) {
            1 -> compareBy<Entry> { it.music.title.lowercase() }
            2 -> compareByDescending<Entry> { it.size }
            3 -> compareBy<Entry> { it.music.displayArtist.lowercase() }
            else -> compareByDescending<Entry> { it.dateAdded }
        }
        entries.sortWith(sort.thenByDescending { it.music.id.toLongOrNull() }.thenBy { it.music.id })
        return entries.mapTo(arrayListOf()) { it.music }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryScoped(consume: (Cursor, DownloadName) -> Unit) {
        val columns = fields + arrayOf(Media.DISPLAY_NAME, Media.RELATIVE_PATH, Media.OWNER_PACKAGE_NAME)
        val selection = "${Media.RELATIVE_PATH} = ? AND ${Media.OWNER_PACKAGE_NAME} = ? " +
            "AND ${Media.IS_PENDING} = 0 AND ${Media.SIZE} > 0 AND ${Media.DISPLAY_NAME} LIKE ?"
        val args = arrayOf(DOWNLOAD_FOLDER, context.packageName, "%.m4a")
        resolver.query(collection, columns, selection, args, null)?.use { rows ->
            while (rows.moveToNext()) {
                val name = scopedDownload(
                    rows.getString(8).orEmpty(), rows.getString(9), rows.getString(10), context.packageName
                ) ?: continue
                consume(rows, name)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryLegacy(consume: (Cursor, DownloadName) -> Unit) {
        val files = LegacyDownloads(context).files()
        // Stay below the SQLite bind limit even for large playlists.
        for (paths in files.keys.chunked(300)) {
            val selection = "${Media.DATA} IN (${paths.joinToString { "?" }})"
            resolver.query(collection, fields + Media.DATA, selection, paths.toTypedArray(), null)?.use { rows ->
                while (rows.moveToNext()) {
                    val name = files[rows.getString(8)] ?: continue
                    consume(rows, name)
                }
            }
        }
    }

    fun publish(track: File) {
        if (downloadName(track.name) == null || track.length() <= 0) throw IOException()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) publishPending(track)
        else LegacyDownloads(context).publish(track)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun publishPending(track: File) {
        val details = ContentValues().apply {
            put(Media.DISPLAY_NAME, track.name)
            put(Media.MIME_TYPE, "audio/mp4")
            put(Media.RELATIVE_PATH, DOWNLOAD_FOLDER)
            put(Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, details) ?: throw IOException()
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException()
            stream.use { output -> track.inputStream().use { it.copyTo(output) } }
            details.clear()
            details.put(Media.IS_PENDING, 0)
            if (resolver.update(uri, details, null, null) == 0) throw IOException()
        } catch (failure: Exception) {
            resolver.delete(uri, null, null)
            throw failure
        }
    }
}
