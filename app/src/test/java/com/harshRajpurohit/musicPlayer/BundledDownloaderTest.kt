package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class BundledDownloaderTest {
    @get:Rule val temp = TemporaryFolder()

    private val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun installsOnlyVerifiedResourceAndReusesIt() {
        val target = temp.root.resolve("downloader/yt-dlp")
        assertTrue(prepareDownloader(target, expected) { "abc".byteInputStream() })
        assertEquals("abc", target.readText())
        assertTrue(prepareDownloader(target, expected) { error("Should reuse the verified file") })
        assertEquals(listOf("yt-dlp"), target.parentFile!!.list()?.toList())
    }

    @Test fun mismatchStopsTheDownloadEvenWhenAPreviousVersionExists() {
        val target = temp.newFile("yt-dlp").apply { writeText("old version") }
        assertFalse(prepareDownloader(target, expected) { "invalid".byteInputStream() })
        assertEquals("old version", target.readText())
        assertEquals(listOf("yt-dlp"), temp.root.list()?.toList())
    }

    @Test fun failedExtractionLeavesNoPartialExecutable() {
        val target = temp.root.resolve("yt-dlp")
        assertThrows(IOException::class.java) {
            prepareDownloader(target, expected) { throw IOException("Resource unreadable") }
        }
        assertFalse(target.exists())
        assertTrue(temp.root.list().orEmpty().isEmpty())
    }
}
