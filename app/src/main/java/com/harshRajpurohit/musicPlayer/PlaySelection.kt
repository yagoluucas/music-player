package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.content.Intent
import androidx.annotation.MainThread
import java.util.UUID

// Keep the list in process to avoid Binder's transaction size limit. Only local callers
// create a selection. A stale intent must never play a different selection or a raw URI.
internal data class PlaySelection(val tracks: List<Music>, val index: Int, val positionMs: Int) {
    companion object {
        private var pending: Pair<String, PlaySelection>? = null

        @MainThread
        fun take(token: String?): PlaySelection? {
            val request = pending?.takeIf { it.first == token } ?: return null
            pending = null
            return request.second
        }

        @MainThread
        fun stage(selection: PlaySelection): String {
            val token = UUID.randomUUID().toString()
            pending = token to selection
            return token
        }
    }
}

@MainThread
internal fun Context.playSelection(tracks: List<Music>, index: Int = 0, positionMs: Int = 0) {
    val track = tracks.getOrNull(index) ?: return
    val token = PlaySelection.stage(PlaySelection(tracks.toList(), index, track.resumeOffset(positionMs)))
    startActivity(Intent(this, PlayerActivity::class.java)
        .putExtra("class", "Selection").putExtra("selectionToken", token))
}
