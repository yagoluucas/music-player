package com.harshRajpurohit.musicPlayer

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.ReleaseChecker.Result
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

internal object AppUpdates {
    const val CHECK_NOW = "check_app_update"
    const val NOTIFICATION_ID = 2213
    private val checking = Mutex()
    private val interval = TimeUnit.HOURS.toMillis(6)
    private fun prefs(context: Context) = context.getSharedPreferences("app_updates", Context.MODE_PRIVATE)

    // Background checks and app launches share a throttle. Manual checks are always allowed.
    suspend fun check(context: Context, manual: Boolean = false): Result? = checking.withLock {
        val state = prefs(context)
        val now = System.currentTimeMillis()
        val last = state.getLong("checked", 0)
        if (!manual && now - last in 0 until interval) return@withLock null
        val result = withContext(Dispatchers.IO) { ReleaseChecker.check(BuildConfig.VERSION_NAME) }
        when (result) {
            Result.Unavailable -> Unit
            is Result.Available -> {
                // A screen closed during a check has not yet presented the update.
                if (manual || !wasShown(context, result.version)) return@withLock result
            }
            else -> context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        }
        state.edit().putLong("checked", now).apply()
        if (result is Result.Available) null else result
    }

    fun wasShown(context: Context, version: String) = prefs(context).getString("shown", null) == version

    fun shown(context: Context, version: String) {
        prefs(context).edit().putString("shown", version)
            .putLong("checked", System.currentTimeMillis()).apply()
    }

    fun onLaunch(activity: AppCompatActivity) {
        UpdateJobService.schedule(activity)
        activity.lifecycleScope.launch {
            val result = check(activity) as? Result.Available ?: return@launch
            activity.lifecycle.withResumed {
                if (!activity.isFinishing && !wasShown(activity, result.version)) prompt(activity, result)
            }
        }
    }

    fun prompt(activity: AppCompatActivity, update: Result.Available) {
        activity.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_available, update.version))
            .setMessage(R.string.update_note)
            .setNegativeButton(R.string.update_later, null)
            .setPositiveButton(R.string.download_update_apk) { _, _ ->
                // The validated GitHub URL is opened by the OS. No installer permissions.
                val open = Intent(Intent.ACTION_VIEW, Uri.parse(update.apkUrl))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                try {
                    activity.startActivity(open)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(activity, R.string.update_browser, Toast.LENGTH_LONG).show()
                } catch (_: SecurityException) {
                    Toast.makeText(activity, R.string.update_browser, Toast.LENGTH_LONG).show()
                }
            }.show()
        shown(activity, update.version)
    }
}
