package com.harshRajpurohit.musicPlayer

import java.util.Locale
import java.util.concurrent.TimeUnit


data class Music(
    val id: String,
    val title: String,
    val album: String,
    val artist: String,
    val duration: Long = 0,
    val path: String,
    val modifiedAt: Long = 0L,
    val fileSize: Long = 0L,
    val generation: Long = 0L
)

private fun String.knownTag(): String? = trim().takeUnless {
    it.isEmpty() || it.equals("unknown", ignoreCase = true) ||
        it.equals("<unknown>", ignoreCase = true) || it.equals("desconhecido", ignoreCase = true)
}

val Music.displayArtist: String
    get() = artist.knownTag()
        ?: title.substringBefore(" - ", "").knownTag()
        ?: album.knownTag()?.takeUnless { it.equals("minhasmusicas", ignoreCase = true) }
        ?: "Artista desconhecido"

class Playlist {
    lateinit var name: String
    lateinit var playlist: ArrayList<Music>
    lateinit var createdBy: String
    lateinit var createdOn: String
}

class MusicPlaylist {
    var ref: ArrayList<Playlist> = ArrayList()
}

fun formatDuration(duration: Long): String {
    val minutes = TimeUnit.MINUTES.convert(duration, TimeUnit.MILLISECONDS)
    val seconds = (TimeUnit.SECONDS.convert(duration, TimeUnit.MILLISECONDS) -
            minutes * TimeUnit.SECONDS.convert(1, TimeUnit.MINUTES))
    return String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
}

fun setSongPosition(increment: Boolean) {
    val size = PlayerActivity.musicListPA.size
    if (size == 0) return
    val step = if (increment) 1 else -1
    PlayerActivity.songPosition = (PlayerActivity.songPosition + step + size) % size
}
