package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviousLibraryTest {
    @Test fun reconnectOnlyAfterEvidenceOfALostGrant() {
        assertFalse(offerLibraryReconnect(true, true, sequenceOf("old:recuperada")))
        assertFalse(offerLibraryReconnect(false, false, sequenceOf("1", "2")))
        assertTrue(offerLibraryReconnect(false, true, emptySequence()))
        assertTrue(offerLibraryReconnect(false, false, sequenceOf("old:recuperada")))
    }

    @Test fun acceptsOldTitlesWithoutVideoId() {
        for (ext in listOf("m4a", "MP3", "flac", "wav")) {
            val name = "Artista - Música.$ext"
            assertTrue(oldMusicFile("primary:Download/MinhasMusicas/$name", name, "audio/mp4"))
        }
    }

    @Test fun ignoresOtherLocationsAndMessages() {
        for (folder in listOf("Download", "Download/Telegram", "WhatsApp/Media/WhatsApp Audio",
            "Download/MinhasMusicas/Telegram", "Music/MinhasMusicas")) {
            assertFalse(oldMusicFile("primary:$folder/test.mp3", "test.mp3", "audio/mpeg"))
        }
        for (name in listOf("PTT-123.mp3", "AUD-20261222-WA0001.m4a", "audio_12@123.mp3",
            "WhatsApp Audio 123.wav", "Telegram Audio.m4a", "voz.opus", "capa.jpg", ".oculta.mp3")) {
            assertFalse(oldMusicFile("$OLD_FOLDER_ID/$name", name, "audio/mpeg"))
        }
        assertFalse(oldMusicFile("$OLD_FOLDER_ID/video.m4a", "video.m4a", "video/mp4"))
    }
}
