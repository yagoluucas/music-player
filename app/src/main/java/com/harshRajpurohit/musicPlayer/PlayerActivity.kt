package com.harshRajpurohit.musicPlayer

import android.content.ClipData
import android.content.ContentUris
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.databinding.ActivityPlayerBinding
import com.harshRajpurohit.musicPlayer.databinding.AudioBoosterBinding
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PlayerActivity : AppCompatActivity() {
    companion object {
        var musicListPA = arrayListOf<Music>()
        var songPosition = 0
        var isPlaying = false
        var musicService: MusicService? = null
        internal var repeatMode = RepeatMode.QUEUE
        internal var cycle: String? = null
        var shuffled = false
        var nowPlayingId = ""
        var loudnessEnhancer: LoudnessEnhancer? = null
    }

    private lateinit var binding: ActivityPlayerBinding
    private val lyrics by lazy { LyricsPanel(this, binding) }
    private var displayedTrack: Music? = null
    private var dragging = false
    private val accent by lazy { MaterialColors.getColor(binding.root, R.attr.themeColor) }
    private val muted by lazy { ContextCompat.getColor(this, R.color.ink_muted) }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        lyrics.bind()
        setupControls()

        // Restoring the screen must not restart a track or undo a headset pause.
        if (savedInstanceState == null) openRequest(intent)
        else if (MusicService.playback.value == null) lifecycleScope.launch {
            MusicService.restore(this@PlayerActivity)
            if (MusicService.playback.value == null) finish()
        }

        MusicService.playback.observe(this) { state ->
            if (state != null) render(state)
            else if (displayedTrack != null) finish()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    updatePosition()
                    delay(250L)
                }
            }
        }
    }

    override fun onStop() {
        if (MusicService.playback.value != null) MusicService.checkpoint()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openRequest(intent)
    }

    private fun openRequest(request: Intent) {
        val source = request.getStringExtra("class")
        val tracks = when (source) {
            "Selection" -> {
                val selection = PlaySelection.take(request.getStringExtra("selectionToken")) ?: return finish()
                playQueue(selection.tracks, selection.index, shuffle = false, keepQueue = false,
                    positionMs = selection.positionMs)
                return
            }
            "NowPlaying" -> {
                if (MusicService.playback.value == null) finish()
                return
            }
            "MusicAdapterSearch" -> MainActivity.musicListSearch
            "MusicAdapter", "MainActivity" -> MainActivity.MusicListMA
            "FavouriteAdapter", "FavouriteShuffle" -> FavouriteActivity.favouriteSongs.downloadedOnly()
            "PlaylistDetailsAdapter", "PlaylistDetailsShuffle" ->
                PlaylistActivity.musicPlaylist.ref.getOrNull(PlaylistDetails.currentPlaylistPos)
                    ?.playlist.orEmpty().downloadedOnly()
            "PlayNext" -> PlayNext.visibleQueue
            else -> emptyList()
        }
        val shuffle = source == "MainActivity" || source == "FavouriteShuffle" || source == "PlaylistDetailsShuffle"
        if (shuffle) {
            val mode = shuffleMode()
            val scope = if (mode == ShuffleMode.CYCLE) {
                val name = if (source == "PlaylistDetailsShuffle")
                    PlaylistActivity.musicPlaylist.ref.getOrNull(PlaylistDetails.currentPlaylistPos)?.name else null
                cycleScope(source.orEmpty(), name)
            } else null
            val heard = scope?.let { PlaybackStore(this).heard(it) }.orEmpty()
            val plan = planShuffle(tracks, mode, recentIds(), heard)
            playQueue(plan.tracks, plan.index, shuffle = true, keepQueue = false,
                scope = scope, resetCycle = plan.reset)
        } else {
            playQueue(tracks, request.getIntExtra("index", 0), shuffle = false, keepQueue = source == "PlayNext")
        }
    }

    private fun playQueue(
        tracks: List<Music>, index: Int, shuffle: Boolean, keepQueue: Boolean, positionMs: Int = 0,
        scope: String? = null, resetCycle: Boolean = false
    ) {
        val track = tracks.getOrNull(index)
        if (track == null) {
            message("Nenhuma música disponível.")
            finish()
            return
        }
        if (!MusicService.start(this, positionMs)) {
            finish()
            return
        }
        // onStartCommand runs on this same main thread after the request returns.
        musicListPA = ArrayList(tracks)
        songPosition = index
        if (!keepQueue) {
            if (scope != null) {
                repeatMode = RepeatMode.STOP
                if (resetCycle) PlaybackStore(this).resetCycle(scope)
            } else if (cycle != null) repeatMode = RepeatMode.QUEUE
            cycle = scope
            shuffled = shuffle
            PlayNext.manualQueue = false
        }
        MusicService.queueChanged(position = positionMs)
    }

    private fun setupControls() = with(binding) {
        songNamePA.isSelected = true
        backBtnPA.setOnClickListener { finish() }
        queueBtnPA.setOnClickListener { startActivity(Intent(this@PlayerActivity, PlayNext::class.java)) }
        playPauseBtnPA.setOnClickListener { MusicService.toggle(this@PlayerActivity) }
        previousBtnPA.setOnClickListener { MusicService.skip(increment = false) }
        nextBtnPA.setOnClickListener { MusicService.skip(increment = true) }
        repeatBtnPA.setOnClickListener {
            val modes = RepeatMode.entries
            MaterialAlertDialogBuilder(this@PlayerActivity)
                .setTitle(if (cycle != null) "Sem repetir até o fim" else "Repetição")
                .setSingleChoiceItems(modes.map { it.label }.toTypedArray(), repeatMode.ordinal) { dialog, index ->
                    repeatMode = modes[index]
                    if (repeatMode != RepeatMode.STOP) cycle = null
                    MusicService.checkpoint()
                    renderRepeat()
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        favouriteBtnPA.setOnClickListener {
            val track = displayedTrack ?: return@setOnClickListener
            val songs = FavouriteActivity.favouriteSongs
            if (!songs.removeAll { it.id == track.id }) songs.add(track)
            saveLibrary()
            renderFavourite(track)
        }
        shareBtnPA.setOnClickListener {
            displayedTrack?.let { track ->
                MaterialAlertDialogBuilder(this@PlayerActivity)
                    .setTitle(track.title)
                    .setItems(arrayOf(getString(R.string.pla_add), getString(R.string.share_btn))) { _, i ->
                        if (i == 0) choosePlaylist(track) else share(track)
                    }
                    .show()
            }
        }
        equalizerBtnPA.setOnClickListener { openEqualizer() }
        boosterBtnPA.setOnClickListener { showBooster() }
        timerBtnPA.setOnClickListener { showSleepTimer() }
        seekBarPA.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }

            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                tvSeekBarStart.text = formatDuration(progress.toLong())
                if (!dragging) MusicService.seekToPosition(progress)
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                MusicService.seekToPosition(bar.progress)
            }
        })
    }

    private fun render(state: Playback) = with(binding) {
        val track = state.track
        if (displayedTrack != track) {
            displayedTrack = track
            lyrics.onTrackChanged(track)
            songNamePA.text = track.title
            songArtistPA.text = track.displayArtist
            songImgPA.loadCover(track)
            renderFavourite(track)
        }
        headingPA.setText(if (state.finished) R.string.queue_finished else R.string.now_playing)
        playPauseBtnPA.setIconResource(when {
            state.finished -> R.drawable.repeat_icon
            state.isPlaying -> R.drawable.pause_icon
            else -> R.drawable.play_icon
        })
        playPauseBtnPA.contentDescription = when {
            state.finished -> "Recomeçar a fila"
            state.isPlaying -> "Pausar"
            else -> "Reproduzir"
        }
        timerBtnPA.setColorFilter(if (state.sleepDeadline != null) accent else muted)
        renderRepeat()
        val duration = musicService?.mediaPlayer?.duration ?: track.duration.toInt()
        seekBarPA.max = duration.coerceAtLeast(0)
        tvSeekBarEnd.text = formatDuration(seekBarPA.max.toLong())
        updatePosition()
    }

    private fun updatePosition() {
        if (dragging) return
        val position = MusicService.positionMs()
        lyrics.updatePosition(position)
        binding.seekBarPA.progress = position
        binding.tvSeekBarStart.text = formatDuration(position.toLong())
    }

    private fun renderRepeat() = with(binding.repeatBtnPA) {
        setImageResource(if (repeatMode == RepeatMode.ONE) R.drawable.repeat_one_icon else R.drawable.repeat_icon)
        setColorFilter(if (repeatMode == RepeatMode.STOP) muted else accent)
        contentDescription = "Repetição · " + repeatMode.label
    }

    private fun renderFavourite(track: Music) = with(binding.favouriteBtnPA) {
        val saved = FavouriteActivity.favouriteSongs.any { it.id == track.id }
        setImageResource(if (saved) R.drawable.favourite_icon else R.drawable.favourite_empty_icon)
        setColorFilter(if (saved) accent else muted)
        contentDescription = if (saved) "Remover dos favoritos" else "Adicionar aos favoritos"
    }

    private fun showSleepTimer() {
        val service = musicService ?: return message("Dê play para iniciar o temporizador.")
        val deadline = MusicService.playback.value?.sleepDeadline
        val remaining = deadline?.let { ((it - SystemClock.elapsedRealtime() + 59_999) / 60_000).coerceAtLeast(1) }
        val choices = listOf(15, 30, 60)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (remaining == null) "Temporizador" else "Pausa em ${remaining} min")
            .setItems(choices.map { "$it minutos" }.toTypedArray()) { _, index ->
                service.setSleepTimer(choices[index])
                message("A música vai pausar em ${choices[index]} minutos.")
            }
            .setNegativeButton("Fechar", null)
        if (deadline != null) dialog.setNeutralButton("Cancelar temporizador") { _, _ ->
            service.setSleepTimer(null)
        }
        dialog.show()
    }

    private fun showBooster() {
        val gain = runCatching { loudnessEnhancer?.targetGain }.getOrNull()
            ?: return message("O reforço de volume não está disponível.")
        val controls = AudioBoosterBinding.inflate(layoutInflater)
        val bar = controls.verticalBar
        bar.progress = gain.toInt() / 100
        controls.progressText.text = "+${bar.progress} dB"
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                controls.progressText.text = "+$progress dB"
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        MaterialAlertDialogBuilder(this)
            .setTitle("Reforço de volume")
            .setView(controls.root)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Aplicar") { _, _ ->
                runCatching { loudnessEnhancer?.setTargetGain(bar.progress * 100) }
                    .onFailure { message("Não foi possível ajustar o volume.") }
            }
            .show()
    }

    private fun openEqualizer() {
        val audioSession = musicService?.mediaPlayer?.audioSessionId ?: return message("Dê play para abrir o equalizador.")
        val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSession)
            .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        runCatching { startActivity(intent) }.onFailure { message("Equalizador indisponível neste aparelho.") }
    }

    private fun choosePlaylist(track: Music) {
        val lists = PlaylistActivity.musicPlaylist.ref.toList()
        val choices = listOf(getString(R.string.new_playlist)) + lists.map { it.name }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pla_add)
            .setItems(choices.toTypedArray()) { _, i ->
                if (i == 0) {
                    showCreatePlaylist(listOf(track)) { message("Playlist criada") }
                } else {
                    val list = lists[i - 1]
                    if (list.playlist.any { it.id == track.id }) {
                        message("A música já está nesta playlist")
                    } else {
                        list.playlist.add(track)
                        saveLibrary()
                        message("Adicionada a " + list.name)
                    }
                }
            }
            .show()
    }

    private fun share(track: Music) {
        val uri = if (track.path.startsWith("content://")) Uri.parse(track.path)
        else ContentUris.withAppendedId(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            track.id.toLongOrNull() ?: return message("Arquivo indisponível.")
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(track.title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(send, "Compartilhar música")) }
            .onFailure { message("Não foi possível compartilhar esta música.") }
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
