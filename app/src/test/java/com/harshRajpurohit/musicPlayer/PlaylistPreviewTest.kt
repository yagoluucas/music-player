package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistPreviewTest {
    @Test fun preservesSeedForRadioButStillAllowsSingleTrack() {
        val link = requireNotNull(YouTubeLink.parse(
            "https://music.youtube.com/watch?v=abcd12345_-&list=RDMM&si=tracking"
        ))
        assertTrue(link.isMix)
        assertEquals("https://www.youtube.com/watch?v=abcd12345_-&list=RDMM&start_radio=1", link.url(true))
        assertEquals("https://www.youtube.com/watch?v=abcd12345_-", link.url(false))
        val radio = YouTubeLink.parse("youtube.com/playlist?list=RDAMVMabcd12345_-")
        assertEquals("https://www.youtube.com/watch?v=abcd12345_-&list=RDAMVMabcd12345_-&start_radio=1",
            radio?.url(true))
    }

    @Test fun treatsCuratedMusicPlaylistsAndAlbumsAsFinite() {
        val music = "https://music.youtube.com"
        val curated = requireNotNull(YouTubeLink.parse("$music/playlist?list=RDCLAK5uy_hello"))
        assertFalse(curated.isMix)
        assertEquals("https://www.youtube.com/playlist?list=RDCLAK5uy_hello", curated.url(true))
        assertEquals("https://www.youtube.com/playlist?list=PLab-c",
            YouTubeLink.parse("$music/browse/VLPLab-c")?.url(true))
        assertEquals("$music/browse/MPREb_ABC123",
            YouTubeLink.parse("$music/browse/MPREb_ABC123?si=foo")?.url(true))
        assertNull(YouTubeLink.parse("$music/browse/UC123"))
        assertNull(YouTubeLink.parse("$music/browse/VLPLfoo/bar"))
    }

    @Test fun decodesSharedPlaylistParametersWithoutAcceptingRedirects() {
        assertEquals("PL_A-12", YouTubeLink.parse("youtu.be/abcd12345_-?t=10&amp;list=PL%5FA%2D12")?.playlistId)
        assertNull(YouTubeLink.parse("https://youtube.com/playlist?list=PLabc%26v%3Dabcd12345_-"))
        assertNull(YouTubeLink.parse("https://youtube.com/playlist?list=PL%2"))
    }

    @Test fun usesOnlyTrustedThumbnailHostAndHandlesEscapedTitles() {
        val row = """{"id":"abcd12345_-","playlist_index":1,"title":"Lua \"azul\" — mar","duration":147.3,"thumbnail":"https://example.org/anything"}"""
        assertEquals(
            PlaylistTrack("abcd12345_-", "Lua \"azul\" — mar", 147L,
                "https://i.ytimg.com/vi/abcd12345_-/mqdefault.jpg"),
            playlistTrack(row)
        )
    }

    @Test fun keepsDuplicatePositionsUntilDownloadAndAcceptsMissingDuration() {
        val rows = listOf(
            """{"id":"abcd12345_-","playlist_index":1,"title":"A"}""",
            """{"id":"abcd12345_-","playlist_index":2,"title":"A","duration":"NA"}"""
        ).mapNotNull(::playlistTrack)
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.durationSeconds == null && it.available })
        assertEquals(listOf("abcd12345_-"), selectedVideoIds(rows.map { it.id }))
    }

    @Test fun hiddenPrivateAndLiveEntriesStayInPreviewButAreNotSelectable() {
        listOf(
            """{"id":"abcd12345_-","playlist_index":1}""",
            """{"id":"abcd12345_-","playlist_index":2,"title":"[Deleted video]"}""",
            """{"id":"abcd12345_-","playlist_index":3,"title":"A","availability":"private"}""",
            """{"id":"abcd12345_-","playlist_index":4,"title":"A","live_status":"is_live"}""",
            """{"id":"abcd12345_-","playlist_index":5,"title":"A","live_status":"is_upcoming"}"""
        ).forEach {
            val item = requireNotNull(playlistTrack(it))
            assertFalse(item.available)
            assertNull(item.thumbnailUrl)
            assertTrue(item.title.isNotBlank())
        }
    }

    @Test fun ignoresInvalidIdsLogsAndYoutubeFallbackToSingleVideo() {
        listOf("warning", "{", "[]", "{}", """{"id":"bad","playlist_index":1}""",
            """{"id":"abcd12345_-","title":"Track"}""",
            """{"id":"abcd12345_-","title":"Track","playlist_index":null}""",
            """{"id":"toolong123456","playlist_index":1}"""
        ).forEach { assertNull(it, playlistTrack(it)) }
    }

    @Test fun privateOrNonexistentPlaylistExplainsBothPossibilitiesWithoutEchoingRawData() {
        val message = playlistError("ERROR: The playlist does not exist. example.org/sensitive", false)
        assertTrue("privada" in message && "sessão" in message)
        assertFalse("example.org" in message)
        assertTrue("mix" in playlistError("Unable to recognize playlist", true))
        assertTrue("conexão" in playlistError("getaddrinfo failed", true))
        assertTrue("limitou" in playlistError("HTTP Error 429", false))
    }
}
