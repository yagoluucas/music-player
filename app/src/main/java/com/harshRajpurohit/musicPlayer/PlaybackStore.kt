package com.harshRajpurohit.musicPlayer

import android.content.Context

internal data class SavedPlayback(
    val ids: List<String>,
    val index: Int,
    val positionMs: Int,
    val manualQueue: Boolean,
    val shuffled: Boolean,
    val repeat: Boolean
) {
    // Rebuild from current, authorized downloads only. Queue order can differ from the
    // library order and an explicit queue can contain the same track more than once.
    fun restore(available: Map<String, Music>): RestoredPlayback? {
        if (index !in ids.indices) return null
        val tracks = arrayListOf<Music>()
        var before = 0
        ids.forEachIndexed { i, id ->
            val track = available[id] ?: return@forEachIndexed
            if (i < index) before++
            tracks.add(track)
        }
        if (tracks.isEmpty()) return null
        // When the saved song disappeared, select the next surviving song at 0:00.
        val next = if (before in tracks.indices) before else 0
        val current = tracks[next]
        val offset = if (current.id == ids[index]) current.resumeOffset(positionMs) else 0
        return RestoredPlayback(tracks, next, offset)
    }
}

internal data class RestoredPlayback(val tracks: ArrayList<Music>, val index: Int, val positionMs: Int)

internal fun Music.resumeOffset(positionMs: Int): Int =
    if (positionMs < 0 || (duration > 0 && positionMs >= duration)) 0 else positionMs

internal class PlaybackStore(context: Context) {
    // Keep periodic writes independent of queue length. Only new/edited queues
    // rewrite the ordered IDs. MediaStore IDs are numeric, legacy names URL-encoded.
    private val queue = context.getSharedPreferences("PLAYBACK_QUEUE", Context.MODE_PRIVATE)
    private val progress = context.getSharedPreferences("PLAYBACK_PROGRESS", Context.MODE_PRIVATE)

    fun read(): SavedPlayback? {
        val ids = queue.getString("ids", null)?.split(',') ?: return null
        val index = progress.getInt("index", -1)
        // A process kill can interrupt writing the two files. Never apply a
        // position to a different recording, even when its queue index matches.
        if (index !in ids.indices || ids[index] != progress.getString("id", null)) return null
        return SavedPlayback(
            ids, index, progress.getInt("position", 0),
            queue.getBoolean("manual", false), queue.getBoolean("shuffle", false),
            progress.getBoolean("repeat", false)
        )
    }

    fun saveQueue(tracks: List<Music>, manual: Boolean, shuffled: Boolean) {
        queue.edit()
            .putString("ids", tracks.joinToString(",") { it.id })
            .putBoolean("manual", manual)
            .putBoolean("shuffle", shuffled)
            .apply()
    }

    fun savePosition(id: String, index: Int, positionMs: Int, repeat: Boolean) {
        progress.edit()
            .putString("id", id)
            .putInt("index", index)
            .putInt("position", positionMs)
            .putBoolean("repeat", repeat)
            .apply()
    }

    fun clear() {
        queue.edit().clear().apply()
        progress.edit().clear().apply()
    }
}
