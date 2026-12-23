package com.harshRajpurohit.musicPlayer

import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

// Recovered documents use DocumentsContract instead of a numeric MediaStore ID.
internal val Music.deletionMediaId: Long?
    get() = id.toLongOrNull()?.takeIf { it > 0 }

// The selected item is a snapshot from tracks(). Old saved references without
// a size, or a different item now occupying the same ID, cannot authorize a delete.
internal fun Music.matchesDownloadForDeletion(current: Music): Boolean =
    modifiedAt > 0 && fileSize > 0 && this == current

/** The library and duplicate detection share the same ownership checks. */
internal class DownloadStorage(private val context: Context) {
    private val resolver = context.contentResolver
    private val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    } else Media.EXTERNAL_CONTENT_URI

    @Suppress("DEPRECATION")
    private val fields = arrayOf(
        Media._ID, Media.TITLE, Media.ALBUM, Media.ARTIST, Media.DURATION,
        Media.DATE_MODIFIED, Media.SIZE, Media.DATE_ADDED, Media.DISPLAY_NAME
    ) + when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> arrayOf(
            Media.RELATIVE_PATH, Media.OWNER_PACKAGE_NAME, Media.IS_PENDING,
            Media.GENERATION_MODIFIED, Media.IS_TRASHED
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(
            Media.RELATIVE_PATH, Media.OWNER_PACKAGE_NAME, Media.IS_PENDING
        )
        else -> arrayOf(Media.DATA)
    }

    fun existingIds(requested: Set<String>): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // The scanner may still be indexing the last completed legacy download.
            return LegacyDownloads(context).files().values.mapTo(mutableSetOf()) { it.videoId }
        }
        return indexedDownloads(requested, onlyRequested = true).keys
    }

    // A MediaStore row is associated only with its exact, app-owned video ID. Old
    // recovered files have no verified ID and cannot suppress a download by title.
    fun indexedDownloads(requested: Set<String>, onlyRequested: Boolean = true): Map<String, Music> {
        val tracks = mutableMapOf<String, Music>()
        fun add(row: Cursor, name: DownloadName) {
            if (name.videoId in tracks) return
            val selected = name.videoId in requested
            if (onlyRequested && !selected) return
            val track = row.track(name)
            // A stale MediaStore row must not block a replacement. Verify only selected IDs,
            // not the entire library. Other titles can be used as non-binding hints.
            if (selected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val present = try {
                    resolver.openFileDescriptor(Uri.parse(track.path), "r")?.use {
                        track.fileSize > 0 && it.statSize == track.fileSize
                    } == true
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
                if (!present) return
            }
            tracks[name.videoId] = track
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) queryScoped(::add)
        else queryLegacy(::add)
        return tracks
    }

    data class Entry(val music: Music, val dateAdded: Long)

    private fun Cursor.number(column: String) = getLong(getColumnIndexOrThrow(column))
    private fun Cursor.text(column: String) = getString(getColumnIndexOrThrow(column))

    private fun Cursor.track(name: DownloadName): Music {
        val id = number(Media._ID)
        return Music(
            id = id.toString(),
            title = name.displayTitle(text(Media.TITLE)),
            album = text(Media.ALBUM).orEmpty(),
            artist = text(Media.ARTIST).orEmpty(),
            duration = number(Media.DURATION),
            path = ContentUris.withAppendedId(collection, id).toString(),
            modifiedAt = number(Media.DATE_MODIFIED),
            fileSize = number(Media.SIZE),
            generation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) number(Media.GENERATION_MODIFIED) else 0L
        )
    }

    fun tracks(order: Int): ArrayList<Music> {
        val entries = mutableListOf<Entry>()
        fun add(row: Cursor, name: DownloadName) {
            entries.add(Entry(row.track(name), row.number(Media.DATE_ADDED)))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) queryScoped(::add)
        else queryLegacy(::add)
        entries.addAll(PreviousLibrary.tracks(context))

        val sort = when (order) {
            1 -> compareBy<Entry> { it.music.title.lowercase() }
            2 -> compareByDescending<Entry> { it.music.fileSize }
            3 -> compareBy<Entry> { it.music.displayArtist.lowercase() }
            else -> compareByDescending<Entry> { it.dateAdded }
        }
        entries.sortWith(sort.thenByDescending { it.music.id.toLongOrNull() }.thenBy { it.music.id })
        return entries.mapTo(arrayListOf()) { it.music }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryScoped(consume: (Cursor, DownloadName) -> Unit) {
        val selection = "${Media.RELATIVE_PATH} = ? AND ${Media.OWNER_PACKAGE_NAME} = ? " +
            "AND ${Media.IS_PENDING} = 0 AND ${Media.SIZE} > 0 AND ${Media.DISPLAY_NAME} LIKE ?"
        val args = arrayOf(DOWNLOAD_FOLDER, context.packageName, "%.m4a")
        resolver.query(collection, fields, selection, args, null)?.use { rows ->
            while (rows.moveToNext()) {
                val name = scopedDownload(
                    rows.text(Media.DISPLAY_NAME).orEmpty(), rows.text(Media.RELATIVE_PATH),
                    rows.text(Media.OWNER_PACKAGE_NAME), context.packageName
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
            resolver.query(collection, fields, selection, paths.toTypedArray(), null)?.use { rows ->
                while (rows.moveToNext()) {
                    val name = files[rows.text(Media.DATA)] ?: continue
                    consume(rows, name)
                }
            }
        }
    }

    private data class Target(val uri: Uri, val expected: Map<String, String>)

    /** The native confirmation flow repeats the same checks on a fresh query. */
    @Suppress("DEPRECATION")
    private fun deletionTarget(song: Music): Target? {
        val id = song.deletionMediaId ?: return null
        val uri = ContentUris.withAppendedId(collection, id)
        if (song.path != uri.toString()) return null

        val expected = linkedMapOf(
            Media._ID to song.id,
            Media.DATE_MODIFIED to song.modifiedAt.toString(),
            Media.SIZE to song.fileSize.toString()
        )
        resolver.query(uri, fields, null, null, null)?.use { row ->
            if (row.count != 1 || !row.moveToFirst()) return null
            val displayName = row.text(Media.DISPLAY_NAME) ?: return null
            expected[Media.DISPLAY_NAME] = displayName
            val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (row.number(Media.IS_PENDING) != 0L) return null
                expected[Media.RELATIVE_PATH] = DOWNLOAD_FOLDER
                expected[Media.OWNER_PACKAGE_NAME] = context.packageName
                expected[Media.IS_PENDING] = "0"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    if (row.number(Media.IS_TRASHED) != 0L) return null
                    expected[Media.GENERATION_MODIFIED] = song.generation.toString()
                    expected[Media.IS_TRASHED] = "0"
                }
                scopedDownload(
                    displayName, row.text(Media.RELATIVE_PATH), row.text(Media.OWNER_PACKAGE_NAME), context.packageName
                )
            } else {
                expected[Media.DATA] = row.text(Media.DATA) ?: return null
                downloadName(displayName)
            } ?: return null
            if (!song.matchesDownloadForDeletion(row.track(name))) return null
        } ?: return null
        val actualSize = try {
            resolver.openFileDescriptor(uri, "r")?.use { it.statSize }
        } catch (_: FileNotFoundException) {
            return null
        }
        return if (actualSize == song.fileSize) Target(uri, expected) else null
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun systemDeleteRequest(song: Music): PendingIntent? {
        val target = deletionTarget(song) ?: return null
        return MediaStore.createDeleteRequest(resolver, listOf(target.uri))
    }

    /** Call on IO after confirmation, using the exact track shown to the user. */
    @Suppress("DEPRECATION")
    fun deleteTrack(song: Music): Boolean {
        val (uri, expected) = deletionTarget(song) ?: return false
        fun removeRow(): Boolean {
            // Never retry with a collection URI or without the identity filters.
            val where = expected.keys.joinToString(" AND ") { "$it = ?" }
            return resolver.delete(uri, where, expected.values.toTypedArray()) == 1
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return removeRow()
        return LegacyDownloads(context).deleteIfOwned(
            expected.getValue(Media.DATA), expected.getValue(Media.DISPLAY_NAME), song.fileSize, ::removeRow
        )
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
