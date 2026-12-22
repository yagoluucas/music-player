package com.harshRajpurohit.musicPlayer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class UpdateJobService : JobService() {
    companion object {
        private const val CHANNEL = "app_updates"
        private const val JOB_ID = 2200

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(TimeUnit.HOURS.toMillis(12))
                .build()
            try {
                scheduler.schedule(job)
            } catch (_: IllegalStateException) {
                // The OS can limit scheduled work. In-app checks still work.
            }
        }
    }

    private val scope = CoroutineScope(Dispatchers.Main)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val manager = getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, getString(R.string.updates_channel), NotificationManager.IMPORTANCE_DEFAULT
            ))
            if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE)
                return false
        }
        work = scope.launch {
            val update = AppUpdates.check(this@UpdateJobService)
            if (update is ReleaseChecker.Result.Available && !AppUpdates.wasShown(this@UpdateJobService, update.version)) {
                notifyUpdate(manager, update.version)
            }
            jobFinished(params, false)
        }
        return true
    }

    private fun notifyUpdate(manager: NotificationManager, version: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val action = Intent(this, SettingsActivity::class.java).putExtra(AppUpdates.CHECK_NOW, true)
        val pending = PendingIntent.getActivity(this, 0, action,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.download_arrow)
            .setContentTitle(getString(R.string.update_available, version))
            .setContentText(getString(R.string.update_notification))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(AppUpdates.NOTIFICATION_ID, notification)
        AppUpdates.shown(this, version)
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
