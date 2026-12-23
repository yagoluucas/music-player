package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueEditingTest {
    private fun track(id: String) = Music(id, "Mesmo título", "", "", path = id)
    private val a = track("a")
    private val b = track("b")
    private val c = track("c")
    private val x = track("x")

    @Test fun firstInsertionKeepsBothThePastAndTheUpcomingQueue() {
        val tracks = mutableListOf(a, b, c)
        tracks.enqueue(x, current = 1, next = true)
        assertEquals(listOf(a, b, x, c), tracks)
        tracks.enqueue(a, current = 1, next = false)
        assertEquals(listOf(a, b, x, c, a), tracks)
    }

    @Test fun firstAppendKeepsTheWholePlaylist() {
        val tracks = mutableListOf(a, b, c)
        tracks.enqueue(x, current = 0, next = false)
        assertEquals(listOf(a, b, c, x), tracks)
    }

    @Test fun noRepeatMovesExistingTrackInsteadOfLeavingBehindADuplicate() {
        val tracks = mutableListOf(a, b, c)
        assertEquals(0, tracks.enqueue(c, current = 0, next = true, unique = true))
        assertEquals(listOf(a, c, b), tracks)
        assertEquals(0, tracks.enqueue(a, current = 1, next = false, unique = true))
        assertEquals(listOf(c, b, a), tracks)
    }

    @Test fun movingAnItemAcrossCurrentFollowsTheSameOccurrence() {
        val tracks = mutableListOf(a, b, a, c)
        assertEquals(1, tracks.moveTrack(from = 0, to = 3, current = 2))
        assertEquals(listOf(b, a, c, a), tracks)
        assertEquals(2, tracks.moveTrack(from = 3, to = 0, current = 1))
        assertEquals(0, tracks.moveTrack(from = 2, to = 0, current = 2))
        assertEquals(listOf(a, a, b, c), tracks)
    }

    @Test fun reorderingPreservesInaccessibleFilesAndDuplicatePositions() {
        val saved = mutableListOf(a, x, b, a, x, c)
        val visible = mutableListOf(a, b, a, c)
        val available = setOf(a.id, b.id, c.id)
        assertEquals(true, saved.moveVisibleTrack(visible, available, 3, 0))
        assertEquals(listOf(c, a, b, a), visible)
        assertEquals(listOf(c, x, a, b, x, a), saved)
        assertEquals(true, saved.moveVisibleTrack(visible, available, 1, 2))
        assertEquals(listOf(c, x, b, a, x, a), saved)
    }

    @Test fun staleVisibleListDoesNotOverwriteTheSavedPlaylist() {
        val saved = mutableListOf(a, x, b)
        val visible = mutableListOf(a, c)
        assertEquals(false, saved.moveVisibleTrack(visible, setOf(a.id, b.id), 0, 1))
        assertEquals(listOf(a, x, b), saved)
        assertEquals(listOf(a, c), visible)
    }
}
