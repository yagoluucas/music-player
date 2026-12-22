package com.harshRajpurohit.musicPlayer

internal const val DOWNLOAD_FOLDER = "Music/MinhasMusicas/"

// yt-dlp writes "%(title).120B [%(id)s].m4a". MediaStore may add " (1)" when
// another package has already used the requested filename.
private val filename = Regex("""([^/\\\r\n]+) \[([A-Za-z0-9_-]{11})]( \([1-9][0-9]*\))?\.m4a""")
private val titleSuffix = Regex(
    """\s*(?:\(|\[)(?:official (?:music )?(?:video|audio)|vídeo oficial|clipe oficial|lyrics?|lyric video)(?:\)|\])\s*$""",
    RegexOption.IGNORE_CASE
)

internal data class DownloadName(val title: String, val videoId: String, val collision: Boolean) {
    fun displayTitle(metadata: String?): String {
        val original = metadata?.takeIf { it.isNotBlank() && !it.contains("[$videoId]") } ?: title
        return original.replace(titleSuffix, "").trim().ifEmpty { original }
    }
}

internal fun downloadName(name: String): DownloadName? {
    val (title, videoId, suffix) = filename.matchEntire(name)?.destructured ?: return null
    if (title.isBlank()) return null
    return DownloadName(title, videoId, suffix.isNotEmpty())
}

internal fun scopedDownload(
    name: String, relativePath: String?, owner: String?, packageName: String
): DownloadName? = if (owner == packageName && relativePath == DOWNLOAD_FOLDER) downloadName(name) else null

// Android 7–9 did not record an owner. Limit migration to the previous release's
// exact output format and the time this installation was running that release.
internal fun isLegacyCandidate(name: String, modified: Long, installed: Long, updated: Long): Boolean =
    updated > installed && modified in installed..updated && downloadName(name)?.collision == false

internal const val OLD_FOLDER_ID = "primary:Download/MinhasMusicas"

private val messageAudio = Regex(
    """^(?:PTT-|AUD-\d{8}-WA|WhatsApp\b|Telegram\b|audio_\d+@|voice_\d+@)""",
    RegexOption.IGNORE_CASE
)

internal fun oldMusicFile(id: String, name: String, mime: String): Boolean =
    id == "$OLD_FOLDER_ID/$name" && '/' !in name && !name.startsWith('.') &&
        mime.startsWith("audio/") && name.substringAfterLast('.', "").lowercase() in
        setOf("m4a", "mp3", "flac", "wav") && !messageAudio.containsMatchIn(name)
