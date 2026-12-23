package com.harshRajpurohit.musicPlayer

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class DownloadService : Service() {
    private val scope = MainScope()
    private var job: Job? = null
    private var timedOut = false
    private var interrupted: DownloadResult? = null

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        val notifications = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW)
            )
        }
        scope.launch {
            var lastUpdate = 0L
            state.collect { value ->
                if (value.running && SystemClock.elapsedRealtime() - lastUpdate > 750 &&
                    (Build.VERSION.SDK_INT < 33 ||
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
                ) {
                    notifications.notify(NOTIFICATION_ID, notification(value))
                    lastUpdate = SystemClock.elapsedRealtime()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) {
            job?.cancel() ?: stopSelf()
            return START_NOT_STICKY
        }
        if (job != null) return START_NOT_STICKY
        val request = pending
        pending = null
        if (request == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        interrupted = request.previous
        val initial = DownloadStatus("Preparando…", running = true)
        startForeground(NOTIFICATION_ID, notification(initial))
        mutableState.value = initial
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = try {
                val status = transfer(request)
                if (request.batch.isPlaylist) completeSelection(request.batch, status) else status
            } catch (_: CancellationException) {
                DownloadStatus(if (timedOut) "Tempo de download esgotado." else "Operação cancelada.")
            } catch (_: Exception) {
                DownloadStatus("Não foi possível conferir a biblioteca. Atualize a lista e tente de novo.", error = true)
            }
            if (scope.isActive) {
                mutableState.value = result.copy(result = result.result ?: interrupted)
                interrupted = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                job = null
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun transfer(request: Request): DownloadStatus = withContext(Dispatchers.IO) {
        val ids = request.batch.toDownload
        if (ids.isEmpty()) return@withContext DownloadStatus("Todas as músicas já estão na biblioteca.")
        try {
            YouTubeDownload(applicationContext) {
                if (isActive) mutableState.value = it
            }.execute(ids, request.authorized)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: SessionUnavailable) {
            DownloadStatus(failure.message.orEmpty(), error = true)
        } catch (_: SecurityException) {
            DownloadStatus("Autorize o acesso aos arquivos nas configurações do app.", error = true)
        } catch (_: IOException) {
            DownloadStatus("Confira o espaço disponível para salvar a música.", error = true)
        } catch (failure: Exception) {
            DownloadStatus(downloadError(failure.message), error = true)
        }
    }

    private suspend fun completeSelection(batch: DownloadBatch, status: DownloadStatus): DownloadStatus {
        val result = withContext(Dispatchers.IO) {
            val storage = DownloadStorage(applicationContext)
            val ids = batch.selectedIds.toSet()
            var result = batch.resolve(storage.indexedDownloads(ids))
            // On Android 7–9 MediaScannerConnection publishes the content URI asynchronously.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && result.missing.isNotEmpty()) {
                val owned = storage.existingIds(ids)
                for (wait in listOf(200L, 400L, 800L, 1_600L)) {
                    if (result.missing.none(owned::contains)) break
                    delay(wait)
                    result = batch.resolve(storage.indexedDownloads(ids))
                }
            }
            result
        }
        // Mutate the same in-memory library as the playlist editor, on the main thread.
        val created = result.createIn(PlaylistActivity.musicPlaylist)
        val message = when {
            result.missing.isNotEmpty() -> {
                val reason = if (status.error) status.message else "Algumas faixas ainda não aparecem na biblioteca."
                if (batch.playlistName == null) reason else "$reason A playlist aguarda as pendentes."
            }
            batch.playlistName == null -> status.message
            created -> {
                saveLibrary()
                "Playlist criada com as músicas selecionadas."
            }
            else -> "O nome já está em uso. As músicas continuam na biblioteca."
        }
        return status.copy(message = message, result = result,
            error = result.missing.isNotEmpty() || (batch.playlistName != null && !created))
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        timedOut = true
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (state.value.running) {
            mutableState.value = DownloadStatus(
                if (timedOut) "Tempo de download esgotado." else "Download interrompido.",
                error = true, result = interrupted
            )
        }
        super.onDestroy()
    }

    private fun notification(status: DownloadStatus): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = Intent(this, BaixarMusicas::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        val cancel = Intent(this, DownloadService::class.java).setAction(CANCEL)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloads")
            .setContentText(status.message)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, flags))
            .setProgress(100, status.progress ?: 0, status.progress == null)
            .addAction(0, "Cancelar", PendingIntent.getService(this, 0, cancel, flags))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "audio_downloads"
        private const val NOTIFICATION_ID = 503
        // The service runs in this process with START_NOT_STICKY. Never marshal thousands of
        // titles via Binder, nor resume an authorized operation after process death.
        private data class Request(
            val batch: DownloadBatch, val authorized: Boolean, val previous: DownloadResult?
        )
        private var pending: Request? = null
        private const val CANCEL = "cancel"

        private val mutableState = MutableStateFlow(DownloadStatus())
        internal val state = mutableState.asStateFlow()

        internal fun start(context: Context, batch: DownloadBatch, authorized: Boolean = false) {
            if (state.value.running || pending != null || batch.selectedIds.isEmpty()) return
            val previous = state.value.result?.takeIf { it.missing.isNotEmpty() }
            pending = Request(batch, authorized, previous)
            try {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
                mutableState.value = DownloadStatus("Preparando…", running = true)
            } catch (_: IllegalStateException) {
                pending = null
                mutableState.value = DownloadStatus("Abra o app e tente de novo.", error = true, result = previous)
            }
        }

        internal fun clearResult() {
            // A paste, share or change of radio button must not discard a pending retry.
            if (!state.value.running && state.value.result?.missing.isNullOrEmpty()) {
                mutableState.value = DownloadStatus()
            }
        }

        internal fun cancel(context: Context) {
            if (state.value.running) {
                context.startService(Intent(context, DownloadService::class.java).setAction(CANCEL))
            }
        }
    }
}
