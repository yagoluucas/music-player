package com.harshRajpurohit.musicPlayer

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.lifecycle.Observer

class ApplicationClass : Application() {
    companion object {
        const val CHANNEL_ID = "MusicNotification"
        const val PLAY = "play"
        const val NEXT = "next"
        const val PREVIOUS = "previous"
        const val EXIT = "exit"
    }

    override fun onCreate() {
        super.onCreate()
        prepareSessionStorage()
        registerCoverLoader(this)
        restoreLibrary()
        MainActivity.themeIndex = getSharedPreferences("THEMES", MODE_PRIVATE)
            .getInt("themeIndex", 4).coerceIn(MainActivity.currentTheme.indices)

        // A single application-scoped observer also records changes made from the lock screen.
        MusicService.playback.observeForever(Observer { state ->
            if (!historyPaused && state?.isPlaying == true && PlayerActivity.isPlaying) rememberTrack(state.track.id)
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Reprodução", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }
}
