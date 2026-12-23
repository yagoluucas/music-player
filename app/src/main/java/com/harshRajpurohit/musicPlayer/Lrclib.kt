package com.harshRajpurohit.musicPlayer

import com.google.gson.Gson
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.UUID
import kotlin.math.abs

private val decoration = Regex(
    """(?i)\s*[\[(](?:(?:official\s+)?(?:music video|video|audio|visualizer|lyrics?|lyric video)|(?:vídeo|clipe|áudio) oficial|hd|4k|letra)[\])]\s*$"""
)
private val version = Regex("""(?i)^(live\b|ao vivo\b|remix\b|remaster|acoustic|instrumental)""")
private val acoustic = Regex("""(?i)^ac[uú]stic[oa]\b""")
private val channelSuffix = Regex("""(?i)(?:\s*-\s*topic|vevo)$""")
private val separator = Regex("""\s+[-–—]\s+""")
private val whitespace = Regex("""\s+""")
private val punctuation = Regex("""[^\p{L}\p{N}]""")

private fun String.normalized() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
    .replace(punctuation, "")

private fun String.cleanTitle(): String {
    var text = trim().replace(whitespace, " ")
    while (true) {
        val shorter = text.replace(decoration, "")
        if (shorter == text) return text
        text = shorter
    }
}

/** Keep the same key before and after MediaStore indexes the download. Tags like ALBUM
 * may default to the folder name and the reported duration can drift by a few ms. */
internal fun Music.lyricsKey(query: LyricsQuery? = LyricsQuery.from(this)): String {
    val identity = if (fileSize > 0) fileSize.toString() else "$id:$duration"
    val tags = if (query != null) "${query.artist.normalized()}:${query.title.normalized()}"
        else "${artist.normalized()}:${title.cleanTitle().normalized()}"
    return UUID.nameUUIDFromBytes("$identity:$tags".toByteArray()).toString()
}

internal data class LyricsQuery(val title: String, val artist: String, val durationMs: Long) {
    fun url(): URL {
        fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
        return URL("https://lrclib.net/api/search?track_name=${encode(title)}&artist_name=${encode(artist)}")
    }

    companion object {
        // Keep the original parser as the default to preserve 2.4.0 cache keys.
        fun from(track: Music, includeAcoustic: Boolean = false): LyricsQuery? {
            val name = track.title.cleanTitle()
            val parts = name.split(separator, limit = 2)
            val taggedArtist = track.artist.trim().replace(channelSuffix, "").trim()
            val (artist, title) = when {
                parts.size == 1 -> taggedArtist to name
                parts[0].normalized() == taggedArtist.normalized() -> taggedArtist to parts[1]
                parts[1].normalized() == taggedArtist.normalized() -> taggedArtist to parts[0]
                version.containsMatchIn(parts[1]) || (includeAcoustic && acoustic.containsMatchIn(parts[1])) ->
                    taggedArtist to name
                else -> parts[0] to parts[1]
            }
            return validated(title, artist, track.duration)
        }

        fun validated(title: String, artist: String, durationMs: Long): LyricsQuery? {
            if (artist.normalized() in setOf("", "unknown", "desconhecido", "artistadesconhecido") ||
                title.normalized().isEmpty() || artist.length > 200 || title.length > 300 ||
                "://" in artist || "://" in title
            ) return null
            return LyricsQuery(title, artist, durationMs)
        }
    }
}

// Keep only the selected record, never the whole search response or word-level YAML.
internal data class LyricsRecord(
    val artistName: String? = null,
    val trackName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null
) {
    fun result(): LyricsResult {
        if (instrumental) return LyricsResult.Instrumental
        val lines = parseLrc(syncedLyrics.orEmpty())
        if (lines.isNotEmpty()) return LyricsResult.Synced(lines)
        return plainLyrics?.trim()?.takeIf { it.isNotEmpty() }?.let { LyricsResult.Plain(it) }
            ?: LyricsResult.NotFound
    }
}

internal fun LyricsQuery.bestMatch(candidates: List<LyricsRecord>): LyricsRecord? {
    val artistKey = artist.normalized()
    val trackKey = title.normalized()
    fun difference(record: LyricsRecord) = abs((record.duration ?: 0.0) * 1000 - durationMs)
    // YouTube clips, live and studio versions often have the same title. Never align
    // another performance just because it came first in a fuzzy search.
    return candidates.filter {
        it.trackName?.cleanTitle()?.normalized() == trackKey &&
            it.artistName?.normalized() == artistKey &&
            durationMs > 0 && (it.duration ?: 0.0) > 0 && difference(it) <= 2_500
    }.sortedWith(compareBy<LyricsRecord> { it.syncedLyrics.isNullOrBlank() }.thenBy { difference(it) })
        .firstOrNull { it.result() != LyricsResult.NotFound }
}

internal class Lrclib(
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {
    private var retryAfter = 0L

    /** The repository serializes calls, including across downloads and the player. */
    fun search(query: LyricsQuery): List<LyricsRecord> {
        if (System.currentTimeMillis() < retryAfter) throw IOException("LRCLIB rate limit")
        val request = open(query.url())
        try {
            request.apply {
                connectTimeout = 4_000
                readTimeout = 6_000
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Muusica v${BuildConfig.VERSION_NAME} (https://github.com/yagoluucas/music-player)")
            }
            when (request.responseCode) {
                200 -> Unit
                404 -> return emptyList()
                429, 503 -> {
                    val seconds = request.getHeaderField("Retry-After")?.toLongOrNull()
                        ?.coerceIn(1L, Int.MAX_VALUE.toLong()) ?: 60L
                    retryAfter = System.currentTimeMillis() + seconds * 1000 + (50L..500L).random()
                    throw IOException("LRCLIB busy")
                }
                else -> throw IOException("LRCLIB unavailable")
            }
            if (request.contentType?.substringBefore(';')?.trim() != "application/json") {
                throw IOException("Invalid LRCLIB response")
            }
            val body = request.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val data = StringBuilder()
                val buffer = CharArray(8192)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    if (data.length + count > 2 * 1024 * 1024) throw IOException("Lyrics too large")
                    data.append(buffer, 0, count)
                }
                data.toString()
            }
            val records = Gson().fromJson(body, Array<LyricsRecord>::class.java)
                ?: throw IOException("Empty LRCLIB response")
            return records.filterNotNull()
        } finally {
            request.disconnect()
        }
    }
}
