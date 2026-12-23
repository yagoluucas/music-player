package com.harshRajpurohit.musicPlayer

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface PlaylistPreview {
    object Idle : PlaylistPreview
    object Loading : PlaylistPreview
    data class Ready(val selection: PlaylistSelection, val mix: Boolean) : PlaylistPreview
    data class Failed(val message: String) : PlaylistPreview
}

internal class PlaylistPreviewModel(private val app: Application) : AndroidViewModel(app) {
    private val current = MutableStateFlow<PlaylistPreview>(PlaylistPreview.Idle)
    val state = current.asStateFlow()
    private var request: Job? = null
    var pendingIds: List<String>? = null

    fun open(link: YouTubeLink, authorized: Boolean = false) {
        if (link.playlistId == null || current.value is PlaylistPreview.Loading) return
        current.value = PlaylistPreview.Loading
        request = viewModelScope.launch {
            try {
                val selection = withContext(Dispatchers.IO) {
                    PlaylistSelection(YouTubeDownload(app).preview(link, authorized))
                }
                current.value = if (selection.tracks.isEmpty()) {
                    PlaylistPreview.Failed(app.getString(R.string.playlist_preview_empty))
                } else PlaylistPreview.Ready(selection, link.isMix)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val reason = if (failure is SessionUnavailable) failure.message
                    else (failure as? PlaylistPreviewException)?.message
                current.value = PlaylistPreview.Failed(reason ?: app.getString(R.string.playlist_preview_failed))
            }
        }
    }

    fun close() {
        request?.cancel()
        current.value = PlaylistPreview.Idle
    }
}
