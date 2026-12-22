package com.harshRajpurohit.musicPlayer

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

object ReleaseChecker {
    private const val REPOSITORY = "yagoluucas/music-player"
    private const val LATEST = "https://api.github.com/repos/$REPOSITORY/releases/latest"

    sealed class Result {
        data class Available(val version: String, val apkUrl: String) : Result()
        object UpToDate : Result()
        object NoRelease : Result()
        object MissingApk : Result()
        object RateLimited : Result()
        object Unavailable : Result()
    }

    /** Blocking metadata lookup only. Call from an IO dispatcher. */
    fun check(currentVersion: String): Result =
        check(currentVersion) { it.openConnection() as HttpURLConnection }

    internal fun check(currentVersion: String, open: (URL) -> HttpURLConnection): Result {
        val current = Version.parse(currentVersion) ?: return Result.Unavailable
        return try {
            val connection = open(URL(LATEST))
            try {
                connection.apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    useCaches = false
                    connectTimeout = 5_000
                    readTimeout = 8_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("X-GitHub-Api-Version", "2026-03-10")
                    setRequestProperty("User-Agent", "Muusica-Android")
                }
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> evaluate(current, connection.inputStream.readBody())
                    HttpURLConnection.HTTP_NOT_FOUND -> Result.NoRelease
                    429 -> Result.RateLimited
                    HttpURLConnection.HTTP_FORBIDDEN -> {
                        if (connection.getHeaderField("X-RateLimit-Remaining") == "0" ||
                            connection.getHeaderField("Retry-After") != null ||
                            connection.errorStream?.readBody()?.contains("rate limit", ignoreCase = true) == true
                        ) Result.RateLimited else Result.Unavailable
                    }
                    else -> Result.Unavailable
                }
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            Result.Unavailable
        } catch (_: SecurityException) {
            Result.Unavailable
        } catch (_: JsonParseException) {
            Result.Unavailable
        }
    }

    private fun InputStream.readBody(): String = bufferedReader(Charsets.UTF_8).use { reader ->
        val text = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            if (text.length + count > 512 * 1024) throw IOException("Release metadata too large")
            text.append(buffer, 0, count)
        }
        text.toString()
    }

    private fun evaluate(current: Version, body: String): Result {
        val release = JsonParser.parseString(body) as? JsonObject ?: return Result.Unavailable
        if (release["draft"] == JsonPrimitive(true) || release["prerelease"] == JsonPrimitive(true)) {
            return Result.NoRelease
        }
        if (release["draft"] != JsonPrimitive(false) || release["prerelease"] != JsonPrimitive(false)) {
            return Result.Unavailable
        }
        val tag = (release["tag_name"] as? JsonPrimitive)?.takeIf { it.isString }?.asString
            ?: return Result.Unavailable
        val latest = Version.parse(tag) ?: return Result.Unavailable
        if (latest <= current) return Result.UpToDate

        val version = tag.removePrefix("v")
        val filename = "Muusica-$version.apk"
        // Return our own canonical URL only if GitHub lists that exact file for this exact tag.
        val expected = "https://github.com/$REPOSITORY/releases/download/$tag/$filename"
        val assets = release["assets"]?.takeIf { it.isJsonArray }?.asJsonArray ?: return Result.MissingApk
        val found = assets.any {
            it is JsonObject && it["name"] == JsonPrimitive(filename) &&
                it["state"] == JsonPrimitive("uploaded") &&
                it["browser_download_url"] == JsonPrimitive(expected)
        }
        return if (found) Result.Available(version, expected) else Result.MissingApk
    }

    private data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
        override fun compareTo(other: Version) =
            compareValuesBy(this, other, Version::major, Version::minor, Version::patch)

        companion object {
            fun parse(value: String): Version? {
                val parts = value.removePrefix("v").split('.', limit = 4)
                if (parts.size != 3) return null
                val (major, minor, patch) = parts.map { part ->
                    val number = part.toIntOrNull() ?: return null
                    if (number < 0 || number.toString() != part) return null
                    number
                }
                return Version(major, minor, patch)
            }
        }
    }
}
