package com.harshRajpurohit.musicPlayer

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

internal data class DownloadStatus(
    val message: String = "",
    val running: Boolean = false,
    val progress: Int? = null,
    val error: Boolean = false,
    val result: DownloadResult? = null
)

/** Preview and download share yt-dlp's writable session file. Call from an IO dispatcher. */
internal class YouTubeDownload(
    private val context: Context,
    private val report: (DownloadStatus) -> Unit = {}
) {
    private companion object {
        val lock = Mutex()
    }

    private val storage = DownloadStorage(context)

    private fun status(message: String, progress: Int? = null) =
        report(DownloadStatus(message, running = true, progress = progress))

    private suspend fun initialize(): Boolean {
        // The wrapper reuses any existing executable, including one left by the old updater.
        val target = context.noBackupFilesDir.resolve(YoutubeDL.baseName)
            .resolve(YoutubeDL.ytdlpDirName).resolve(YoutubeDL.ytdlpBin)
        val verified = prepareDownloader(target, BuildConfig.YTDLP_SHA256) {
            context.resources.openRawResource(R.raw.ytdlp)
        }
        if (!verified) return false
        currentCoroutineContext().ensureActive()
        YoutubeDL.init(context)
        return true
    }

    suspend fun preview(link: YouTubeLink, authorized: Boolean = false): List<PlaylistTrack> = lock.withLock {
        context.withDownloadSession(authorized) { session -> previewTracks(link, session) }
    }

    private suspend fun previewTracks(link: YouTubeLink, session: File?): List<PlaylistTrack> {
        val url = link.url(playlist = true)
            ?: throw PlaylistPreviewException("Cole o link de uma playlist do YouTube.")
        try {
            if (!initialize()) throw PlaylistPreviewException(context.getString(R.string.download_integrity_error))
            val request = request(url, session)
                .addOption("--yes-playlist")
                .addOption("--flat-playlist")
                .addOption("--simulate")
                .addOption("--skip-download")
                .addOption("--ignore-errors")
                .addOption("--print", PLAYLIST_FIELDS)
            if (link.isMix) request.addOption("--playlist-end", MIX_PREVIEW_LIMIT)

            // The Android wrapper throws on non-zero exit even with usable --print output.
            // The callback receives each complete entry before the final exit code.
            val tracks = mutableListOf<PlaylistTrack>()
            val warning = try {
                withTimeoutOrNull(90_000L) {
                    runInterruptible {
                        YoutubeDL.execute(request, null, false) { _, _, line ->
                            playlistTrack(line)?.let(tracks::add)
                        }.err
                    }
                } ?: throw PlaylistPreviewException("O YouTube demorou para responder. Tente novamente.")
            } catch (failure: YoutubeDLException) {
                currentCoroutineContext().ensureActive()
                failure.message
            }
            if (tracks.isEmpty()) throw PlaylistPreviewException(playlistError(warning, link.isMix))
            return tracks
        } catch (failure: PlaylistPreviewException) {
            throw failure
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            throw PlaylistPreviewException(playlistError(failure.message, link.isMix))
        }
    }

    suspend fun execute(ids: List<String>, authorized: Boolean = false): DownloadStatus = lock.withLock {
        context.withDownloadSession(authorized) { session -> download(ids, session) }
    }

    private suspend fun download(ids: List<String>, session: File?): DownloadStatus {
        val selected = selectedVideoIds(ids)
        if (selected.isEmpty()) return DownloadStatus("Selecione uma música disponível.", error = true)
        if (!initialize()) {
            return DownloadStatus(context.getString(R.string.download_integrity_error), error = true)
        }

        FFmpeg.init(context)
        val existing = storage.existingIds(selected.toSet())
        var saved = 0
        var skipped = 0
        var lastError: String? = null
        for ((index, id) in selected.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (id in existing) {
                skipped++
                continue
            }
            val label = if (selected.size > 1) "Música ${index + 1} de ${selected.size}"
                else "Baixando música"
            status(label)
            try {
                try {
                    downloadTrack(id, label, session, embedCover = true)
                } catch (failure: YoutubeDLException) {
                    currentCoroutineContext().ensureActive()
                    if (!isThumbnailFailure(failure.message)) throw failure
                    status("Capa indisponível. Salvando somente o áudio…")
                    downloadTrack(id, label, session, embedCover = false)
                }
                saved++
            } catch (failure: YoutubeDLException) {
                currentCoroutineContext().ensureActive()
                lastError = downloadError(failure.message)
                // One private or removed track shouldn't stop a whole playlist.
                if (failure.message.orEmpty().contains("HTTP Error 429")) break
            }
        }
        return downloadSummary(selected.size, saved, skipped, lastError)
    }

    private fun request(url: String, session: File?) = YoutubeDLRequest(url).apply {
        addOption("--ignore-config")
        addOption("--no-update")
        addOption("--no-remote-components")
        addOption("--socket-timeout", 20)
        addOption("--retries", 3)
        if (session != null) addOption("--cookies", session.absolutePath)
    }

    private suspend fun downloadTrack(id: String, label: String, session: File?, embedCover: Boolean) {
        val work = File(context.cacheDir, "youtube-audio")
        if (work.exists() && !work.deleteRecursively()) throw IOException()
        if (!work.mkdirs()) throw IOException()
        try {
            val request = request("https://www.youtube.com/watch?v=$id", session).apply {
                addOption("--no-playlist")
                addOption("--match-filter", "!is_live")
                addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
                addOption("--extract-audio")
                addOption("--audio-format", "m4a")
                addOption("--audio-quality", "0")
                addOption("--embed-metadata")
                if (embedCover) {
                    addOption("--embed-thumbnail")
                    addOption("--convert-thumbnails", "jpg")
                }
                addOption("--windows-filenames")
                addOption("--color", "never")
                addOption("--newline")
                addOption("--progress-template", "download:bytes:%(progress._percent_str)s")
                addOption("-o", File(work, "%(title).120B [%(id)s].%(ext)s").absolutePath)
            }
            // Interrupting execute() stops its subprocess, even if the UI has gone away.
            runInterruptible {
                YoutubeDL.execute(request, null, false) { _, _, line ->
                    downloadPercent(line)?.let { percent ->
                        if (percent == 100) status("Preparando áudio…") else status(label, percent)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            val audio = work.listFiles()?.singleOrNull {
                it.name.endsWith("[$id].m4a") && it.isFile && it.length() > 0
            } ?: throw YoutubeDLException("missing audio output")
            status("Salvando na biblioteca…")
            storage.publish(audio)
            LyricsRepository.prefetch(context, audio)
        } finally {
            work.deleteRecursively()
        }
    }
}

internal fun isThumbnailFailure(message: String?) = message.orEmpty().lineSequence().any { line ->
    line.contains("ERROR:", ignoreCase = true) && line.contains("thumbnail", ignoreCase = true)
}

internal fun downloadPercent(line: String): Int? {
    if (!line.startsWith("bytes:")) return null
    return line.substringAfter(':').trim().removeSuffix("%").toFloatOrNull()
        ?.takeIf { it in 0f..100f }?.toInt()
}

internal fun downloadSummary(total: Int, saved: Int, skipped: Int, lastError: String?): DownloadStatus {
    val ready = saved + skipped
    val message = when {
        ready == 0 -> lastError ?: "Não foi possível baixar a música."
        ready < total -> "$ready de $total na biblioteca. " + lastError.orEmpty()
        total == 1 && saved == 0 -> "Esta música já está na biblioteca."
        total == 1 -> "Música salva na biblioteca."
        saved == 0 -> "Todas as músicas já estão na biblioteca."
        saved == 1 -> "$total músicas na biblioteca • 1 nova"
        else -> "$total músicas na biblioteca • $saved novas"
    }
    return DownloadStatus(message, error = ready < total)
}
