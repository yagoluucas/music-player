package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackDeletionTest {
    private fun track(id: String) = Music(id, "Mesmo título", "Álbum", "Artista", path = "content://media/$id")
    private val a = track("1")
    private val b = track("2")
    private val c = track("3")

    @Test fun removesAllCopiesAndMaintainsTheCurrentOccurrence() {
        val queue = queueAfterDeletion(listOf(a, b, c, a, b, a), 4, a.id)
        assertEquals(listOf(b, c, b), queue.tracks)
        assertEquals(2, queue.position)
    }

    @Test fun movesToNextSurvivingSongWhenCurrentIsDeleted() {
        val queue = queueAfterDeletion(listOf(a, b, b, c), 1, b.id)
        assertEquals(listOf(a, c), queue.tracks)
        assertEquals(c, queue.tracks[queue.position])
    }

    @Test fun wrapsAfterRemovingLastAndSupportsEmptyQueue() {
        val wrapped = queueAfterDeletion(listOf(a, b, c), 2, c.id)
        assertEquals(0, wrapped.position)
        assertEquals(a, wrapped.tracks[wrapped.position])
        val empty = queueAfterDeletion(listOf(a, a), 1, a.id)
        assertTrue(empty.tracks.isEmpty())
        assertEquals(0, empty.position)
    }

    @Test fun deletingTheLastTrackOnlyLoopsWhenAllowed() {
        val queue = queueAfterDeletion(listOf(a, b, c, c), 2, c.id)
        assertEquals(null, queue.nextIndex(RepeatMode.STOP, null))
        assertEquals(0, queue.nextIndex(RepeatMode.QUEUE, null))
        assertEquals(1, queue.nextIndex(RepeatMode.STOP, setOf(a.id)))
        assertEquals(null, queue.nextIndex(RepeatMode.STOP, setOf(a.id, b.id)))
        assertEquals(1, queueAfterDeletion(listOf(a, b, c), 1, b.id).nextIndex(RepeatMode.STOP, null))
    }

    @Test fun deletingAnUnqueuedTrackLeavesPositionAndOrderAlone() {
        val queue = queueAfterDeletion(listOf(c, a), 1, b.id)
        assertEquals(listOf(c, a), queue.tracks)
        assertEquals(1, queue.position)
    }

    @Test fun cleansAllPlaylistsAndFavouritesByIdRatherThanTitleOrOldPath() {
        val old = a.copy(path = "/old/song.m4a")
        val favourites = arrayListOf(old, b)
        val lists = listOf(
            Playlist().apply { playlist = arrayListOf(old, a) },
            Playlist().apply { playlist = arrayListOf(b, old, c) }
        )
        removeSavedTrack(a.id, favourites, lists)
        assertEquals(listOf(b), favourites)
        assertTrue(lists.first().playlist.isEmpty())
        assertEquals(listOf(b, c), lists.last().playlist)
    }
}
