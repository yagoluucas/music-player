package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistSelectionTest {
    private val first = PlaylistTrack("abcdefghijk", "Um", 90L, null)
    private val second = PlaylistTrack("0123456789a", "Dois", null, null)
    private val third = PlaylistTrack("_9876543210", "Três", 120L, null)
    private val hidden = PlaylistTrack("never123456", "Privado", null, null, available = false)

    @Test fun startsWithAllPlayableRowsAndOnlySubmitsCheckedRowsInPlaylistOrder() {
        val selection = PlaylistSelection(listOf(first, second, hidden, third))
        assertTrue(selection.allSelected)
        assertEquals(3, selection.count)
        assertFalse(selection.isSelected(2))
        selection.toggle(1)
        selection.toggle(2)
        assertEquals(2, selection.count)
        assertEquals(listOf(first.id, third.id), selection.downloadIds())
    }

    @Test fun clearingAndReselectingNeverAddsPrivateEntries() {
        val selection = PlaylistSelection(listOf(first, hidden, second))
        selection.toggleAll()
        assertEquals(0, selection.count)
        assertTrue(selection.downloadIds().isEmpty())
        selection.toggle(2)
        val queued = selection.downloadIds()
        selection.toggleAll()
        assertEquals(listOf(second.id), queued)
        assertEquals(listOf(first.id, second.id), selection.downloadIds())
    }

    @Test fun duplicateRowsToggleIndependentlyButDownloadOnlyOnce() {
        val selection = PlaylistSelection(listOf(first, second, first))
        assertEquals(listOf(first.id, second.id), selection.downloadIds())
        selection.toggle(0)
        assertEquals(listOf(second.id, first.id), selection.downloadIds())
        selection.toggle(2)
        assertEquals(listOf(second.id), selection.downloadIds())
    }

    @Test fun unavailableOnlyPlaylistHasNoDownload() {
        val selection = PlaylistSelection(listOf(hidden))
        selection.toggleAll()
        assertEquals(0, selection.count)
        assertTrue(selection.downloadIds().isEmpty())
    }
}
