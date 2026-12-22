package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadIdentityTest {
    private val app = "br.com.yagoluucas.muusica"
    private val id = "AbC_123-xyz"
    private val output = "Artista - Faixa (Official Video) [$id].m4a"

    @get:Rule val folder = TemporaryFolder()

    @Test fun onlyAcceptsThisPackagesFinishedAudioInItsExactFolder() {
        val mine = scopedDownload(output, DOWNLOAD_FOLDER, app, app)
        assertEquals(id, mine?.videoId)
        assertEquals("Artista - Faixa", mine?.displayTitle(null))
        assertEquals("Artista - Faixa", mine?.displayTitle(output.substringBeforeLast('.')))
        assertEquals("Título da tag", mine?.displayTitle("Título da tag"))
        assertNull(scopedDownload(output, DOWNLOAD_FOLDER, null, app))
        assertNull(scopedDownload(output, DOWNLOAD_FOLDER, "$app.debug", app))
        assertNull(scopedDownload(output, "Music/MinhasMusicas/Outro/", app, app))
        assertNull(scopedDownload(output, "Download/", app, app))
        assertNull(scopedDownload(output, null, app, app))
    }

    @Test fun anUnrelatedFileDoesNotBlockThisAppsOwnRenamedDownload() {
        val other = scopedDownload(output, DOWNLOAD_FOLDER, "outro", app)
        val renamed = scopedDownload("Artista [$id] (1).m4a", DOWNLOAD_FOLDER, app, app)
        assertNull(other)
        assertEquals(id, renamed?.videoId)
    }

    @Test fun rejectsUnrelatedOrIncompleteFilenames() {
        listOf(
            "WhatsApp Audio.m4a", "Gravação.mp3", "Faixa [$id].mp3",
            "Faixa [curto].m4a", "Faixa [AbC.123-xyz].m4a", "$output.part",
            "Pasta/$output", "Faixa [$id] (cópia).m4a"
        ).forEach { assertNull(it, downloadName(it)) }
    }

    @Test fun legacyMigrationIsLimitedToThisInstallationBeforeUpgrade() {
        assertTrue(isLegacyCandidate(output, modified = 1500, installed = 1000, updated = 2000))
        assertFalse(isLegacyCandidate(output, 1000, 1000, 1000))
        assertFalse(isLegacyCandidate(output, 999, 1000, 2000))
        assertFalse(isLegacyCandidate(output, 2001, 1000, 2000))
        assertFalse(isLegacyCandidate("Faixa [$id] (1).m4a", 1500, 1000, 2000))
        assertFalse(isLegacyCandidate("Gravação.m4a", 1500, 1000, 2000))
    }

    @Test fun legacyReceiptsDoNotMatchMissingEmptyOrReplacedFiles() {
        val file = folder.newFile(output)
        assertNull(file.receipt())
        file.writeText("audio")
        val stamp = requireNotNull(file.receipt())
        assertEquals(stamp, file.receipt())
        file.appendText(" modificado")
        assertNotEquals(stamp, file.receipt())
        assertNull(folder.root.resolve("missing.m4a").receipt())
    }
}
