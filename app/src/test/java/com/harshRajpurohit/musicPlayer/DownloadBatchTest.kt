package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadBatchTest {
    private val a = PlaylistTrack("abcdefghijk", "Carta ao Sol", 190, null)
    private val b = PlaylistTrack("0123456789a", "Carta ao Sol [Legendado]", 190, null)
    private val c = PlaylistTrack("_9876543210", "Carta ao Sol (Ao Vivo)", 192, null)
    private val hidden = PlaylistTrack("never123456", "Privado", null, null, available = false)
    private val local = listOf(a, b, c).mapIndexed { i, track ->
        track.id to Music("$i", track.title, "", "Clara", path = "content://media/$i")
    }.toMap()

    @Test fun similarTitlesNeverSuppressAnotherVideo() {
        val another = a.copy(id = "different12")
        val selection = PlaylistSelection(listOf(a, b, c, hidden, another), setOf(a.id), listOf(a.title))
        assertTrue(selection.saved(a))
        assertTrue(selection.similarTitle(b))
        assertTrue(selection.similarTitle(another))
        assertFalse(selection.saved(c))
        assertFalse(selection.similarTitle(c))
        assertEquals(listOf(b.id, c.id, another.id), selection.downloadIds())
        assertEquals(4, selection.count)
    }

    @Test fun downloadOnlyIsDefaultAndDoesNotCreatePlaylist() {
        val selection = PlaylistSelection(listOf(a, b, c), setOf(a.id))
        val library = MusicPlaylist()
        assertFalse(selection.createPlaylist)
        val batch = selection.batch()
        selection.toggleAll() // A frozen request does not track later UI changes.
        assertNull(batch.playlistName)
        assertEquals(listOf(a.id, b.id, c.id), batch.selectedIds)
        assertEquals(listOf(b.id, c.id), batch.toDownload)
        val result = batch.resolve(local)
        assertEquals(listOf("0", "1", "2"), result.ready.map { it.id })
        assertFalse(result.createIn(library))
        assertTrue(library.ref.isEmpty())
    }

    @Test fun onlyMissingVideoIsRetriedAndAllOriginalPositionsAreRestored() {
        val selection = PlaylistSelection(listOf(a, b, c, b, hidden, a), setOf(a.id))
        val batch = selection.batch("Treino")
        assertEquals(listOf(b.id, c.id), batch.toDownload)
        val failed = batch.resolve(local - b.id)
        assertEquals(listOf(b.id), failed.missing)
        assertEquals(listOf("0", "2", "0"), failed.ready.map { it.id })
        val library = MusicPlaylist()
        assertFalse(failed.createIn(library))
        val retry = failed.retry()
        assertEquals(listOf(b.id), retry.toDownload)
        assertTrue(retry.resolve(local).createIn(library))
        val created = library.ref.single()
        assertEquals("Treino", created.name)
        assertEquals(listOf("0", "1", "2", "1", "0"), created.playlist.map { it.id })
    }

    @Test fun alreadySavedSelectionCanCreatePlaylistWithoutNetworkOrOverwrite() {
        val selection = PlaylistSelection(listOf(a, b, c), local.keys)
        selection.toggle(1)
        val batch = selection.batch("  Mix  ")
        assertTrue(batch.toDownload.isEmpty())
        val library = MusicPlaylist()
        assertTrue(batch.resolve(local).createIn(library))
        assertFalse(PlaylistSelection(listOf(b)).batch("mIX").resolve(local).createIn(library))
        assertEquals("Mix", library.ref.single().name)
        assertEquals(listOf("0", "2"), library.ref.single().playlist.map { it.id })
        assertFalse(selection.batch("  ").resolve(local).createIn(library))
    }

    @Test fun explicitlyAcceptPartialPlaylistWithoutDownloadingOrLosingRepeatedPositions() {
        val result = PlaylistSelection(listOf(b, a, b, c, a)).batch("Café").resolve(local - b.id)
        val accepted = result.availableOnly()
        assertEquals(listOf(a.id, c.id, a.id), accepted.selectedIds)
        assertTrue(accepted.toDownload.isEmpty())
        val library = MusicPlaylist()
        assertTrue(accepted.resolve(local).createIn(library))
        assertEquals(listOf("0", "2", "0"), library.ref.single().playlist.map { it.id })
    }

    @Test fun deletedAfterPreviewDoesNotInitiateUnexpectedNetworkRequest() {
        val batch = PlaylistSelection(listOf(a, b), setOf(a.id)).batch()
        assertEquals(listOf(b.id), batch.toDownload)
        val result = batch.resolve(local - a.id)
        assertEquals(listOf(a.id), result.retry().toDownload)
        assertEquals(listOf("1"), result.ready.map { it.id })
    }
}
