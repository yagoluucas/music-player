package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryDownloadsTest {
    private fun track(id: String) = Music(id, "Faixa $id", "", "", path = "content://media/$id")

    @Test fun restoresCurrentPathsAndPreservesPlaylistOrder() {
        val owned = listOf(track("19"), track("8")).associateBy(Music::id)
        val saved = listOf(track("44"), track("8").copy(path = "/old/track.m4a"), track("19"))
        assertEquals(listOf(track("8"), track("19")), saved.downloadedOnly(owned))
        assertEquals(3, saved.size)
    }

    @Test fun rejectsUnrelatedAndMissingTracksWithoutErasingSavedList() {
        val saved = listOf(track("content://telegram/7"), track("2"))
        assertEquals(emptyList<Music>(), saved.downloadedOnly(mapOf("7" to track("7"))))
        assertEquals(emptyList<Music>(), saved.downloadedOnly(emptyMap()))
        assertEquals(2, saved.size)
    }
}
