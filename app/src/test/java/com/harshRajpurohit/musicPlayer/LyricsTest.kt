package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsTest {
    private val track = Music("5", "A Banda - Uma Canção (Official Video) [HD]", "MinhasMusicas",
        "<unknown>", 120_000, "content://media/5", fileSize = 7_000_000L)

    @Test fun parsesUnsortedChorusesWordTagsFractionsAndMetadata() {
        val text = "\uFEFF[ar:Banda]\r\n[00:12.34][00:22.4] <00:12.35>Refrão\n" +
            "[00:02.003] Início\n[00:11] Ponte\n[00:12.34] duplicada\n[00:55.00]\n" +
            "[00:67] Inválida\n[foo] X\n[01:02:50] Fim"
        assertEquals(listOf(
            LyricLine(2_003, "Início"), LyricLine(11_000, "Ponte"),
            LyricLine(12_340, "Refrão"), LyricLine(22_400, "Refrão"),
            LyricLine(62_500, "Fim")
        ), parseLrc(text))
    }

    @Test fun appliesFileAndUserOffsetsAndHandlesSeekingBackwards() {
        val lyrics = LyricsResult.Synced(parseLrc("[offset:+200]\n[00:02] A\n[00:05] B"))
        assertEquals(1_800L, lyrics.lines.first().timeMs)
        assertEquals(-1, lyrics.indexAt(1_799))
        assertEquals(0, lyrics.indexAt(1_800))
        assertEquals(1, lyrics.indexAt(40_000))
        assertEquals(0, lyrics.indexAt(4_800, 500))
        assertEquals(1, lyrics.indexAt(5_300, 500))
        assertEquals(0, lyrics.indexAt(1_300, -500))
        assertEquals(200L, parseLrc("[offset:-200]\n[00:00] Olá").single().timeMs)
    }

    @Test fun cleansVideoTagsWithoutLosingThePerformance() {
        val query = LyricsQuery("Uma Canção", "A Banda", 120_000)
        assertEquals(query, LyricsQuery.from(track))
        assertEquals(query, LyricsQuery.from(track.copy(title = "Uma Canção", artist = "A Banda - Topic")))
        assertEquals(query, LyricsQuery.from(track.copy(title = "Uma Canção - A Banda", artist = "A BandaVEVO")))
        assertEquals("Uma Canção (Ao Vivo)", LyricsQuery.from(
            track.copy(title = "A Banda – Uma Canção (Ao Vivo) [Clipe Oficial]"))?.title)
        assertNull(LyricsQuery.from(track.copy(title = "Só o nome")))
    }

    @Test fun selectsTheRightRecordingAndFallsBackToPlainText() {
        val original = LyricsRecord("A Banda", "Uma Cancao", 121.0, plainLyrics = "Verso")
        val studio = original.copy(syncedLyrics = "[00:11] Verso")
        val others = listOf(studio.copy(duration = 130.0), studio.copy(artistName = "Outra Banda"),
            studio.copy(trackName = "Uma Canção (ao vivo)"), studio.copy(duration = null))
        val query = LyricsQuery.from(track)!!
        assertNull(query.bestMatch(others))
        assertEquals(studio, query.bestMatch(others + original + studio))
        assertEquals(LyricsResult.Plain("Verso"), original.copy(syncedLyrics = "bad").result())
        assertEquals(LyricsResult.Instrumental, original.copy(instrumental = true).result())
        assertEquals(LyricsResult.NotFound, LyricsRecord(syncedLyrics = "[00:01]  ").result())
    }

    @Test fun sameDownloadBeforeAndAfterMediaScanHasOneCacheAndOffsetKey() {
        val temp = track.copy(id = "12345", album = "", title = "A Banda - Uma Canção", path = "",
            duration = 120_002, modifiedAt = 0)
        assertEquals(temp.lyricsKey(), track.lyricsKey())
        val indexed = track.copy(title = "Uma Canção", artist = "A Banda - Topic")
        assertEquals(temp.lyricsKey(), indexed.lyricsKey())
        assertNotEquals(temp.lyricsKey(), indexed.copy(artist = "Outro cantor").lyricsKey())
        assertNotEquals(temp.lyricsKey(), track.copy(fileSize = track.fileSize + 1).lyricsKey())
        assertNotEquals(temp.lyricsKey(), track.copy(title = "Outra canção").lyricsKey())
    }
}
