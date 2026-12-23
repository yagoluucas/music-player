package com.harshRajpurohit.musicPlayer

// A queue may contain duplicate IDs. Always follow the playing occurrence by index.
internal fun MutableList<Music>.moveTrack(from: Int, to: Int, current: Int): Int {
    require(from in indices && to in indices && current in indices)
    add(to, removeAt(from))
    return when {
        current == from -> to
        from < current && current <= to -> current - 1
        to <= current && current < from -> current + 1
        else -> current
    }
}

internal fun MutableList<Music>.enqueue(
    song: Music, current: Int, next: Boolean, unique: Boolean = false
): Int {
    require(current in indices)
    // Moving an upcoming track is enough in a no-repeat queue. Other queues
    // continue to support intentional duplicates, including concert set lists.
    val from = if (unique) indexOfFirst { it.id == song.id } else -1
    if (from == current) return current
    if (from >= 0) removeAt(from)
    val active = if (from in 0 until current) current - 1 else current
    add(if (next) active + 1 else size, song)
    return active
}

// Reorder only the slots represented on screen. A folder grant may be temporarily
// unavailable and a playlist can contain repeated entries for the same recording.
internal fun MutableList<Music>.moveVisibleTrack(
    visible: MutableList<Music>, availableIds: Set<String>, from: Int, to: Int
): Boolean {
    if (from !in visible.indices || to !in visible.indices || from == to) return false
    val slots = indices.filter { this[it].id in availableIds }
    if (slots.size != visible.size || slots.indices.any { this[slots[it]].id != visible[it].id }) return false
    visible.add(to, visible.removeAt(from))
    for (i in minOf(from, to)..maxOf(from, to)) this[slots[i]] = visible[i]
    return true
}
