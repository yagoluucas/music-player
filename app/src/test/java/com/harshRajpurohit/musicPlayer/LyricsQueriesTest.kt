package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsQueriesTest {
    private val track = Music("1", "Sol", "Álbum", "A Banda", 120_000L, "path")

    @Test fun stripsOnlyRecognizableLabelsAtTheEdges() {
        val cases = listOf(
            "[Legendado] A Banda - Sol (Ao Vivo)" to "A Banda - Sol (Ao Vivo)",
            "Sol (Ao Vivo) [Legendado]" to "Sol (Ao Vivo)",
            "Sol (Legendado) [HD]" to "Sol",
            "Sol [HD] (Legendado)" to "Sol",
            "Sol [Legendado PT-BR]" to "Sol",
            "Sol (Legendada)" to "Sol",
            "Sol [LEGENDADO] (Tradução) [Clipe Oficial]" to "Sol",
            "Legendado - Sol (Acústico)" to "Sol (Acústico)",
            "TRADUÇÃO: Sol (Remix)" to "Sol (Remix)",
            "Sol | Legendado" to "Sol",
            "Sol — Legendado" to "Sol",
            "Um Amor Legendado" to "Um Amor Legendado",
            "Tradução de um Sonho" to "Tradução de um Sonho",
            "Ao Vivo em São Paulo" to "Ao Vivo em São Paulo",
            "[Legendado]" to "[Legendado]",
            "( Legendado ) - Sol" to "Sol",
            "Sol – [ Legendado ]" to "Sol",
            "Sol (Ao Vivo) [Legendado] [HD]" to "Sol (Ao Vivo)",
            "Minha [Tradução] Favorita" to "Minha [Tradução] Favorita",
            "Sol (Legendado ao Vivo)" to "Sol (Legendado ao Vivo)",
            "A Banda – Uma Canção (Ao Vivo) [Clipe Oficial]" to "A Banda – Uma Canção (Ao Vivo)",
            "Sol — Legendado ptbr" to "Sol",
            "Sol (Legendado]" to "Sol (Legendado]",
            "Legendado" to "Legendado"
        )
        for ((title, expected) in cases) assertEquals(title, expected, title.withoutVideoLabels())
    }

    @Test fun splitsCleanArtistAndKeepsVersionUntilManualChoice() {
        val downloaded = track.copy(title = "[Legendado] A Banda - Sol (Ao Vivo)", artist = "<unknown>")
        assertEquals(listOf(LyricsQuery("Sol (Ao Vivo)", "A Banda", 120_000L)), downloaded.lyricQueries())
        assertEquals("Sol", downloaded.lyricQueries().single().title.baseSongTitle())
        assertEquals("Sol", "Sol - Acústico".baseSongTitle())
        assertEquals("Ao Vivo", "Ao Vivo".baseSongTitle())
        assertEquals(listOf(LyricsQuery("Sol - Acústico", "A Banda", 120_000L)),
            track.copy(title = "Sol - Acústico").lyricQueries())
        assertEquals(1, track.copy(title = "Sol [HD]").lyricQueries().size)
        assertNull(LyricsQuery.validated("https://example.org", "A Banda", 100_000L))
        assertNull(LyricsQuery.validated("Sol", "<unknown>", 100_000L))
    }

    @Test fun automaticLookupsNeverLoosenVersionOrDuration() {
        val queries = track.copy(title = "Sol (Ao Vivo) [Legendado]").lyricQueries()
        assertEquals(listOf("Sol (Ao Vivo) [Legendado]", "Sol (Ao Vivo)"), queries.map { it.title })
        val studio = LyricsRecord("A Banda", "Sol", 120.0, syncedLyrics = "[00:02] Verso")
        val live = studio.copy(trackName = "Sol - Ao vivo", duration = 122.5)
        assertNull(queries.last().bestMatch(listOf(studio, live.copy(duration = 122.501))))
        assertEquals(live, queries.last().bestMatch(listOf(studio, live)))
        assertEquals(LyricsResult.Plain("Verso"), studio.asPlainChoice()?.result())
    }

    @Test fun networkModesKeepBackgroundLookupsOptional() {
        assertFalse(LyricMode.OFFLINE.allows(prefetch = false))
        assertFalse(LyricMode.OFFLINE.allows(prefetch = true))
        assertTrue(LyricMode.WHEN_OPENED.allows(prefetch = false))
        assertFalse(LyricMode.WHEN_OPENED.allows(prefetch = true))
        assertTrue(LyricMode.AUTOMATIC.allows(prefetch = true))
        assertTrue(LyricMode.AUTOMATIC.allows(prefetch = false))
    }
}
