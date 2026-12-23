package com.harshRajpurohit.musicPlayer

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

internal data class PlaylistTrack(
    val id: String,
    val title: String,
    val durationSeconds: Long?,
    val thumbnailUrl: String?,
    val available: Boolean = true
)

internal class PlaylistPreviewException(message: String) : Exception(message)

// A projected JSON object per entry keeps long playlists compact and escapes titles safely.
internal const val PLAYLIST_FIELDS = "%(.{id,title,duration,availability,live_status,playlist_index})j"
internal const val MIX_PREVIEW_LIMIT = 50

internal fun selectedVideoIds(ids: List<String>): List<String> =
    ids.filter(YouTubeLink::validVideoId).distinct()

/** A fallback to the seed video is not a valid mix. Real playlist rows have playlist_index. */
internal fun playlistTrack(line: String): PlaylistTrack? {
    if (!line.trimStart().startsWith('{')) return null
    val row = try {
        JsonParser.parseString(line) as? JsonObject ?: return null
    } catch (_: JsonParseException) {
        return null
    }
    fun field(key: String) = (row[key] as? JsonPrimitive)?.asString
    val id = field("id")?.takeIf(YouTubeLink::validVideoId) ?: return null
    if ((field("playlist_index")?.toIntOrNull() ?: 0) <= 0) return null
    val title = field("title")?.trim().orEmpty()
    val reason = when {
        field("live_status") in setOf("is_live", "is_upcoming") -> "Transmissão ao vivo ou agendada"
        field("availability") in setOf("private", "needs_auth", "subscriber_only", "premium_only") ||
            title.equals("[Private video]", true) -> "Vídeo com acesso restrito"
        title.equals("[Deleted video]", true) -> "Vídeo removido"
        title.isBlank() || title.equals("[Unavailable video]", true) -> "Vídeo indisponível"
        else -> null
    }
    val duration = field("duration")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }?.toLong()
    return PlaylistTrack(
        id = id,
        title = reason ?: title,
        durationSeconds = duration,
        thumbnailUrl = if (reason == null) "https://i.ytimg.com/vi/$id/mqdefault.jpg" else null,
        available = reason == null
    )
}

internal fun playlistError(raw: String?, mix: Boolean): String {
    val text = raw.orEmpty().lowercase()
    return when {
        "429" in text || "too many requests" in text ->
            "O YouTube limitou as consultas. Aguarde um pouco e tente novamente."
        "timed out" in text || "network" in text || "getaddrinfo" in text ||
            "resolve" in text || "name resolution" in text || "connection" in text ->
            "Não foi possível acessar o YouTube. Confira a conexão e tente de novo."
        "does not exist" in text || "doesn't exist" in text || "playlist not found" in text ||
            "404" in text || "private" in text ->
            "Playlist não encontrada ou privada. Confira o link e, se tiver acesso, verifique sua sessão nas opções avançadas."
        "sign in" in text || "cookies" in text || "authentication" in text || "login" in text ->
            "O YouTube pediu login. Confira a sessão da sua conta nas opções avançadas."
        mix || "unviewable" in text ->
            "O YouTube não abriu este mix. Cole o link da música com o mix em reprodução ou use uma playlist salva."
        "empty" in text || text.isBlank() ->
            "A playlist está vazia ou sem músicas visíveis. Confira o link e a privacidade no YouTube."
        else -> "Não foi possível ler a playlist. Confira se ela abre no YouTube e tente de novo."
    }
}
