package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeDownloadTest {
    @Test fun retriesOnlyForArtworkErrors() {
        assertTrue(isThumbnailFailure("ERROR: Postprocessing: Failed to embed thumbnail"))
        assertFalse(isThumbnailFailure("WARNING: skipping thumbnail\nERROR: Sign in to confirm"))
        assertFalse(isThumbnailFailure("ERROR: HTTP Error 429"))
    }

    @Test fun separatesVideoAndPlaylistFromSharedLink() {
        val link = requireNotNull(YouTubeLink.parse(
            " https://music.youtube.com/watch?v=ab12-CD345_&list=PL_ABC-12&index=14&si=tracking "
        ))
        assertEquals("https://www.youtube.com/watch?v=ab12-CD345_", link.url(false))
        assertEquals("https://www.youtube.com/playlist?list=PL_ABC-12", link.url(true))
    }

    @Test fun supportPlaylistWithoutVideo() {
        val link = requireNotNull(YouTubeLink.parse("youtube.com/playlist?list=PL1234"))
        assertNull(link.url(false))
        assertEquals("PL1234", link.playlistId)
    }

    @Test fun acceptsShortMobileAndMusicLinks() {
        listOf("https://youtu.be/", "www.youtube.com/shorts/", "m.youtube.com/watch?v=",
            "https://music.youtube.com/watch?v=", "www.youtube.com/embed/").forEach {
            val link = requireNotNull(YouTubeLink.parse(it + "abcdefghijk"))
            assertEquals("abcdefghijk", link.videoId)
            assertNull(link.playlistId)
        }
    }

    @Test fun rejectsUnknownHostsAndUnsupportedInput() {
        listOf("", "not a link", "--version", "file:///tmp/file",
            "youtube.com.evil.test/watch?v=abcdefghijk", "https://youtube.com@example.org/watch?v=abcdefghijk",
            "https://www.youtube.com/watch?v=invalid", "https://www.youtube.com/watch?v=abcdefghi/j",
            "https://youtube.com/redirect?list=PL111", "http:youtube.com://watch?v=abcdefghijk"
        ).forEach { assertNull(it, YouTubeLink.parse(it)) }
    }

    @Test fun validatesAndDeduplicatesOnlySelectedIds() {
        val selection = listOf("0123456789_", "NA", "0123456789_", "", "https://example.org",
            "--version", "0123456789_&list=PL123", "-9876543210")
        assertEquals(listOf("0123456789_", "-9876543210"), selectedVideoIds(selection))
    }

    @Test fun keepsOnlyYoutubeCookies() {
        val cookies = "# Netscape HTTP Cookie File\r\n" +
            "#HttpOnly_.youtube.com\tTRUE\t/\tTRUE\t0\tTEST\tfake\r\n" +
            "www.youtube.com\tFALSE\t/\tTRUE\t\tOK\tplaceholder\r\n" +
            "notyoutube.com\tFALSE\t/\tFALSE\t0\tIGNORE\tignore"
        val safe = readYouTubeCookies(cookies.byteInputStream())
        assertTrue(safe.contains("TEST"))
        assertTrue(safe.contains("OK"))
        assertFalse(safe.contains("IGNORE"))
    }

    @Test fun refusesMalformedOrOversizedSessionFiles() {
        listOf("", "{}", "# Netscape HTTP Cookie File\nbroken", "x".repeat(524289)).forEach {
            assertThrows(IllegalArgumentException::class.java) { readYouTubeCookies(it.byteInputStream()) }
        }
    }

    @Test fun progressIsReadOnlyFromTheStructuredTemplate() {
        assertEquals(3, downloadPercent("bytes:  3.9%"))
        assertEquals(100, downloadPercent("bytes:100.0%"))
        assertNull(downloadPercent("bytes:123%"))
        assertNull(downloadPercent("bytes:Unknown"))
        assertNull(downloadPercent("[youtube] Example 99%"))
    }

    @Test fun separatesFailuresFromPreviouslySavedTracks() {
        val partial = downloadSummary(5, saved = 2, skipped = 1, lastError = "Indisponível")
        assertTrue(partial.error)
        assertTrue(partial.message.contains("3 de 5"))
        assertTrue(partial.message.contains("Indisponível"))
        assertFalse(downloadSummary(1, 0, 1, null).error)
        assertTrue(downloadSummary(1, 0, 0, "Falha").error)
    }

    @Test fun errorsDoNotEchoExternalData() {
        val message = downloadError("ERROR: Sign in to confirm - http://example.org/private")
        assertTrue("sessão" in message)
        assertFalse("example.org" in message)
    }
}
