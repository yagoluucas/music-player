package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ShuffleTest {
    private fun track(id: String) = Music(id, "Mesmo título", "", "", path = id)
    private val a = track("1")
    private val b = track("2")
    private val c = track("old:versao")
    private val tracks = listOf(a, b, c)
    private val stop = RepeatMode.STOP

    @Test fun cycleIsDistinctByIdAndResumesBeforeRepeating() {
        val plan = planShuffle(tracks + a, ShuffleMode.CYCLE, heard = setOf(b.id, "deleted"), random = Random(1))
        assertEquals(1, plan.index)
        assertEquals(b, plan.tracks[0])
        assertEquals(setOf(a, c), plan.tracks.drop(plan.index).toSet())
        assertEquals(3, plan.tracks.size)
        assertFalse(plan.reset)
    }

    @Test fun explicitShuffleStartsAnotherCycleOnlyAfterAllIdsHavePlayed() {
        val plan = planShuffle(tracks, ShuffleMode.CYCLE, heard = tracks.map { it.id }.toSet())
        assertTrue(plan.reset)
        assertEquals(0, plan.index)
        assertEquals(tracks.toSet(), plan.tracks.toSet())
    }

    @Test fun noRepeatSurvivesPreviousAndOutOfOrderSelection() {
        assertEquals(2, queueStep(tracks, 0, true, stop, setOf(a.id, b.id)))
        assertEquals(1, queueStep(tracks, 2, true, stop, setOf(a.id, c.id)))
        assertNull(queueStep(tracks, 0, true, stop, setOf(a.id, b.id, c.id)))
        assertNull(queueStep(listOf(a), 0, true, stop, emptySet()))
    }

    @Test fun recentlyPlayedTracksGoLastWithoutRemovingAnyOccurrences() {
        val plan = planShuffle(tracks + b, ShuffleMode.LESS_RECENT, recent = listOf(a.id, c.id))
        assertEquals(listOf(b, b, c, a), plan.tracks)
    }

    @Test fun normalShuffleAndManualSkipRetainDuplicatesAndLoopByDefault() {
        val plan = planShuffle(tracks + a, ShuffleMode.NORMAL)
        assertEquals(2, plan.tracks.count { it == a })
        assertEquals(0, queueStep(tracks, 2, true, RepeatMode.QUEUE, null))
        assertEquals(2, queueStep(tracks, 0, false, RepeatMode.ONE, null))
        assertNull(queueStep(tracks, 2, true, stop, null))
        assertNull(queueStep(tracks, 0, false, stop, null))
    }

    @Test fun pausedSkipStartsANewOccurrenceEvenForTheSameRecording() {
        val queue = listOf(a, a, b)
        assertEquals(PausedStep(1, false, true), pausedStep(0, queueStep(queue, 0, true, stop, null), true))
        assertEquals(PausedStep(0, false, true), pausedStep(1, queueStep(queue, 1, false, stop, null), false))
        val wrap = queueStep(listOf(a), 0, true, RepeatMode.QUEUE, null)
        assertTrue(pausedStep(0, wrap, true).newOccurrence)
    }

    @Test fun pausedTransportAtBoundaryDoesNotInventANewPlay() {
        assertEquals(PausedStep(0, false, false), pausedStep(0, null, false))
        assertEquals(PausedStep(2, true, false), pausedStep(2, null, true))
    }

    @Test fun cyclesAreIndependentBetweenCollections() {
        val keys = listOf(cycleScope("MainActivity", null), cycleScope("FavouriteShuffle", null),
            cycleScope("PlaylistDetailsShuffle", "Treino"), cycleScope("PlaylistDetailsShuffle", "Sono"))
        assertEquals(4, keys.distinct().size)
    }
}
