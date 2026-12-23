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

internal fun MutableList<Music>.enqueue(song: Music, current: Int, next: Boolean) {
    require(current in indices)
    add(if (next) current + 1 else size, song)
}
