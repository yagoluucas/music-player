package com.harshRajpurohit.musicPlayer

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LyricsSearchTest {
    @get:Rule val folder = TemporaryFolder()
    private val track = Music("1", "Sol", "Álbum", "Banda", 60_000L, "path")
    private val timed = LyricsResult.Synced(listOf(
        LyricLine(0, "♫"), LyricLine(2_000, "Meu coração!"), LyricLine(10_000, "É seu, amor")
    ))

    @Test fun ignoresCasePunctuationAndDiacriticsAndSeeksToFirstLineWithOffset() = runBlocking {
        val index = LyricsSearch()
        val hits = index.find(listOf(track), "  CORACAO e SEU ", { timed }, { -500 })
        assertEquals(listOf(LyricsHit(track, "Meu coração!", 1500)), hits)
        val cached = index.find(listOf(track), "é seu", { error("should reuse index") }, { 500 })
        assertEquals(listOf(LyricsHit(track, "É seu, amor", 10_500)), cached)
        val negative = index.find(listOf(track), "meu", { timed }, { -5000 })
        assertEquals(0, negative.single().positionMs)
    }

    @Test fun readsOnlyLocalDownloadsAndHonorsManualChoice() = runBlocking {
        val store = LyricsStore(Lrclib { error("never query the network") })
        val other = track.copy(id = "2", title = "Outra")
        val missing = track.copy(id = "3", title = "Sem letra")
        val manual = LyricsRecord("Banda", "Sol", 90.0, syncedLyrics = "[00:15] Um coração")
        assertTrue(store.choose(folder.root, track, manual))
        File(folder.root, other.lyricsKey() + ".json").writeText("""{"plainLyrics":"Meu coração"}""")
        File(folder.root, missing.lyricsKey() + ".json").writeText("{")
        val hits = LyricsSearch().find(
            listOf(missing, track), "coracao", { store.cached(folder.root, it) }, { error("no offset") }
        )
        assertEquals(listOf(LyricsHit(track, "Um coração", null)), hits)
    }

    @Test fun emptyTermAndInstrumentalDoNotMatch() = runBlocking {
        val index = LyricsSearch()
        assertTrue(index.find(listOf(track), "?!", { error("no query") }, { 0 }).isEmpty())
        assertTrue(index.find(listOf(track), "sol", { LyricsResult.Instrumental }, { 0 }).isEmpty())
    }
}
