package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.databinding.ActivityListeningBinding
import com.harshRajpurohit.musicPlayer.databinding.MusicViewBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

internal fun AppCompatActivity.showLibraryMenu(anchor: View) {
    val host = this
    PopupMenu(this, anchor).apply {
        menu.add(R.string.listening_title).setOnMenuItemClickListener {
            startActivity(Intent(host, ListeningActivity::class.java))
            true
        }
        menu.add(R.string.listening_mix).setOnMenuItemClickListener {
            if (statsEnabled) showMixes()
            else startActivity(Intent(host, ListeningActivity::class.java).putExtra("mixes", true))
            true
        }
        menu.add(R.string.settings).setOnMenuItemClickListener {
            startActivity(Intent(host, SettingsActivity::class.java))
            true
        }
    }.show()
}

private fun AppCompatActivity.showMixes() {
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.listening_mix)
        .setItems(R.array.listening_mixes) { _, choice ->
            lifecycleScope.launch {
                val totals = ListeningHistory.read(applicationContext, if (choice == 0) 30 else 0)
                if (totals == null) return@launch notice(R.string.listening_unavailable)
                val favourites = FavouriteActivity.favouriteSongs.mapTo(hashSetOf()) { it.id }
                val tracks = withContext(Dispatchers.IO) {
                    val library = try { readTracks(savedOrder()) } catch (_: SecurityException) { emptyList() }
                    val summary = ListeningSummary(totals, library)
                    when (choice) {
                        0 -> summary.top.map { it.track }
                        1 -> summary.rediscover()
                        2 -> summary.discover()
                        else -> summary.favouriteMix(favourites)
                    }.take(30)
                }
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                if (tracks.isEmpty()) notice(R.string.listening_empty) else playSelection(tracks)
            }
        }.setNegativeButton(R.string.cancel, null).show()
}

private fun Context.notice(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

class ListeningActivity : AppCompatActivity() {
    private lateinit var binding: ActivityListeningBinding
    private val prefs by lazy { getSharedPreferences("HISTORY", MODE_PRIVATE) }
    private var query: Job? = null
    private var lastRanking = emptyList<RankedSong>()
    private var lastArtists = emptyList<Pair<String, Long>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        binding = ActivityListeningBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.back.setOnClickListener { finish() }
        binding.period.check(savedInstanceState?.getInt("range", R.id.month) ?: R.id.month)
        binding.period.setOnCheckedStateChangeListener { _, _ -> render() }
        binding.enable.setOnClickListener {
            prefs.edit().putBoolean("statistics", true).putBoolean("paused", false)
                .putLong("since", System.currentTimeMillis()).apply()
            PlayerActivity.musicService?.historyChanged()
            render()
            if (intent.getBooleanExtra("mixes", false)) {
                intent.removeExtra("mixes")
                showMixes()
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ListeningHistory.revision.drop(1).collect {
                    if (statsEnabled) render(refresh = true)
                }
            }
        }
        binding.manage.setOnClickListener { manage() }
        binding.mixes.setOnClickListener { showMixes() }
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putInt("range", binding.period.checkedChipId)
        super.onSaveInstanceState(state)
    }

    override fun onStart() {
        super.onStart()
        render()
        if (statsEnabled) refreshDownloads { render() }
    }

    private fun manage() {
        val toggle = if (historyPaused) R.string.listening_resume else R.string.listening_pause
        MaterialAlertDialogBuilder(this).setTitle(R.string.listening_manage)
            .setItems(arrayOf(getString(toggle), getString(R.string.listening_erase))) { _, action ->
                if (action == 0) {
                    prefs.edit().putBoolean("paused", !historyPaused).apply()
                    PlayerActivity.musicService?.historyChanged()
                    render()
                } else confirmClear()
            }.show()
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(this).setTitle(R.string.listening_erase)
            .setMessage(R.string.listening_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.listening_erase) { _, _ ->
                // Keep the clear operation ordered with samples even if the user leaves.
                // Do not erase the recent list or claim a new start date on database failure.
                val app = applicationContext
                PlayerActivity.musicService?.historyChanged(clear = true)
                lifecycleScope.launch {
                    val success = withContext(NonCancellable) {
                        val cleared = ListeningHistory.clear(app)
                        if (cleared) {
                            app.getSharedPreferences("PLAYBACK_PROGRESS", MODE_PRIVATE).edit()
                                .remove("counterId").remove("counterMs").apply()
                            app.getSharedPreferences("PLAYBACK_CYCLES", MODE_PRIVATE).edit().clear().apply()
                            prefs.edit().remove("tracks").putLong("since", System.currentTimeMillis()).apply()
                        }
                        cleared
                    }
                    if (isDestroyed || isFinishing) return@launch
                    notice(if (success) R.string.listening_done else R.string.listening_unavailable)
                    render()
                }
            }.show()
    }

    private fun render(refresh: Boolean = false) = with(binding) {
        query?.cancel()
        paused.isVisible = historyPaused
        intro.isVisible = !statsEnabled
        ranges.isVisible = statsEnabled
        status.isVisible = statsEnabled
        if (!refresh) results.isVisible = false
        if (!statsEnabled) return@with
        val days = when (period.checkedChipId) {
            R.id.today -> 1
            R.id.week -> 7
            R.id.month -> 30
            R.id.year -> Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
            else -> 0
        }
        status.text = getString(R.string.listening_since,
            DateFormat.getDateInstance().format(Date(prefs.getLong("since", System.currentTimeMillis()))))
        query = lifecycleScope.launch {
            val rows = ListeningHistory.read(applicationContext, days)
            if (rows == null) {
                results.isVisible = false
                status.setText(R.string.listening_unavailable)
                return@launch
            }
            val tracks = MainActivity.MusicListMA.toList()
            val summary = withContext(Dispatchers.Default) { ListeningSummary(rows, tracks) }
            val seconds = summary.millis / 1000
            time.text = getString(R.string.listening_duration, seconds / 3600, seconds / 60 % 60, seconds % 60)
            plays.text = getString(R.string.listening_count, summary.plays)
            unique.text = getString(R.string.listening_count, summary.unique)
            if (refresh && results.isVisible && lastRanking == summary.top.take(10) && lastArtists == summary.artists.take(5)) {
                return@launch
            }
            lastRanking = summary.top.take(10)
            lastArtists = summary.artists.take(5)
            ranking.removeAllViews()
            empty.isVisible = summary.top.isEmpty()
            val playlist = summary.top.take(10).map { it.track }
            summary.top.take(10).forEachIndexed { index, song ->
                val row = MusicViewBinding.inflate(layoutInflater, ranking, false)
                row.imageMV.loadCover(song.track)
                row.songNameMV.text = song.track.title
                row.songAlbumMV.text = song.track.displayArtist
                row.songDuration.text = getString(R.string.listening_frequency, song.plays)
                row.moreMV.isVisible = false
                row.root.setOnClickListener { playSelection(playlist, index) }
                ranking.addView(row.root)
            }
            artistsTitle.isVisible = summary.artists.isNotEmpty()
            artists.isVisible = artistsTitle.isVisible
            artists.text = summary.artists.take(5).joinToString("\n") { (name, count) -> getString(R.string.listening_artist_count, name, count) }
            results.isVisible = true
        }
    }
}
