package com.harshRajpurohit.musicPlayer

import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Immutable selection snapshot, independent of both RecyclerView and the remote playlist.
 * selectedIds preserves each occurrence. toDownload authorizes at most one request per video.
 * An individual video has no playlist metadata, even if its URL contained a list parameter.
 */
internal data class DownloadBatch(
    val selectedIds: List<String>,
    val titles: Map<String, String>? = null,
    val playlistName: String? = null,
    val toDownload: List<String> = selectedIds.distinct()
) {
    val isPlaylist get() = titles != null

    fun resolve(index: Map<String, Music>): DownloadResult {
        val ready = selectedIds.mapNotNull(index::get)
        val missing = selectedIds.distinct().filterNot(index::containsKey)
        return DownloadResult(this, ready, missing)
    }
}

internal data class DownloadResult(
    val batch: DownloadBatch,
    val ready: List<Music>,
    val missing: List<String>
) {
    fun retry() = batch.copy(toDownload = missing)

    // Only used after the user explicitly chooses to finish with available tracks.
    fun availableOnly(): DownloadBatch {
        val absent = missing.toSet()
        return batch.copy(
            selectedIds = batch.selectedIds.filterNot(absent::contains),
            titles = batch.titles?.filterKeys { it !in absent },
            toDownload = emptyList()
        )
    }

    // Recheck at completion. Another screen may have used the name during the download.
    fun createIn(library: MusicPlaylist): Boolean {
        val title = batch.playlistName?.trim()?.takeIf { it.isNotBlank() } ?: return false
        if (ready.isEmpty() || missing.isNotEmpty()) return false
        if (library.ref.any { it.name.equals(title, ignoreCase = true) }) return false
        library.ref.add(Playlist().apply {
            name = title
            playlist = ArrayList(ready)
            createdBy = ""
            createdOn = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale("pt", "BR")).format(Date())
        })
        return true
    }
}
