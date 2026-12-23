package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedYouTubeLinkTest {
    private val video = "https://www.youtube.com/watch?v=ab12-CD345_"

    @Test fun extractsOnlyTheCanonicalUrlFromSharedText() {
        listOf(
            "Assista no YouTube\nhttps://youtu.be/ab12-CD345_?si=tracking&t=43",
            "Ouça (https://music.youtube.com/watch?v=ab12-CD345_).",
            "<https://m.youtube.com/shorts/ab12-CD345_>",
            "Uma música “youtube.com/watch?v=ab12-CD345_” no YouTube",
            "https://example.org\tHTTP://YOUTU.BE/ab12-CD345_",
            "youtu.be/ab12-CD345_ https://youtu.be/abcdefghijk"
        ).forEach { assertEquals(it, video, YouTubeLink.sharedUrl(it)) }
    }

    @Test fun preservesChoiceBetweenVideoAndPlaylist() {
        val shared = "Confira https://youtu.be/ab12-CD345_?si=x&amp;list=PL%5F123&index=5"
        val url = requireNotNull(YouTubeLink.sharedUrl(shared))
        assertEquals("$video&list=PL_123", url)
        val parsed = requireNotNull(YouTubeLink.parse(url))
        assertEquals(video, parsed.url(false))
        assertEquals("https://www.youtube.com/playlist?list=PL_123", parsed.url(true))
    }

    @Test fun keepsPlaylistsAlbumsAndRadioListsInPlaylistMode() {
        listOf(
            "https://music.youtube.com/browse/VLPL_123" to "PL_123",
            "Minha lista\nhttps://youtube.com/playlist?list=RDAMVMab12-CD345_&si=a" to "RDAMVMab12-CD345_",
            "https://music.youtube.com/browse/MPREb_ABC123?si=x" to "MPREb_ABC123"
        ).forEach { (raw, id) ->
            val url = requireNotNull(YouTubeLink.sharedUrl(raw))
            assertEquals(YouTubeLink(null, id), YouTubeLink.parse(url))
        }
    }

    @Test fun refusesNonYoutubeInputRedirectsAndOversizedShares() {
        listOf(
            null, "", "YouTube", "https://youtube.com",
            "https://example.org/?next=$video",
            "https://www.youtube.com.evil.test/watch?v=ab12-CD345_",
            "https://www.youtube.com@evil.test/watch?v=ab12-CD345_",
            "https://www.youtube.com:8888/watch?v=ab12-CD345_",
            "file://youtube.com/watch?v=ab12-CD345_",
            "content://youtu.be/ab12-CD345_",
            "https://youtube.com/playlist?list=%",
            "a".repeat(16_384) + " $video"
        ).forEach { assertNull(YouTubeLink.sharedUrl(it)) }
    }
}
