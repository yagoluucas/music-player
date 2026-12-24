package com.harshRajpurohit.musicPlayer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException

class LyricsStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val song = Music("id", "A & B?", "Álbum", "Cantor", 90_000L, "content://music/private",
        fileSize = 150_000)
    private val response = """[{"trackName":"A & B?","artistName":"Cantor","duration":90,
        "syncedLyrics":"[00:12] Um\n[00:25] Dois","lyricsfile":"ignored"}]"""

    private class Response(
        url: URL, private val body: String, private val code: Int = 200,
        private val type: String = "application/json; charset=UTF-8"
    ) : HttpURLConnection(url) {
        var closed = false
        override fun usingProxy() = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun getResponseCode() = code
        override fun getContentType() = type
        override fun getHeaderField(name: String) = if (name == "Retry-After") "120" else null
        override fun getInputStream() = body.byteInputStream()
    }

    @Test fun prefetchAndPlayerShareOneRequestAndOfflineCache() = runBlocking {
        val requests = mutableListOf<Response>()
        val store = LyricsStore(Lrclib { Response(it, response).also(requests::add) })
        val results = List(4) { async(Dispatchers.IO) { store.load(folder.root, song) } }.awaitAll()
        val expected = LyricsResult.Synced(listOf(LyricLine(12_000L, "Um"), LyricLine(25_000L, "Dois")))
        assertEquals(List(4) { expected }, results)
        val request = requests.single()
        assertEquals("https://lrclib.net/api/search?track_name=A+%26+B%3F&artist_name=Cantor", request.url.toString())
        assertNull(request.getRequestProperty("Cookie"))
        assertNull(request.getRequestProperty("Authorization"))
        assertTrue(request.getRequestProperty("User-Agent").contains("Muusica"))
        assertFalse(request.instanceFollowRedirects)
        assertTrue(request.connectTimeout > 0 && request.readTimeout > 0)
        assertTrue(request.closed)
        assertFalse(folder.root.listFiles()!!.single().readText().contains("ignored"))

        val offline = LyricsStore(Lrclib { throw UnknownHostException() })
        assertEquals(expected, offline.load(folder.root, song.copy(album = "", duration = 90_004)))
        assertEquals(LyricsResult.Unavailable, offline.load(folder.root, song.copy(fileSize = 150_001)))
    }

    @Test fun respectsRateLimitAcrossDifferentTracks() = runBlocking {
        var requests = 0
        val store = LyricsStore(Lrclib {
            requests++
            Response(it, "", 429, "text/html")
        })
        assertEquals(LyricsResult.Unavailable, store.load(folder.root, song))
        assertEquals(LyricsResult.Unavailable, store.load(folder.root, song.copy(title = "Outra")))
        assertEquals(1, requests)
    }

    @Test fun corruptCacheCanBeRefetched() = runBlocking {
        val cache = folder.newFile("${song.lyricsKey()}.json")
        cache.writeText("{")
        val store = LyricsStore(Lrclib { Response(it, response) })
        val refreshed = store.load(folder.root, song)
        assertTrue(refreshed is LyricsResult.Synced)
        assertTrue(cache.readText().contains("syncedLyrics"))
        assertEquals(refreshed, LyricsStore().load(folder.root, song) { false })
    }

    @Test fun distinguishesNetworkFailureAndMissingLyricsAndAvoidsSavingEither() = runBlocking {
        suspend fun result(body: String, status: Int = 200, type: String = "application/json") =
            LyricsStore(Lrclib { Response(it, body, status, type) }).load(folder.root, song)
        assertEquals(LyricsResult.NotFound, result("[]"))
        assertEquals(LyricsResult.NotFound, result("", 404))
        assertEquals(LyricsResult.Unavailable, result("["))
        assertEquals(LyricsResult.Unavailable, result(response, type = "text/html"))
        assertEquals(LyricsResult.Unavailable, result("[]", 302))
        assertEquals(LyricsResult.Unavailable, result("[]", 500))
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun retriesOnlyAfterMissingResultAndKeepsOriginalKey() = runBlocking {
        val requests = mutableListOf<Response>()
        val store = LyricsStore(Lrclib {
            Response(it, if (requests.isEmpty()) "[]" else response).also(requests::add)
        })
        val labeled = song.copy(title = song.title + " [Legendado]")
        assertTrue(store.load(folder.root, labeled) is LyricsResult.Synced)
        assertEquals(2, requests.size)
        assertTrue(requests.first().url.toString().contains("Legendado"))
        assertFalse(requests.last().url.toString().contains("Legendado"))
        assertEquals(labeled.lyricsKey() + ".json", folder.root.listFiles()!!.single().name)
        val offline = LyricsStore(Lrclib { error("No network for local searches") })
        assertTrue(offline.load(folder.root, labeled) { false } is LyricsResult.Synced)
        assertEquals(LyricsResult.NotFound, offline.load(folder.root, song) { false })
    }

    @Test fun doesNotRetryOnNetworkErrorOrSendMetadataWhenDisabled() = runBlocking {
        var calls = 0
        val store = LyricsStore(Lrclib {
            calls++
            throw UnknownHostException()
        })
        val labeled = song.copy(title = "Sol [Legendado]")
        assertEquals(LyricsResult.NotFound, store.load(folder.root, labeled) { false })
        assertTrue(store.alternatives(LyricsQuery.from(labeled)!!) { false }!!.isEmpty())
        assertEquals(0, calls)
        assertEquals(LyricsResult.Unavailable, store.load(folder.root, labeled))
        assertEquals(1, calls)
    }

    @Test fun untaggedVideoDoesNotSendLabelsAsArtistsOrSongNames() = runBlocking {
        val store = LyricsStore(Lrclib { error("Missing artist must be filled in manually") })
        for (title in listOf("Sol - Legendado", "Legendado - Sol", "Sol — Tradução", "Letra – Sol")) {
            val untagged = song.copy(title = title, artist = "<unknown>")
            assertEquals(title, LyricsResult.NotFound, store.load(folder.root, untagged))
            assertEquals(title, listOf(LyricsQuery("Sol", "Cantor", song.duration)),
                untagged.copy(artist = "Cantor").lyricQueries())
        }
    }

    @Test fun alternativeStaysPlainAndCanBeUndoneOffline() = runBlocking {
        val store = LyricsStore(Lrclib { Response(it, response) })
        val automatic = store.load(folder.root, song)
        val alternative = LyricsRecord("Cantor", "Outra versão", 170.0, syncedLyrics = "[00:25] Verso")
        assertTrue(store.choose(folder.root, song, alternative))
        assertEquals(LyricsResult.Plain("Verso"), store.load(folder.root, song) { false })
        assertTrue(store.choose(folder.root, song, null))
        assertEquals(automatic, store.load(folder.root, song) { false })
    }
}
