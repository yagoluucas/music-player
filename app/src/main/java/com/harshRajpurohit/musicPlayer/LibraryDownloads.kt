package com.harshRajpurohit.musicPlayer

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Retain saved references on disk. Only queue the current, owned MediaStore entries,
// including after an upgrade where the saved paths are no longer readable.
internal fun List<Music>.downloadedOnly(
    available: Map<String, Music> = MainActivity.downloadsById
): ArrayList<Music> = mapNotNullTo(arrayListOf()) { available[it.id] }

// A download may finish while the main library is stopped or the OS may restore a
// secondary screen in a new process. Refresh before rebuilding its visible lists.
internal fun AppCompatActivity.refreshDownloads(render: () -> Unit) {
    lifecycleScope.launch {
        val downloads = withContext(Dispatchers.IO) {
            try {
                readTracks(savedOrder())
            } catch (_: SecurityException) {
                arrayListOf()
            }
        }
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            MainActivity.MusicListMA = downloads
            render()
        }
    }
}
