package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream

internal val Context.youtubeSession: File
    get() = File(noBackupFilesDir, "youtube-cookies.txt")

/** Copy only YouTube cookies, even when the selected export contains other sites. */
internal fun importSession(context: Context, uri: Uri) {
    val data = requireNotNull(context.contentResolver.openInputStream(uri)).use(::readYouTubeCookies)
    val temp = File.createTempFile("session", ".tmp", context.noBackupFilesDir)
    try {
        temp.writeText(data)
        check(temp.renameTo(context.youtubeSession))
    } finally {
        temp.delete()
    }
}

internal fun readYouTubeCookies(input: InputStream): String {
    val bytes = ByteArray(512 * 1024 + 1)
    var size = 0
    while (size < bytes.size) {
        val count = input.read(bytes, size, bytes.size - size)
        if (count <= 0) break
        size += count
    }
    require(size < bytes.size)
    val lines = String(bytes, 0, size, Charsets.UTF_8).lineSequence().iterator()
    val header = lines.next().removePrefix("\uFEFF").trim()
    require(header == "# Netscape HTTP Cookie File" || header == "# HTTP Cookie File")
    val records = lines.asSequence().filter {
        val fields = it.removePrefix("#HttpOnly_").split('\t')
        val domain = fields[0].removePrefix(".").lowercase()
        (domain == "youtube.com" || domain.endsWith(".youtube.com")) &&
            fields.size == 7 && fields[1] in setOf("TRUE", "FALSE") &&
            fields[2].startsWith('/') && fields[3] in setOf("TRUE", "FALSE") &&
            (fields[4].isEmpty() || fields[4].toLongOrNull() != null) &&
            fields[5].isNotBlank()
    }.toList()
    require(records.isNotEmpty())
    return records.joinToString("\n", prefix = "# Netscape HTTP Cookie File\n\n", postfix = "\n")
}
