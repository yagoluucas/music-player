package com.harshRajpurohit.musicPlayer

// Keep this separate from the key used by the on-device cache and timing adjustments.
// A loose word can be part of the song title ("Um Amor Legendado").
private val subtitles = """(?:legendad[oa]|tradu[çc][aã]o)(?: (?:pt[- ]?br|em portugu[eê]s))?"""
private val video = """(?:official )?(?:music video|video|audio|visualizer|lyrics?|lyric video)"""
private val tag = """(?:$subtitles|$video|(?:vídeo|clipe|áudio) oficial|hd|4k|letra)"""
private val block = """(?:\[ ?$tag ?\]|\( ?$tag ?\))"""
private val separator = """ [-–—|] """
private val prefix = """^(?:$block(?:$separator| ?)|$tag(?:$separator|: ?))"""
private val suffix = """(?:(?:$separator| ?)$block|$separator$tag)$"""
private val label = Regex("$prefix|$suffix", RegexOption.IGNORE_CASE)
private val spaces = Regex("""\s+""")
private val performance = Regex(
    """(?: *[\[(]| [-–—] )(?:ao vivo|live|ac[uú]stic[oa]|acoustic|remix|remaster(?:ed)?|instrumental)\b[^\])]*[\])]?$""",
    RegexOption.IGNORE_CASE
)

internal fun String.withoutVideoLabels(): String {
    if (length > 600) return this
    var title = trim().replace(spaces, " ")
    while (true) {
        val shorter = title.replace(label, "").trim()
        if (shorter.isEmpty()) return this
        if (shorter == title) return title
        title = shorter
    }
}

internal fun Music.lyricQueries(): List<LyricsQuery> {
    val original = LyricsQuery.from(this, includeAcoustic = true)
    val cleaned = title.withoutVideoLabels()
    if (title == cleaned) return listOfNotNull(original)
    // A bare label may be parsed as an artist or title ("Legendado - Sol" or
    // "Sol - Legendado"). If no valid artist remains, ask for one in the editor.
    val fallback = LyricsQuery.from(copy(title = cleaned), includeAcoustic = true) ?: return emptyList()
    if (original?.artist != fallback.artist) return listOf(fallback)
    return listOfNotNull(original, fallback).distinct()
}

// Only used to prefill the editable, user-initiated plain-text search. Never auto-sync it.
internal fun String.baseSongTitle(): String =
    replace(performance, "").trim().ifEmpty { this }

internal fun LyricsRecord.asPlainChoice(): LyricsRecord? {
    if (instrumental || artistName.isNullOrBlank() || trackName.isNullOrBlank()) return null
    val text = plainLyrics?.trim()?.takeIf(String::isNotEmpty)
        ?: parseLrc(syncedLyrics.orEmpty()).joinToString("\n") { it.text }
    if (text.isBlank()) return null
    return copy(syncedLyrics = null, plainLyrics = text)
}
