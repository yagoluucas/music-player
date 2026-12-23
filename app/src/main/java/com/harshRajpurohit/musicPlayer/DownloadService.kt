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
        val ids = intent?.getStringArrayListExtra(VIDEO_IDS)
        val authorized = intent?.getBooleanExtra(USE_SESSION, false) == true
        if (ids.isNullOrEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val initial = DownloadStatus("Preparando…", running = true)
        startForeground(NOTIFICATION_ID, notification(initial))
        mutableState.value = initial
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = try {
                withContext(Dispatchers.IO) {
                    YouTubeDownload(applicationContext) {
                        if (isActive) mutableState.value = it
                    }.execute(ids, authorized)
                }
            } catch (_: CancellationException) {
                DownloadStatus(if (timedOut) "Tempo de download esgotado." else "Operação cancelada.")
            } catch (failure: SessionUnavailable) {
                DownloadStatus(failure.message.orEmpty(), error = true)
            } catch (_: SecurityException) {
                DownloadStatus("Autorize o acesso aos arquivos nas configurações do app.", error = true)
            } catch (_: IOException) {
                DownloadStatus("Confira o espaço disponível para salvar a música.", error = true)
            } catch (failure: Exception) {
                DownloadStatus(downloadError(failure.message), error = true)
            }
            if (scope.isActive) {
                mutableState.value = result
                stopForeground(STOP_FOREGROUND_REMOVE)
                job = null
                stopSelf()
            }
        }
        return START_NOT_STICKY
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
                error = true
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
        private const val USE_SESSION = "use_session"
        private const val VIDEO_IDS = "video_ids"
        private const val CANCEL = "cancel"

        private val mutableState = MutableStateFlow(DownloadStatus())
        internal val state = mutableState.asStateFlow()

        internal fun start(context: Context, ids: List<String>, authorized: Boolean = false) {
            if (state.value.running || ids.isEmpty()) return
            // Freeze the selection. The service must never fetch the playlist again.
            val intent = Intent(context, DownloadService::class.java)
                .putStringArrayListExtra(VIDEO_IDS, ArrayList(ids))
                .putExtra(USE_SESSION, authorized)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: IllegalStateException) {
                mutableState.value = DownloadStatus("Abra o app e tente de novo.", error = true)
            }
        }

        internal fun clearResult() {
            if (!state.value.running) mutableState.value = DownloadStatus()
        }

        internal fun cancel(context: Context) {
            if (state.value.running) {
                context.startService(Intent(context, DownloadService::class.java).setAction(CANCEL))
            }
        }
    }
}
