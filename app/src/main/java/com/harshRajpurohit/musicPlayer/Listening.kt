package com.harshRajpurohit.musicPlayer

import java.util.Calendar
import java.util.TimeZone

internal data class ListenDelta(val millis: Long, val plays: Int)

/**
 * One instance per play. Only the monotonic clock between actual start and pause
 * advances the counter. Seeking the transport, opening the player and reading
 * the statistics have no effect on the play threshold.
 */
internal class ListenCounter(duration: Long, restoredMs: Long = 0L) {
    private val threshold = if (duration > 0) minOf(30_000L, (duration + 1) / 2) else 30_000L
    private var started: Long? = null
    var heardMs = restoredMs.coerceAtLeast(0)
        private set

    fun start(now: Long) {
        if (started == null) started = now
    }

    fun sample(now: Long, pause: Boolean = false): ListenDelta? {
        val previous = started ?: return null
        started = if (pause) null else now
        if (now <= previous) return null
        val elapsed = now - previous
        val before = heardMs
        heardMs += elapsed
        return ListenDelta(elapsed, if (before < threshold && heardMs >= threshold) 1 else 0)
    }
}

// Calendar dates in the listener's local timezone, including today. Do not
// subtract multiples of 24 h across daylight saving time or store exact times.
internal fun dayKey(time: Long, daysBack: Int = 0, zone: TimeZone = TimeZone.getDefault()): Int {
    val c = Calendar.getInstance(zone)
    c.timeInMillis = time
    c.add(Calendar.DAY_OF_MONTH, -daysBack)
    return c.get(Calendar.YEAR) * 10_000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
}

internal data class ListeningTotal(val id: String, val plays: Long, val millis: Long, val lastPlay: Int)
internal data class RankedSong(val track: Music, val plays: Long)

internal class ListeningSummary(val totals: List<ListeningTotal>, library: List<Music>) {
    val plays = totals.sumOf { it.plays }
    val unique = totals.count { it.plays > 0 }
    val millis = totals.sumOf { it.millis }
    private val byId = library.associateBy { it.id }
    private val played = totals.filter { it.plays > 0 }.associateBy { it.id }
    val top = played.values.sortedWith(
        compareByDescending<ListeningTotal> { it.plays }.thenByDescending { it.millis }.thenBy { it.id }
    ).mapNotNull { row -> byId[row.id]?.let { RankedSong(it, row.plays) } }
    val artists = top.groupBy { it.track.displayArtist }.map { (artist, songs) ->
        artist to songs.sumOf { it.plays }
    }.sortedByDescending { it.second }

    // Keep separate recordings with the same title, and never resolve a missing
    // track through text similarity or a persisted file path.
    fun discover(): List<Music> = byId.values.filterNot { it.id in played }.sortedByDescending { it.modifiedAt }

    fun rediscover(): List<Music> = played.values
        .sortedWith(compareBy<ListeningTotal> { it.lastPlay }.thenBy { it.plays }.thenBy { it.id })
        .mapNotNull { byId[it.id] }

    fun favouriteMix(favourites: Set<String>, limitMs: Long = 30 * 60_000L): List<Music> {
        var remaining = limitMs
        return (discover() + rediscover()).filter {
            if (it.id in favourites && it.duration in 1..remaining) {
                remaining -= it.duration
                true
            } else false
        }
    }
}
