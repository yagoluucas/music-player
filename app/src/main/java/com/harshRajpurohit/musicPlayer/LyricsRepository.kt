package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.media.MediaMetadataRetriever
import androidx.annotation.WorkerThread
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal object LyricsRepository {
    const val MAX_OFFSET_MS = 30_000

    private val store = LyricsStore()
    private val downloads = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun load(context: Context, track: Music): LyricsResult = withContext(Dispatchers.IO) {
        store.load(File(context.noBackupFilesDir, "lyrics"), track)
    }

    fun offsetMs(context: Context, track: Music): Int =
        context.getSharedPreferences("lyrics_offsets", Context.MODE_PRIVATE)
            .getInt(track.lyricsKey(), 0).coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)

    fun setOffsetMs(context: Context, track: Music, offsetMs: Int) {
        val key = track.lyricsKey()
        context.getSharedPreferences("lyrics_offsets", Context.MODE_PRIVATE).edit().apply {
            if (offsetMs == 0) remove(key)
            else putInt(key, offsetMs.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS))
        }.apply()
    }

    /** Read tags now, before the downloader removes the temporary file. The optional
     * network request must never block the next download or turn a saved song into a failure. */
    @WorkerThread
    fun prefetch(context: Context, audio: File) {
        val name = downloadName(audio.name) ?: return
        val track = try {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(audio.absolutePath)
                Music(
                    id = name.videoId,
                    title = name.displayTitle(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)),
                    album = "",
                    artist = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(),
                    duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: return,
                    path = "",
                    fileSize = audio.length()
                )
            } finally {
                reader.release()
            }
        } catch (_: Exception) {
            return
        }
        val app = context.applicationContext
        downloads.launch { load(app, track) }
    }
}

internal class LyricsStore(private val client: Lrclib = Lrclib()) {
    private val gson = Gson()
    private val network = Mutex()
    private var previousRequest = 0L
    private var lastMiss: File? = null

    /** Called from IO. Cached results never wait behind a network request. */
    suspend fun load(directory: File, track: Music): LyricsResult {
        val query = LyricsQuery.from(track)?.takeIf { it.durationMs > 0 } ?: return LyricsResult.NotFound
        val file = File(directory, "${track.lyricsKey(query)}.json")
        cached(file)?.let { return it }
        return network.withLock {
            // A prefetch may have finished while the player was waiting.
            cached(file)?.let { return@withLock it }
            val elapsed = System.currentTimeMillis() - previousRequest
            if (file == lastMiss && elapsed in 0L..60_000L) return@withLock LyricsResult.NotFound
            delay((350L - elapsed).coerceIn(0L, 350L))
            lastMiss = null
            val record = try {
                client.lookup(query)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withLock LyricsResult.Unavailable
            } finally {
                previousRequest = System.currentTimeMillis()
            }
            if (record == null) {
                lastMiss = file
                return@withLock LyricsResult.NotFound
            }
            save(file, record)
            record.result()
        }
    }

    private fun cached(file: File): LyricsResult? = try {
        if (file.isFile && file.length() in 1..2_097_152L) {
            gson.fromJson(file.readText(), LyricsRecord::class.java)?.result()
                ?.takeUnless { it == LyricsResult.NotFound }
        } else null
    } catch (_: Exception) {
        null
    }

    private fun save(file: File, record: LyricsRecord) {
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            try {
                temp.writeText(gson.toJson(record))
                // If a corrupt entry already exists, Windows cannot replace it by rename.
                if (!temp.renameTo(file) && file.isFile && file.delete()) temp.renameTo(file)
            } finally {
                temp.delete()
            }
        } catch (_: Exception) {
            // A full phone should still be able to display the lyrics for this session.
        }
    }
}
