package com.harshRajpurohit.musicPlayer

import java.text.Normalizer

private val videoLabel = Regex("""(?i)\s*(?:\[|\()(?:legendad[oa]|tradução|lyrics?|clipe oficial|hd|4k)(?:\]|\))\s*$""")
private val separators = Regex("""[^\p{L}\p{N}]""")

// This key is a visual hint only. It must never determine ownership or suppress a request.
private fun hintKey(title: String): String =
    Normalizer.normalize(title.lowercase().replace(videoLabel, ""), Normalizer.Form.NFD)
        .replace(separators, "")

/** Each row is independent, including repeated entries. Queue each video only once. */
internal class PlaylistSelection(
    val tracks: List<PlaylistTrack>,
    private val existing: Set<String> = emptySet(),
    localTitles: List<String> = emptyList()
) {
    private val titleKeys = localTitles.mapTo(mutableSetOf(), ::hintKey).apply { remove("") }
    fun saved(track: PlaylistTrack) = track.id in existing
    fun similarTitle(track: PlaylistTrack) = !saved(track) && hintKey(track.title) in titleKeys
    private val selected = BooleanArray(tracks.size) { tracks[it].available }
    val availableCount: Int = selected.count { it }
    var count: Int = availableCount
        private set

    var createPlaylist = false
    val allSelected get() = count == availableCount
    fun isSelected(position: Int) = selected[position]

    fun toggle(position: Int) {
        if (!tracks[position].available) return
        selected[position] = !selected[position]
        count += if (selected[position]) 1 else -1
    }

    fun toggleAll() {
        val select = !allSelected
        for (index in selected.indices) selected[index] = select && tracks[index].available
        count = if (select) availableCount else 0
    }

    private fun selectedTracks() = tracks.indices.asSequence().filter(::isSelected).map(tracks::get)

    fun downloadIds(): List<String> = selectedTracks().map { it.id }.distinct().filterNot(existing::contains).toList()

    fun batch(playlistName: String? = null): DownloadBatch {
        val rows = selectedTracks().toList()
        return DownloadBatch(
            selectedIds = rows.map { it.id },
            titles = rows.associate { it.id to it.title },
            playlistName = playlistName,
            toDownload = downloadIds()
        )
    }
}
