package com.harshRajpurohit.musicPlayer

import java.net.URI

/** Keep only the requested YouTube identifiers. Never pass arbitrary input to yt-dlp. */
internal data class YouTubeLink(val videoId: String?, val playlistId: String?) {
    fun url(playlist: Boolean): String? = if (playlist) {
        playlistId?.let { "https://www.youtube.com/playlist?list=$it" }
    } else {
        videoId?.let { "https://www.youtube.com/watch?v=$it" }
    }

    companion object {
        private val video = Regex("[A-Za-z0-9_-]{11}")
        private val playlist = Regex("[A-Za-z0-9_-]{2,128}")

        fun parse(input: String): YouTubeLink? {
            val text = input.trim()
            if (text.isBlank() || text.length > 4096) return null
            val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull()
                ?: return null
            if (uri.isOpaque || uri.scheme?.lowercase() !in setOf("http", "https") ||
                uri.userInfo != null || uri.port != -1
            ) return null
            val params = uri.rawQuery.orEmpty().split('&').associate {
                it.substringBefore('=') to it.substringAfter('=', "")
            }
            val path = uri.path.orEmpty().trim('/')
            val id = when (uri.host?.lowercase()) {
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
            val link = YouTubeLink(id?.takeIf(video::matches), params["list"]?.takeIf(playlist::matches))
            return link.takeIf { it.videoId != null || it.playlistId != null }
        }

        fun playlistTracks(output: String): List<String> = output.lineSequence()
            .map(String::trim)
            .filter(video::matches)
            .distinct()
            .toList()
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
        else -> "Confira o link ou procure atualizações do Muusica nas Configurações."
    }
}
