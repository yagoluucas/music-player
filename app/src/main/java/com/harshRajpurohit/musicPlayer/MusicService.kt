package com.harshRajpurohit.musicPlayer

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.IBinder
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import androidx.media.app.NotificationCompat.MediaStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Playback(val track: Music, val isPlaying: Boolean, val sleepDeadline: Long? = null)

internal fun isAudioFocusLoss(change: Int) =
    change == AudioManager.AUDIOFOCUS_LOSS ||
        change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
        change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK

class MusicService : Service(), AudioManager.OnAudioFocusChangeListener {
    companion object {
        private const val NOTIFICATION_ID = 13
        const val PAUSE = "pause"

        private val current = MutableLiveData<Playback?>(null)
        val playback: LiveData<Playback?> = current
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var coverJob: Job? = null
    private var timerJob: Job? = null
    private var cover: Bitmap? = null
    private lateinit var session: MediaSessionCompat
    private lateinit var headphones: HeadphoneMonitor
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val focus = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
        .setOnAudioFocusChangeListener(this)
        .setWillPauseWhenDucked(true)
        .build()

    // Views can read the position only after preparation has finished.
    var mediaPlayer: MediaPlayer? = null
        private set
    private var preparing: MediaPlayer? = null
    private var playWhenReady = false

    override fun onCreate() {
        super.onCreate()
        headphones = HeadphoneMonitor(this, audioManager, ::pauseMusic)
        headphones.start()
        session = MediaSessionCompat(this, "MusicService")
        session.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() = playMusic()
            override fun onPause() = pauseMusic()
            override fun onStop() = stopPlayback()
            override fun onSkipToNext() = prevNextSong(increment = true)
            override fun onSkipToPrevious() = prevNextSong(increment = false)
            override fun onSeekTo(pos: Long) = seekTo(pos.toInt())
        })
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        PlayerActivity.musicService = this
        createMediaPlayer()
        // The queue is in memory. A fresh process has no track to resume.
        return START_NOT_STICKY
    }

    internal fun onTrackDeleted(id: String) {
        if (current.value?.track?.id == id) createMediaPlayer(startPlaying = playWhenReady)
    }

    private fun createMediaPlayer(startPlaying: Boolean = true) {
        val track = PlayerActivity.musicListPA.getOrNull(PlayerActivity.songPosition)
            ?: return stopPlayback()

        releasePlayer()
        playWhenReady = startPlaying
        PlayerActivity.nowPlayingId = track.id
        current.value = Playback(track, startPlaying, current.value?.sleepDeadline)
        session.isActive = true
        updateSessionState()
        showNotification(track)

        try {
            val player = MediaPlayer()
            preparing = player
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            if (track.path.startsWith("content://")) {
                player.setDataSource(this, Uri.parse(track.path))
            } else {
                player.setDataSource(track.path)
            }
            player.setOnErrorListener { failed, _, _ ->
                if (failed === preparing || failed === mediaPlayer) playbackError()
                true
            }
            player.setOnCompletionListener { completed ->
                if (completed === mediaPlayer && PlayerActivity.isPlaying) {
                    if (PlayerActivity.repeat) {
                        completed.start()
                        updateSessionState()
                    } else {
                        prevNextSong(increment = true)
                    }
                }
            }
            player.setOnSeekCompleteListener { if (it === mediaPlayer) updateSessionState() }
            player.setOnPreparedListener { ready ->
                if (ready !== preparing) return@setOnPreparedListener
                preparing = null
                mediaPlayer = ready
                PlayerActivity.loudnessEnhancer = runCatching {
                    LoudnessEnhancer(ready.audioSessionId).apply { enabled = true }
                }.getOrNull()
                if (playWhenReady) playMusic() else publish(false)
                if (mediaPlayer === ready) loadCover(track)
            }
            player.prepareAsync()
        } catch (_: Exception) {
            playbackError()
        }
    }

    private fun playbackError() {
        Toast.makeText(this, "Não foi possível reproduzir esta música.", Toast.LENGTH_SHORT).show()
        stopPlayback()
    }

    fun playMusic() {
        playWhenReady = true
        val player = mediaPlayer ?: return publish(true)
        if (PlayerActivity.isPlaying) return
        if (AudioManagerCompat.requestAudioFocus(audioManager, focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            playWhenReady = false
            publish(false)
            return
        }
        try {
            player.start()
        } catch (_: IllegalStateException) {
            return playbackError()
        }
        publish(true)
    }

    fun pauseMusic() {
        // A disconnection or focus loss can also arrive during prepareAsync().
        if (!playWhenReady) return
        playWhenReady = false
        try {
            mediaPlayer?.pause()
        } catch (_: IllegalStateException) {
            return playbackError()
        }
        AudioManagerCompat.abandonAudioFocusRequest(audioManager, focus)
        publish(false)
    }

    override fun onAudioFocusChange(focusChange: Int) {
        if (isAudioFocusLoss(focusChange)) pauseMusic()
    }

    fun handlePlayPause() {
        if (playWhenReady) pauseMusic() else playMusic()
    }

    fun setSleepTimer(minutes: Int?) {
        val state = current.value ?: return
        timerJob?.cancel()
        val millis = minutes?.times(60_000L)
        current.value = state.copy(sleepDeadline = millis?.let { SystemClock.elapsedRealtime() + it })
        timerJob = millis?.let {
            scope.launch {
                delay(it)
                current.value = current.value?.copy(sleepDeadline = null)
                pauseMusic()
            }
        }
    }

    fun prevNextSong(increment: Boolean) {
        if (PlayerActivity.musicListPA.isEmpty()) return
        setSongPosition(increment)
        createMediaPlayer()
    }

    fun seekTo(position: Int) {
        val player = mediaPlayer ?: return
        player.seekTo(position.coerceIn(0, player.duration.coerceAtLeast(0)))
    }

    private fun publish(playing: Boolean) {
        val state = current.value ?: return
        PlayerActivity.isPlaying = playing && mediaPlayer != null
        current.value = state.copy(isPlaying = playing)
        updateSessionState()
        showNotification(state.track)
    }

    private fun updateSessionState() {
        val player = mediaPlayer
        val state = when {
            !playWhenReady -> PlaybackStateCompat.STATE_PAUSED
            player == null -> PlaybackStateCompat.STATE_BUFFERING
            else -> PlaybackStateCompat.STATE_PLAYING
        }
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(
                    state, player?.currentPosition?.toLong() ?: 0L,
                    if (state == PlaybackStateCompat.STATE_PLAYING) 1f else 0f
                )
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SEEK_TO
                ).build()
        )
    }

    private fun loadCover(track: Music) {
        coverJob = scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching { track.notificationCover(applicationContext) }.getOrNull()
            }
            if (bitmap != null && current.value?.track == track) {
                cover = bitmap
                showNotification(track)
            }
        }
    }

    private fun action(name: String) = PendingIntent.getBroadcast(
        this, 0, Intent(this, NotificationReceiver::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE
    )

    private fun showNotification(track: Music) {
        val playing = playWhenReady
        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.displayArtist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, track.album)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, mediaPlayer?.duration?.toLong() ?: track.duration)
        cover?.let { metadata.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it) }
        session.setMetadata(metadata.build())

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, ApplicationClass.CHANNEL_ID)
            .setContentIntent(openApp)
            .setContentTitle(track.title)
            .setContentText(track.displayArtist)
            .setSmallIcon(R.drawable.music_icon)
            .setLargeIcon(cover)
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .addAction(R.drawable.previous_icon, "Anterior", action(ApplicationClass.PREVIOUS))
            .addAction(
                if (playing) R.drawable.pause_icon else R.drawable.play_icon,
                if (playing) "Pausar" else "Reproduzir",
                action(if (playing) PAUSE else ApplicationClass.PLAY)
            )
            .addAction(R.drawable.next_icon, "Próxima", action(ApplicationClass.NEXT))
            .addAction(R.drawable.exit_icon, "Encerrar", action(ApplicationClass.EXIT))
            .build()
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun releasePlayer() {
        coverJob?.cancel()
        cover = null
        playWhenReady = false
        PlayerActivity.isPlaying = false
        PlayerActivity.loudnessEnhancer?.release()
        PlayerActivity.loudnessEnhancer = null
        preparing?.release()
        preparing = null
        mediaPlayer?.release()
        mediaPlayer = null
    }

    private fun clearPlayback() {
        timerJob?.cancel()
        releasePlayer()
        AudioManagerCompat.abandonAudioFocusRequest(audioManager, focus)
        session.isActive = false
        PlayerActivity.nowPlayingId = ""
        if (PlayerActivity.musicService === this) PlayerActivity.musicService = null
        current.value = null
    }

    fun stopPlayback() {
        clearPlayback()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!playWhenReady) stopPlayback()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        headphones.stop()
        clearPlayback()
        scope.cancel()
        session.release()
        super.onDestroy()
    }
}
