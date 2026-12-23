package com.harshRajpurohit.musicPlayer

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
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

data class Playback(
    val track: Music, val isPlaying: Boolean, val sleepDeadline: Long? = null, val finished: Boolean = false
)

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

        private var store: PlaybackStore? = null
        private var starting = false
        private var pendingPosition = 0
        private var restoreCounter = false
        private var finished = false

        // Restore only a paused dock. Audio focus, foreground service and
        // playback notification wait for an explicit Play action.
        internal suspend fun restore(context: Context, library: Map<String, Music>? = null) {
            if (current.value != null || starting || !context.hasAudioAccess()) return
            val storage = PlaybackStore(context.applicationContext)
            val (saved, queue) = withContext(Dispatchers.IO) {
                val saved = storage.read() ?: return@withContext null
                val available = library ?: try {
                    context.readTracks(context.savedOrder()).associateBy(Music::id)
                } catch (_: SecurityException) {
                    return@withContext null
                }
                val queue = saved.restore(available, saved.cycle?.let(storage::heard).orEmpty()) ?: return@withContext null
                saved to queue
            } ?: return
            // A song selected while the library was loading always wins.
            if (current.value != null || starting) return
            store = storage
            PlayerActivity.musicListPA = queue.tracks
            PlayerActivity.songPosition = queue.index
            PlayerActivity.repeatMode = saved.repeatMode
            PlayerActivity.cycle = saved.cycle
            finished = saved.finished
            PlayerActivity.shuffled = saved.shuffled
            PlayNext.manualQueue = saved.manualQueue
            showPaused(queue.tracks[queue.index], queue.positionMs)
            if (queue.tracks.size != saved.ids.size) queueChanged()
        }

        private fun showPaused(track: Music, position: Int) {
            pendingPosition = position
            PlayerActivity.nowPlayingId = track.id
            current.value = Playback(track, false, finished = finished)
        }

        internal fun start(context: Context, position: Int = 0, resume: Boolean = false): Boolean {
            try {
                ContextCompat.startForegroundService(context, Intent(context, MusicService::class.java))
            } catch (_: SecurityException) {
                Toast.makeText(context, "Sem permissão para abrir este arquivo.", Toast.LENGTH_SHORT).show()
                return false
            } catch (_: IllegalStateException) {
                Toast.makeText(context, "Abra o app para iniciar a reprodução.", Toast.LENGTH_SHORT).show()
                return false
            }
            if (store == null) store = PlaybackStore(context.applicationContext)
            starting = true
            restoreCounter = resume
            finished = false
            pendingPosition = position
            return true
        }

        internal fun toggle(context: Context) {
            val service = PlayerActivity.musicService
            if (service != null) service.handlePlayPause()
            else if (!starting && current.value != null) {
                if (finished) {
                    if (start(context)) restartQueue()
                } else start(context, pendingPosition, resume = true)
            }
        }

        private fun nextIndex(increment: Boolean): Int? = queueStep(
            PlayerActivity.musicListPA, PlayerActivity.songPosition, increment, PlayerActivity.repeatMode,
            PlayerActivity.cycle?.let { store?.heard(it) }
        )

        private fun restartQueue() {
            finished = false
            // An explicit addition after the last song can extend a completed queue.
            val next = nextIndex(true)
            if (next == null) PlayerActivity.cycle?.let { store?.resetCycle(it) }
            PlayerActivity.songPosition = next ?: 0
            pendingPosition = 0
        }

        internal fun skip(increment: Boolean) {
            val service = PlayerActivity.musicService
            if (service != null) return service.prevNextSong(increment)
            if (current.value == null || starting) return
            val step = pausedStep(PlayerActivity.songPosition, nextIndex(increment), increment)
            PlayerActivity.songPosition = step.index
            finished = step.finished
            val track = PlayerActivity.musicListPA.getOrNull(step.index) ?: return
            showPaused(track, 0)
            checkpoint(newOccurrence = step.newOccurrence)
        }

        internal fun positionMs(): Int = if (starting) pendingPosition
            else PlayerActivity.musicService?.mediaPlayer?.currentPosition ?: pendingPosition

        internal fun seekToPosition(position: Int) {
            val state = current.value ?: return
            val service = PlayerActivity.musicService
            finished = false
            if (service?.mediaPlayer != null) return service.seekTo(position)
            pendingPosition = state.track.resumeOffset(position)
            checkpoint()
            current.value = state.copy(finished = false)
        }

        internal fun queueChanged(position: Int = positionMs()) {
            store?.saveQueue(PlayerActivity.musicListPA, PlayNext.manualQueue, PlayerActivity.shuffled)
            checkpoint(position)
        }

        internal fun checkpoint(position: Int = positionMs(), newOccurrence: Boolean = false) {
            val index = PlayerActivity.songPosition
            val track = PlayerActivity.musicListPA.getOrNull(index) ?: return
            store?.savePosition(track.id, index, position, PlayerActivity.repeatMode, PlayerActivity.cycle,
                finished, newOccurrence)
        }

        internal fun onTrackDeleted(id: String, queue: RemainingQueue) {
            val state = current.value ?: return
            val service = PlayerActivity.musicService
            if (state.track.id == id) {
                val heard = PlayerActivity.cycle?.let { store?.heard(it) }
                val next = queue.nextIndex(PlayerActivity.repeatMode, heard)
                val track = next?.let { queue.tracks.getOrNull(it) }
                if (track == null) {
                    if (service != null) service.stopPlayback()
                    else {
                        store?.clear()
                        PlayerActivity.nowPlayingId = ""
                        current.value = null
                    }
                    return
                }
                PlayerActivity.songPosition = requireNotNull(next)
                finished = false
                if (service != null) service.createMediaPlayer(startPlaying = service.playWhenReady)
                else showPaused(track, 0)
            }
            queueChanged()
        }
    }

    private val listening by lazy { ListeningRecorder(applicationContext) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var coverJob: Job? = null
    private var timerJob: Job? = null
    private var checkpointJob: Job? = null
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
        starting = false
        PlayerActivity.musicService = this
        createMediaPlayer(startAtMs = pendingPosition, resume = restoreCounter)
        return START_NOT_STICKY
    }

    private fun createMediaPlayer(startPlaying: Boolean = true, startAtMs: Int = 0, resume: Boolean = false) {
        val track = PlayerActivity.musicListPA.getOrNull(PlayerActivity.songPosition)
            ?: return stopPlayback()

        releasePlayer()
        listening.prepare(track, track.duration, resume)
        pendingPosition = startAtMs
        playWhenReady = startPlaying
        PlayerActivity.nowPlayingId = track.id
        checkpoint()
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
                    if (PlayerActivity.repeatMode == RepeatMode.ONE) {
                        listening.prepare(track, completed.duration.toLong())
                        completed.start()
                        listening.start()
                        checkpoint(0)
                        updateSessionState()
                    } else {
                        prevNextSong(increment = true)
                    }
                }
            }
            player.setOnPreparedListener { ready ->
                if (ready !== preparing) return@setOnPreparedListener
                // Do not play even a short burst of the beginning before the seek completes.
                if (pendingPosition in 1 until ready.duration) {
                    ready.setOnSeekCompleteListener { finishPreparation(it, track) }
                    ready.seekPrecisely(pendingPosition)
                } else finishPreparation(ready, track)
            }
            player.prepareAsync()
        } catch (_: Exception) {
            playbackError()
        }
    }

    private fun finishPreparation(ready: MediaPlayer, track: Music) {
        if (ready !== preparing) return
        preparing = null
        mediaPlayer = ready
        ready.setOnSeekCompleteListener {
            if (it === mediaPlayer) {
                checkpoint()
                updateSessionState()
                if (!playWhenReady) current.value = current.value?.copy(isPlaying = false, finished = finished)
            }
        }
        PlayerActivity.loudnessEnhancer = runCatching {
            LoudnessEnhancer(ready.audioSessionId).apply { enabled = true }
        }.getOrNull()
        if (playWhenReady) playMusic() else publish(false)
        if (mediaPlayer === ready) loadCover(track)
    }

    private fun MediaPlayer.seekPrecisely(position: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
        } else seekTo(position)
    }

    private fun playbackError() {
        Toast.makeText(this, "Não foi possível reproduzir esta música.", Toast.LENGTH_SHORT).show()
        stopPlayback()
    }

    fun playMusic() {
        if (finished) {
            restartQueue()
            createMediaPlayer()
            return
        }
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
        PlayerActivity.cycle?.let { store?.markHeard(it, PlayerActivity.nowPlayingId) }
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
        val next = nextIndex(increment)
        if (next == null) {
            if (!increment) {
                seekTo(0)
                return
            }
            finished = true
            if (mediaPlayer?.isPlaying == true) pauseMusic() else {
                playWhenReady = false
                AudioManagerCompat.abandonAudioFocusRequest(audioManager, focus)
                publish(false)
            }
            return
        }
        finished = false
        PlayerActivity.songPosition = next
        createMediaPlayer()
    }

    fun seekTo(position: Int) {
        val player = mediaPlayer ?: return
        finished = false
        val target = position.coerceIn(0, player.duration.coerceAtLeast(0))
        player.seekPrecisely(target)
        checkpoint(target)
    }

    internal fun historyChanged(clear: Boolean = false) {
        listening.sample(pause = true)
        if (clear) current.value?.track?.let { listening.prepare(it, it.duration) }
        if (PlayerActivity.isPlaying) listening.start()
    }

    private fun publish(playing: Boolean) {
        val state = current.value ?: return
        PlayerActivity.isPlaying = playing && mediaPlayer != null
        if (PlayerActivity.isPlaying) listening.start() else listening.sample(pause = true)
        checkpoint()
        checkpointJob?.cancel()
        if (PlayerActivity.isPlaying) checkpointJob = scope.launch {
            while (true) {
                delay(5_000L)
                listening.sample()
                checkpoint()
            }
        }
        current.value = state.copy(isPlaying = playing, finished = finished)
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
                    state, positionMs().toLong(),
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
        listening.release()
        checkpointJob?.cancel()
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
        finished = false
        if (PlayerActivity.musicService === this) PlayerActivity.musicService = null
        current.value = null
    }

    fun stopPlayback() {
        // Explicit Stop/Encerrar dismisses the saved session too.
        clearPlayback()
        store?.clear()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        checkpoint()
        if (!playWhenReady) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        headphones.stop()
        if (current.value != null) checkpoint()
        clearPlayback()
        scope.cancel()
        session.release()
        super.onDestroy()
    }
}
