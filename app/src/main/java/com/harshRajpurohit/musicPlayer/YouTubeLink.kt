package com.harshRajpurohit.musicPlayer

import java.net.URI
import java.net.URLDecoder

/** Keep only the requested YouTube identifiers. Never pass arbitrary input to yt-dlp. */
internal data class YouTubeLink(val videoId: String?, val playlistId: String?) {
    // YouTube Music's curated RDCLAK playlists, unlike radio mixes, have an end.
    val isMix: Boolean
        get() = playlistId != null && playlistId.startsWith("RD") && !playlistId.startsWith("RDCLAK")

    fun url(playlist: Boolean): String? {
        val video = videoId?.takeIf(::validVideoId)
        if (!playlist) return video?.let { "https://www.youtube.com/watch?v=$it" }
        val list = playlistId?.takeIf(playlistPattern::matches) ?: return null
        if (isMix) {
            // A radio mix may not have a standalone /playlist page. Keep its seed video.
            val seed = video ?: mixWithSeed.matchEntire(list)?.groupValues?.get(1)
            if (seed != null) return "https://www.youtube.com/watch?v=$seed&list=$list&start_radio=1"
        }
        return playlistUrl(list)
    }

    companion object {
        private val videoPattern = Regex("[A-Za-z0-9_-]{11}")
        private val playlistPattern = Regex("[A-Za-z0-9_-]{2,128}")
        private val mixWithSeed = Regex("RD(?:AMVM|MM)?([A-Za-z0-9_-]{11})")
        private val tokens = Regex("""\S+""")

        fun validVideoId(id: String): Boolean = videoPattern.matches(id)

        private fun playlistUrl(list: String) = if (list.startsWith("MPRE")) {
            "https://music.youtube.com/browse/$list"
        } else "https://www.youtube.com/playlist?list=$list"

        /** Keep only a validated URL, never the sender's text, tracking parameters or spans. */
        fun sharedUrl(text: CharSequence?): String? {
            if (text == null || text.length > 16_384) return null
            val link = tokens.findAll(text.toString()).firstNotNullOfOrNull { token ->
                val word = token.value
                if (!word.contains("youtu", ignoreCase = true)) return@firstNotNullOfOrNull null
                parse(word.trimStart('(', '[', '<', '“', '"', '\'')
                    .trimEnd(')', ']', '>', '”', '"', '\'', '.', ',', ';', '!', '?'))
            } ?: return null
            val video = link.url(playlist = false)
            val list = link.playlistId ?: return video
            // Do not invent a video for a playlist-only radio link or drop the list from a video.
            return if (video == null) playlistUrl(list) else "$video&list=$list"
        }

        fun parse(input: String): YouTubeLink? {
            val text = input.trim()
            if (text.isBlank() || text.length > 4096) return null
            val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull()
                ?: return null
            if (uri.isOpaque || uri.scheme?.lowercase() !in setOf("http", "https") ||
                uri.userInfo != null || uri.port != -1
            ) return null
            val params = uri.rawQuery.orEmpty().replace("&amp;", "&").split('&').associate {
                it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
            }
            val path = uri.path.orEmpty().trim('/')
            val host = uri.host?.lowercase()
            if (host == "music.youtube.com" && path.startsWith("browse/")) {
                val item = path.substringAfter('/')
                val list = when {
                    item.startsWith("VL") -> item.drop(2)
                    item.startsWith("MPRE") -> item
                    else -> return null
                }
                return if (playlistPattern.matches(list)) YouTubeLink(null, list) else null
            }
            val id = when (host) {
                "youtu.be", "www.youtu.be" -> path
                "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com" ->
                    when {
                        path == "watch" -> params["v"]
                        path == "playlist" -> null
                        path.substringBefore('/') in setOf("shorts", "embed", "live") ->
                            path.substringAfter('/')
                        else -> return null
                    }
                else -> return null
            }
            val link = YouTubeLink(id?.takeIf(::validVideoId), params["list"]?.takeIf(playlistPattern::matches))
            return link.takeIf { it.videoId != null || it.playlistId != null }
        }
    }
}

internal fun downloadError(raw: String?): String {
    val reason = raw.orEmpty().lowercase()
    return when {
        "no space left" in reason || "enospc" in reason ->
            "Sem espaço para salvar a música. Libere espaço no celular e tente de novo."
        "timed out" in reason || "network is unreachable" in reason ||
            "resolve" in reason || "name resolution" in reason || "connection" in reason ->
            "Não foi possível conectar. Confira a internet e tente de novo."
        "429" in reason || "too many requests" in reason ->
            "O YouTube limitou os downloads. Aguarde um pouco antes de tentar de novo."
        "sign in" in reason || "cookies" in reason || "private" in reason ||
            "age-restricted" in reason || "members-only" in reason ->
            "O YouTube exige acesso à conta. Confira sua sessão nas opções avançadas."
        "unavailable" in reason || "not available" in reason || "removed" in reason ->
            "Conteúdo indisponível no YouTube. Confira se o link ainda abre."
        "ffmpeg" in reason || "postprocessing" in reason || "missing audio output" in reason ->
            "Falha ao converter o áudio. Confira o espaço disponível e tente de novo."
        else -> "Não foi possível baixar o áudio. Confira se o vídeo abre no YouTube e tente novamente."
    }
}
