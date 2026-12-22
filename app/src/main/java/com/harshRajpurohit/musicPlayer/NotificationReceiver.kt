package com.harshRajpurohit.musicPlayer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class NotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = PlayerActivity.musicService ?: return
        when (intent.action) {
            ApplicationClass.PREVIOUS -> service.prevNextSong(increment = false)
            ApplicationClass.NEXT -> service.prevNextSong(increment = true)
            ApplicationClass.PLAY -> service.playMusic()
            MusicService.PAUSE -> service.pauseMusic()
            ApplicationClass.EXIT -> service.stopPlayback()
        }
    }
}
