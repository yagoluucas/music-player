package com.harshRajpurohit.musicPlayer

/** Each row is independent, including repeated entries. Queue each video only once. */
internal class PlaylistSelection(val tracks: List<PlaylistTrack>) {
    private val selected = BooleanArray(tracks.size) { tracks[it].available }
    val availableCount = selected.count { it }
    var count = availableCount
        private set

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

    fun downloadIds(): List<String> = tracks.indices.asSequence()
        .filter(::isSelected).map { tracks[it].id }.distinct().toList()
}
