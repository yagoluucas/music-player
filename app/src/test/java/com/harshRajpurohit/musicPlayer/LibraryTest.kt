package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryTest {
    private val tracks = listOf(
        Music("1", "Folha por Folha", "Jardim", "Lia dos Lagos", path = "/1.m4a"),
        Music("2", "Carta ao Sol", "Clareira", "Clara Vento", path = "/2.m4a")
    )

    @Test fun matchesTitleArtistOrAlbumWithoutChangingTheLibrary() {
        assertEquals(listOf(tracks[0]), filterSongs(tracks, " FOLHA "))
        assertEquals(listOf(tracks[1]), filterSongs(tracks, "vento"))
        assertEquals(listOf(tracks[1]), filterSongs(tracks, "clareira"))
        assertEquals(emptyList<Music>(), filterSongs(tracks, "outro"))
        assertEquals(tracks, filterSongs(tracks, ""))
    }

    @Test fun usesTheSameTimeFormatInTheListAndPlayer() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("3:02", formatDuration(182125))
        assertEquals("61:02", formatDuration(3662000))
    }
}
