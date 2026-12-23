package com.harshRajpurohit.musicPlayer

import java.util.UUID
import kotlin.random.Random

internal enum class ShuffleMode(val label: String) {
    NORMAL("Aleatório comum"),
    LESS_RECENT("Menos repetições"),
    CYCLE("Sem repetir até o fim")
}

internal enum class RepeatMode(val label: String) {
    STOP("Parar no fim da fila"),
    QUEUE("Repetir a fila"),
    ONE("Repetir a música")
}

// A collection has an independent cycle. Names are unique in the playlist editor.
// Store only an opaque scope key and local track IDs, never titles, artist names or paths.
internal fun cycleScope(source: String, playlistName: String?): String {
    val key = if (playlistName == null) source else "$source/$playlistName"
    return UUID.nameUUIDFromBytes(key.toByteArray()).toString()
}

internal data class ShufflePlan(val tracks: List<Music>, val index: Int = 0, val reset: Boolean = false)

internal fun planShuffle(
    tracks: List<Music>, mode: ShuffleMode, recent: List<String> = emptyList(),
    heard: Set<String> = emptySet(), random: Random = Random.Default
): ShufflePlan {
    return when (mode) {
        ShuffleMode.NORMAL -> ShufflePlan(tracks.shuffled(random))
        ShuffleMode.LESS_RECENT -> {
            // Stable sort after shuffling keeps new tracks random and the latest plays last.
            val order = recent.reversed().withIndex().associate { it.value to it.index }
            ShufflePlan(tracks.shuffled(random).sortedBy { order[it.id] ?: -1 })
        }
        ShuffleMode.CYCLE -> {
            // Keep the whole collection available for manual playback and saving as a playlist.
            // Never conflate a live recording with the studio track just because titles match.
            val unique = tracks.distinctBy(Music::id).shuffled(random)
            val (played, pending) = unique.partition { it.id in heard }
            if (pending.isEmpty()) ShufflePlan(unique, reset = true)
            else ShufflePlan(played + pending, played.size)
        }
    }
}

// Only the transport chooses previous. An automatic advance skips already heard tracks,
// even after a drag, a jump to a different song or a manual replay of an earlier track.
internal fun queueStep(
    tracks: List<Music>, index: Int, forward: Boolean, mode: RepeatMode, heard: Set<String>?
): Int? {
    if (index !in tracks.indices) return null
    if (forward && heard != null) {
        for (step in 1 until tracks.size) {
            val candidate = (index + step) % tracks.size
            if (tracks[candidate].id !in heard) return candidate
        }
        return null
    }
    val target = index + if (forward) 1 else -1
    if (target in tracks.indices) return target
    return if (mode == RepeatMode.STOP) null else (target + tracks.size) % tracks.size
}

internal data class PausedStep(val index: Int, val finished: Boolean, val newOccurrence: Boolean)

// A successful skip starts a fresh play even when two slots have the same ID,
// or when a one-song queue wraps back to its only slot.
internal fun pausedStep(current: Int, next: Int?, forward: Boolean) =
    PausedStep(next ?: current, finished = next == null && forward, newOccurrence = next != null)

// A deleted song may strand the cursor at a previously played item. Only an
// explicit choice may replay it while this collection is in no-repeat mode.
internal fun firstUnheard(tracks: List<Music>, from: Int, heard: Set<String>): Int? =
    tracks.indices.firstOrNull { it >= from && tracks[it].id !in heard }
        ?: tracks.indices.firstOrNull { it < from && tracks[it].id !in heard }
