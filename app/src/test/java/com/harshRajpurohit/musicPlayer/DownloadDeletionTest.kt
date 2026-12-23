package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadDeletionTest {
    @get:Rule val temp = TemporaryFolder()

    private val selected = Music(
        id = "42", title = "Faixa", album = "Álbum", artist = "Artista", duration = 120000L,
        path = "content://media/external_primary/audio/media/42",
        modifiedAt = 1712345678L, fileSize = 2048L, generation = 100L
    )

    @Test fun recoveredDocumentsAreReadOnlyEvenWhenSizeAndDateAreKnown() {
        val recovered = selected.copy(id = "old:42.m4a", path = "content://com.android.externalstorage.documents/tree/example")
        assertTrue(selected.deletionMediaId == 42L)
        assertTrue(recovered.deletionMediaId == null)
        assertTrue(selected.copy(id = "0").deletionMediaId == null)
    }

    @Test fun requiresTheSameSnapshotThatWasConfirmed() {
        assertTrue(selected.matchesDownloadForDeletion(selected.copy()))
        assertFalse(selected.matchesDownloadForDeletion(selected.copy(id = "43")))
        assertFalse(selected.matchesDownloadForDeletion(selected.copy(path = "content://outro/42")))
        assertFalse(selected.matchesDownloadForDeletion(selected.copy(modifiedAt = selected.modifiedAt + 1)))
        assertFalse(selected.matchesDownloadForDeletion(selected.copy(fileSize = 4096L)))
        assertFalse(selected.matchesDownloadForDeletion(selected.copy(title = "Outra faixa")))
        assertFalse(selected.matchesDownloadForDeletion(selected.copy(generation = 101L)))
    }

    @Test fun supportsOlderAndroidButRequiresSizeAndModificationDate() {
        val olderAndroid = selected.copy(generation = 0L)
        assertTrue(olderAndroid.matchesDownloadForDeletion(olderAndroid))
        val missingSize = olderAndroid.copy(fileSize = 0L)
        val missingTime = olderAndroid.copy(modifiedAt = 0L)
        assertFalse(missingSize.matchesDownloadForDeletion(missingSize))
        assertFalse(missingTime.matchesDownloadForDeletion(missingTime))
    }

    @Test fun legacyReceiptMustMatchCurrentFileInExactDownloadDirectory() {
        val directory = temp.newFolder("Music", "MinhasMusicas")
        val audio = directory.resolve("Faixa [AbC_123-xyz].m4a").apply { writeText("audio") }
        val receipt = requireNotNull(audio.receipt())
        assertTrue(audio.isRecordedDownload(temp.root, receipt, audio.length()))
        assertFalse(audio.isRecordedDownload(temp.root, "outro", audio.length()))
        assertFalse(audio.isRecordedDownload(temp.root, receipt, audio.length() + 1))
        val elsewhere = temp.newFolder("Downloads").resolve(audio.name).apply { writeText("audio") }
        assertFalse(elsewhere.isRecordedDownload(temp.root, requireNotNull(elsewhere.receipt()), elsewhere.length()))
        audio.appendText(" modificado")
        assertFalse(audio.isRecordedDownload(temp.root, receipt, audio.length()))
    }
}
