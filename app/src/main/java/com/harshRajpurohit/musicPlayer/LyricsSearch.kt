package com.harshRajpurohit.musicPlayer

import java.text.Normalizer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private val accents = Regex("""\p{M}+""")
private val separators = Regex("""[^\p{L}\p{N}]+""")

private fun String.verseKey(): String =
    Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
        .replace(accents, "").replace(separators, " ").trim()

internal data class LyricsHit(val track: Music, val excerpt: String, val positionMs: Int?)

/** Lives only while the library is visible. The index is bounded, larger libraries can
 * still be searched by scanning remaining songs. No search terms or index go to disk. */
internal class LyricsSearch {
    private val index = mutableMapOf<String, Verses>()
    private var remaining = 2_000_000

    suspend fun find(
        tracks: List<Music>,
        query: String,
        read: (String) -> LyricsResult?,
        offsetMs: (Music) -> Int
    ): List<LyricsHit> {
        val term = query.verseKey().takeIf(String::isNotEmpty) ?: return emptyList()
        val hits = mutableListOf<LyricsHit>()
        for (track in tracks) {
            currentCoroutineContext().ensureActive()
            val key = track.lyricsKey()
            val verses = synchronized(index) { index[key] } ?: run {
                val lyrics = read(key) ?: return@run null
                val lines = when (lyrics) {
                    is LyricsResult.Synced -> lyrics.lines
                    is LyricsResult.Plain -> lyrics.text.lineSequence().filter(String::isNotBlank)
                        .map { LyricLine(-1, it) }.toList()
                    else -> return@run null
                }
                val parsed = Verses(lines)
                synchronized(index) {
                    if (parsed.cost <= remaining && !index.containsKey(key)) {
                        remaining -= parsed.cost
                        index[key] = parsed
                    }
                }
                parsed
            } ?: continue
            val line = verses.firstMatch(term) ?: continue
            val position = if (line.timeMs >= 0 && track.duration > 0) {
                (line.timeMs + offsetMs(track)).coerceIn(0L, minOf(track.duration - 1, Int.MAX_VALUE.toLong())).toInt()
            } else null
            hits += LyricsHit(track, line.text.trim().take(200), position)
        }
        return hits
    }

    // Keep the original verse and timestamp even if the match spans two lines.
    private class Verses(original: List<LyricLine>) {
        private val lines = ArrayList<LyricLine>()
        private val starts = IntArray(original.size)
        private val text = buildString {
            for (line in original) {
                val normalized = line.text.verseKey()
                if (normalized.isBlank()) continue
                if (isNotEmpty()) append(' ')
                starts[lines.size] = length
                lines.add(line)
                append(normalized)
            }
        }
        val cost = 100 + starts.size + text.length + lines.sumOf { 40 + it.text.length }

        fun firstMatch(term: String): LyricLine? {
            val start = text.indexOf(term)
            if (start < 0) return null
            val index = starts.binarySearch(start, toIndex = lines.size)
            return lines.getOrNull(if (index >= 0) index else -index - 2)
        }
    }
}
