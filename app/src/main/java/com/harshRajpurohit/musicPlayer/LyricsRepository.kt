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

    private fun directory(context: Context) = File(context.noBackupFilesDir, "lyrics")

    suspend fun load(context: Context, track: Music, prefetch: Boolean = false): LyricsResult =
        withContext(Dispatchers.IO) {
            store.load(directory(context), track) { context.lyricMode().allows(prefetch) }
        }

    suspend fun alternatives(context: Context, query: LyricsQuery) = withContext(Dispatchers.IO) {
        store.alternatives(query) { context.lyricMode().allows(prefetch = false) }
    }

    suspend fun choose(context: Context, track: Music, choice: LyricsRecord?) = withContext(Dispatchers.IO) {
        store.choose(directory(context), track, choice)
    }

    suspend fun hasChoice(context: Context, track: Music) = withContext(Dispatchers.IO) {
        store.choiceFile(directory(context), track).isFile
    }

    suspend fun searchSaved(context: Context, index: LyricsSearch, tracks: List<Music>, term: String) =
        withContext(Dispatchers.IO) {
            val cache = directory(context)
            index.find(tracks, term, { store.cached(cache, it) }, { offsetMs(context, it) })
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
        if (!context.lyricMode().allows(prefetch = true)) return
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
        downloads.launch { load(app, track, prefetch = true) }
    }
}

internal class LyricsStore(private val client: Lrclib = Lrclib()) {
    private val gson = Gson()
    private val network = Mutex()
    private var previousRequest = 0L
    private var lastMiss: File? = null

    fun choiceFile(directory: File, track: Music) = File(directory, track.lyricsKey() + ".chosen.json")

    fun cached(directory: File, key: String): LyricsResult? =
        cached(File(directory, "$key.chosen.json")) ?: cached(File(directory, "$key.json"))

    /** Called from IO. Cached results never wait behind a network request. */
    suspend fun load(directory: File, track: Music, allowed: () -> Boolean = { true }): LyricsResult {
        val key = track.lyricsKey()
        cached(directory, key)?.let { return it }
        if (!allowed() || track.duration <= 0) return LyricsResult.NotFound
        val file = File(directory, "$key.json")
        return network.withLock {
            // A prefetch may have finished while the player was waiting.
            cached(directory, key)?.let { return@withLock it }
            val elapsed = System.currentTimeMillis() - previousRequest
            if (file == lastMiss && elapsed in 0L..60_000L) return@withLock LyricsResult.NotFound
            lastMiss = null
            for (query in track.lyricQueries()) {
                val candidates = search(query, allowed) ?: return@withLock LyricsResult.Unavailable
                val record = query.bestMatch(candidates) ?: continue
                save(file, record)
                return@withLock record.result()
            }
            lastMiss = file
            LyricsResult.NotFound
        }
    }

    // Always under the same mutex, including retries and manual corrections.
    private suspend fun search(query: LyricsQuery, allowed: () -> Boolean): List<LyricsRecord>? {
        val elapsed = System.currentTimeMillis() - previousRequest
        delay((350L - elapsed).coerceIn(0L, 350L))
        if (!allowed()) return emptyList()
        return try {
            client.search(query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            previousRequest = System.currentTimeMillis()
        }
    }

    suspend fun alternatives(query: LyricsQuery, allowed: () -> Boolean): List<LyricsRecord>? =
        network.withLock {
            search(query, allowed)?.asSequence()?.mapNotNull { it.asPlainChoice() }?.take(12)?.toList()
        }

    // Manual corrections never overwrite the original synced result or its timing.
    suspend fun choose(directory: File, track: Music, choice: LyricsRecord?): Boolean = network.withLock {
        val file = choiceFile(directory, track)
        if (choice == null) {
            lastMiss = null
            return@withLock !file.exists() || file.delete()
        }
        save(file, choice.asPlainChoice() ?: return@withLock false)
    }

    private fun cached(file: File): LyricsResult? = try {
        if (file.isFile && file.length() in 1..2_097_152L) {
            gson.fromJson(file.readText(), LyricsRecord::class.java)?.result()
                ?.takeUnless { it == LyricsResult.NotFound }
        } else null
    } catch (_: Exception) {
        null
    }

    private fun save(file: File, record: LyricsRecord): Boolean {
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            try {
                temp.writeText(gson.toJson(record))
                if (temp.length() !in 1..2_097_152L) return false
                if (temp.renameTo(file)) return true
                // Some filesystems refuse to rename over an existing destination.
                // Only discard an unreadable cache entry, never a valid manual choice.
                return file.isFile && cached(file) == null && file.delete() && temp.renameTo(file)
            } finally {
                temp.delete()
            }
        } catch (_: Exception) {
            // A full phone should still be able to display the lyrics for this session.
            return false
        }
    }
}
