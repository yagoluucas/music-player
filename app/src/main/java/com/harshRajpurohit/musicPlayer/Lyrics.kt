package com.harshRajpurohit.musicPlayer

internal data class LyricLine(val timeMs: Long, val text: String)

internal sealed class LyricsResult {
    data class Synced(val lines: List<LyricLine>) : LyricsResult() {
        /** A positive user offset delays the lyrics. Seeking to a line adds the same offset. */
        fun indexAt(positionMs: Long, offsetMs: Int = 0): Int {
            val index = lines.binarySearchBy(positionMs - offsetMs) { it.timeMs }
            return if (index >= 0) index else -index - 2
        }
    }

    data class Plain(val text: String) : LyricsResult()
    object Instrumental : LyricsResult()
    object NotFound : LyricsResult()
    object Unavailable : LyricsResult()
}

private val stamp = Regex("""\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
private val fileOffset = Regex("""(?im)^\s*\[offset:\s*([+-]?\d{1,6})]\s*$""")
private val wordTime = Regex("""<\d{1,3}:[0-5]\d(?:[.:]\d{1,3})?>""")

internal fun parseLrc(lrc: String): List<LyricLine> {
    // Unlike the user's delay, positive LRC offsets advance the lyrics.
    val advance = fileOffset.find(lrc)?.groupValues?.get(1)?.toLong() ?: 0L
    val lines = sortedMapOf<Long, String>()
    for (raw in lrc.lineSequence()) {
        val row = raw.trim().removePrefix("\uFEFF")
        var start = 0
        val times = mutableListOf<Long>()
        // A repeated chorus can have several timestamps on one row.
        while (times.size < 32) {
            val tag = stamp.matchAt(row, start) ?: break
            val (minutes, seconds, fraction) = tag.destructured
            times += (minutes.toLong() * 60 + seconds.toLong()) * 1000 +
                fraction.padEnd(3, '0').toLong() - advance
            start = tag.range.last + 1
        }
        if (times.isEmpty()) continue
        val text = row.substring(start).replace(wordTime, "").trim()
        if (text.isEmpty()) continue
        for (time in times) lines.putIfAbsent(time.coerceAtLeast(0L), text)
    }
    return lines.map { LyricLine(it.key, it.value) }
}
