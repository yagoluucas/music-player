package com.harshRajpurohit.musicPlayer

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverTest {
    private fun song(index: Int) = Music(
        id = "$index", path = "/Music/$index.mp3", title = "Faixa $index",
        artist = "<unknown>", album = "MinhasMusicas"
    )

    private fun list(name: String, tracks: List<Music>) = Playlist().apply {
        this.name = name
        playlist = ArrayList(tracks)
    }

    @Test fun legacyAlbumUriDoesNotDetermineTrackCover() {
        val old = Gson().fromJson(
            """{"id":"1","path":"/Music/1.mp3","title":"Faixa 1","artist":"<unknown>",
                "album":"MinhasMusicas","artUri":"content://media/external/audio/albumart/2"}""",
            Music::class.java
        )
        val cover = Cover(listOf(old))
        assertEquals(Cover(listOf(song(1))), cover)
        assertNotEquals(cover, Cover(listOf(song(2))))
        assertNotEquals(cover, Cover(listOf(old.copy(modifiedAt = 10L))))
    }

    @Test fun smallPlaylistsSnapshotTheirOwnSongsEvenAfterClear() {
        val songs = (1..3).map(::song)
        val playlist = list("Viagem", songs)
        val original = playlist.cover()
        playlist.playlist.clear()
        assertEquals(songs, original.tracks)
        assertTrue(playlist.cover().tracks.isEmpty())
        assertNotEquals(playlist.cover(), list("Treino", emptyList()).cover())
    }

    @Test fun largePlaylistsWithTheSameStartIncludeTheirOwnLaterTracks() {
        val playlist = list("Viagem", (1..10).map(::song))
        val original = playlist.cover()
        assertEquals(listOf(1, 4, 7, 10).map(::song), original.tracks)
        playlist.playlist[9] = song(11)
        assertNotEquals(original, playlist.cover())
    }

    @Test fun artistUsesTagsThenTitleWithoutShowingGenericFolder() {
        val song = song(1)
        assertEquals("Artista desconhecido", song.displayArtist)
        val withTitle = song.copy(title = "Audioslave - Like a Stone")
        assertEquals("Audioslave", withTitle.displayArtist)
        assertEquals("Cover", withTitle.copy(artist = "Cover").displayArtist)
    }
}
