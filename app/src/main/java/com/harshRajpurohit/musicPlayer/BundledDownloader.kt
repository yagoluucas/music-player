package com.harshRajpurohit.musicPlayer

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** Publish only a verified copy from this APK. The caller must abort on failure. */
internal fun prepareDownloader(target: File, expectedSha256: String, packaged: () -> InputStream): Boolean {
    if (target.isFile && target.sha256() == expectedSha256) return true

    val directory = requireNotNull(target.parentFile)
    if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Downloader directory unavailable")
    val staged = File.createTempFile("yt-dlp-", ".tmp", directory)
    try {
        packaged().use { input ->
            staged.outputStream().use { output ->
                input.copyTo(output)
                output.fd.sync()
            }
        }
        if (staged.sha256() != expectedSha256) return false
        // Android renames atomically inside the same directory, replacing the old copy.
        if (!staged.renameTo(target)) throw IOException("Could not replace downloader")
        return true
    } finally {
        staged.delete()
    }
}

private fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
