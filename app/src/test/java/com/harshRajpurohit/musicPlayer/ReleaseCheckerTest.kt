package com.harshRajpurohit.musicPlayer

import com.harshRajpurohit.musicPlayer.ReleaseChecker.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

class ReleaseCheckerTest {
    private val releases = "https://github.com/yagoluucas/music-player/releases/download"
    private val canonical = "$releases/v2.10.0/Muusica-2.10.0.apk"

    private fun release(
        tag: String = "v2.10.0",
        filename: String = "Muusica-" + tag.removePrefix("v") + ".apk",
        url: String = "$releases/$tag/$filename",
        state: String = "uploaded"
    ) = """
        {
            "draft":false, "prerelease":false, "tag_name":"$tag",
            "assets":[
                {"name":"source.zip"},
                {"name":"$filename", "state":"$state", "browser_download_url":"$url"}
            ]
        }
    """.trimIndent()

    private class Response(
        url: URL,
        private val code: Int,
        private val body: String,
        private val headers: Map<String, String> = emptyMap()
    ) : HttpURLConnection(url) {
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getHeaderField(name: String) = headers[name]
        override fun getInputStream(): InputStream = body.byteInputStream()
        override fun getErrorStream(): InputStream = body.byteInputStream()
    }

    private fun check(
        body: String = release(),
        installed: String = "2.9.9",
        code: Int = 200,
        headers: Map<String, String> = emptyMap()
    ) = ReleaseChecker.check(installed) { Response(it, code, body, headers) }

    @Test fun onlyQueriesPublicMetadataAndDoesNotFetchTheApk() {
        val requests = mutableListOf<Response>()
        val result = ReleaseChecker.check("2.9.9") { Response(it, 200, release()).also(requests::add) }
        assertEquals(Result.Available("2.10.0", canonical), result)
        val request = requests.single()
        assertEquals("https://api.github.com/repos/yagoluucas/music-player/releases/latest", request.url.toString())
        assertEquals("GET", request.requestMethod)
        assertNull(request.getRequestProperty("Authorization"))
        assertNull(request.getRequestProperty("Cookie"))
        assertFalse(request.instanceFollowRedirects)
        assertTrue(request.connectTimeout > 0 && request.readTimeout > 0)
        assertTrue(request.closed)
    }

    @Test fun supportsTagsWithoutVAndComparesAllComponentsNumerically() {
        assertEquals(Result.Available("3.0.0", "$releases/3.0.0/Muusica-3.0.0.apk"),
            check(release(tag = "3.0.0"), installed = "2.99.99"))
        assertTrue(check(release(tag = "v2.9.10")) is Result.Available)
        assertEquals(Result.UpToDate, check(installed = "v2.10.0"))
        assertEquals(Result.UpToDate, check(installed = "2.10.1"))
        assertEquals(Result.UpToDate, check(installed = "10.0.0"))
    }

    @Test fun ignoresDraftsAndPrereleases() {
        assertEquals(Result.NoRelease, check(release().replace("\"draft\":false", "\"draft\":true")))
        assertEquals(Result.NoRelease, check(release().replace("\"prerelease\":false", "\"prerelease\":true")))
    }

    @Test fun rejectsNonNumericTagsAndInvalidInstalledVersions() {
        listOf("v2.10", "2.10.0.1", "2.10.0-preview", "2.10.0+build", "v2.10.0/",
            "v2.10.-1", "v2.10.+1", "v2.010.1", "2147483648.0.0", " 3.0.0"
        ).forEach { tag ->
            assertEquals(tag, Result.Unavailable, check(release(tag = tag)))
        }
        assertEquals(Result.Unavailable, ReleaseChecker.check("invalid") { error("Network not expected") })
    }

    @Test fun rejectsLookalikeUrlsAndDifferentReleasePaths() {
        listOf(
            canonical.replace("https://", "http://"),
            canonical.replace("github.com", "github.com.example.org"),
            canonical.replace("github.com", "github.com@example.org"),
            canonical.replace("github.com", "github.com:1234"),
            canonical.replace("yagoluucas", "another-owner"),
            canonical.replace("music-player", "another-app"),
            canonical.replace("v2.10.0/", "v2.11.0/"),
            canonical.replace("/download/", "/download/other/../"),
            canonical.replace("/download/", "/download%2F"),
            "$canonical?target=other",
            "$canonical#suffix",
            "$canonical.zip"
        ).forEach { url -> assertEquals(url, Result.MissingApk, check(release(url = url))) }
    }

    @Test fun requiresMatchingUploadedApkAndName() {
        assertEquals(Result.MissingApk, check(release(state = "starter")))
        assertEquals(Result.MissingApk, check(release(filename = "app-debug.apk", url = canonical)))
        assertEquals(Result.MissingApk, check(release(filename = "Muusica-2.9.9.apk")))
        assertEquals(Result.MissingApk, check("""{"tag_name":"v3.1.2","draft":false,"prerelease":false,"assets":[]}"""))
    }

    @Test fun treatsMalformedOrOversizedMetadataAsUnavailable() {
        listOf("", "{", "[]", "{}", "null", "<html>error</html>",
            release().replace("\"draft\":false", "\"draft\":\"false\""),
            release().replace("\"tag_name\":\"v2.10.0\"", "\"tag_name\":[]"),
            release() + " ".repeat(512 * 1024)
        ).forEach { assertEquals(Result.Unavailable, check(it)) }
    }

    @Test fun distinguishesMissingReleaseAndApiLimitsFromOtherErrors() {
        assertEquals(Result.NoRelease, check(code = 404))
        assertEquals(Result.RateLimited, check(code = 429))
        assertEquals(Result.RateLimited, check(code = 403, headers = mapOf("X-RateLimit-Remaining" to "0")))
        assertEquals(Result.RateLimited, check(code = 403, headers = mapOf("Retry-After" to "60")))
        assertEquals(Result.RateLimited, check(code = 403, body = """{"message":"secondary rate limit"}"""))
        listOf(204, 302, 401, 403, 500, 503).forEach {
            assertEquals(Result.Unavailable, check(code = it))
        }
    }

    @Test fun handlesNetworkAndTimeoutFailuresWithoutCredentialsOrRetries() {
        assertEquals(Result.Unavailable, ReleaseChecker.check("2.1.0") { throw UnknownHostException() })
        assertEquals(Result.Unavailable, ReleaseChecker.check("2.1.0") { throw SocketTimeoutException() })
        assertEquals(Result.Unavailable, ReleaseChecker.check("2.1.0") { throw SecurityException() })
    }
}
