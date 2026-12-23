package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackStoreTest {
    private fun track(id: String) = Music(id, "Mesmo título", "", "", 90_000, "content://media/$id")
    private val a = track("1")
    private val b = track("2")
    private val c = track("old:Faixa%2C%201.m4a")
    private val library = listOf(a, b, c).associateBy(Music::id)
    private val saved = SavedPlayback(
        listOf(c.id, b.id, a.id, b.id), index = 3, positionMs = 42_123,
        manualQueue = true, shuffled = false, repeat = true
    )

    @Test fun preservesDuplicateOccurrenceAndMillisecondOffset() {
        val restored = saved.restore(library)!!
        assertEquals(listOf(c, b, a, b), restored.tracks)
        assertEquals(3, restored.index)
        assertEquals(42_123, restored.positionMs)
    }

    @Test fun shuffleRestoresItsExactOrderAndUsesFreshMetadata() {
        val updated = b.copy(title = "Título corrigido", path = "content://media/newPath")
        val shuffled = saved.copy(ids = listOf(c.id, a.id, b.id), index = 2, manualQueue = false, shuffled = true)
        val restored = shuffled.restore(library + (b.id to updated))!!
        assertEquals(listOf(c, a, updated), restored.tracks)
        assertEquals(2, restored.index)
        assertEquals(42_123, restored.positionMs)
    }

    @Test fun missingSongsBeforeCurrentDoNotResetProgress() {
        val restored = saved.restore(library - a.id - c.id)!!
        assertEquals(listOf(b, b), restored.tracks)
        assertEquals(1, restored.index)
        assertEquals(42_123, restored.positionMs)
    }

    @Test fun deletedCurrentMovesToNextWithoutCarryingItsPosition() {
        val restored = saved.copy(index = 1).restore(library - b.id)!!
        assertEquals(listOf(c, a), restored.tracks)
        assertEquals(1, restored.index)
        assertEquals(0, restored.positionMs)
    }

    @Test fun deletedLastSongWrapsToFirstAvailable() {
        val restored = saved.restore(library - b.id)!!
        assertEquals(c, restored.tracks[restored.index])
        assertEquals(0, restored.positionMs)
    }

    @Test fun restoredCycleNeverAutoSelectsAnAlreadyHeardRecordingAfterDeletion() {
        val cycle = saved.copy(index = 1, repeat = false, cycle = "library", shuffled = true)
        assertEquals(RepeatMode.STOP, cycle.repeatMode)
        assertEquals(1, cycle.restore(library - b.id, setOf(c.id))!!.index)
        assertNull(cycle.restore(library - b.id, setOf(a.id, c.id)))
    }

    @Test fun existingPlaybackSettingsRetainTheirSemantics() {
        assertEquals(RepeatMode.ONE, saved.repeatMode)
        assertEquals(RepeatMode.QUEUE, saved.copy(repeat = false).repeatMode)
        assertEquals(RepeatMode.STOP, saved.copy(repeat = false, stopAtEnd = true).repeatMode)
    }

    @Test fun emptyOrInvalidRecordsDoNotProduceAPlayer() {
        assertNull(saved.restore(emptyMap()))
        assertNull(saved.copy(ids = emptyList()).restore(library))
        assertNull(saved.copy(index = -1).restore(library))
        assertNull(saved.copy(index = saved.ids.size).restore(library))
    }

    @Test fun offsetOutsideTheTrackIsResetButUnknownDurationIsDeferredToTheDecoder() {
        assertEquals(0, saved.copy(positionMs = -1).restore(library)!!.positionMs)
        assertEquals(0, saved.copy(positionMs = 90_000).restore(library)!!.positionMs)
        assertEquals(0, saved.copy(positionMs = 92_000).restore(library)!!.positionMs)
        assertEquals(42_123, saved.restore(library + (b.id to b.copy(duration = 0)))!!.positionMs)
    }
}
