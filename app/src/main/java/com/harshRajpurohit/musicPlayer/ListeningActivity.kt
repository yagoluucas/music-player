package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.databinding.ActivityListeningBinding
import com.harshRajpurohit.musicPlayer.databinding.MusicViewBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
                if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@launch
                if (tracks.isEmpty()) notice(R.string.listening_empty) else playSelection(tracks)
            }
        }.setNegativeButton(R.string.cancel, null).show()
}

private fun Context.notice(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

class ListeningActivity : AppCompatActivity() {
    private lateinit var binding: ActivityListeningBinding
    private val prefs by lazy { getSharedPreferences("HISTORY", MODE_PRIVATE) }
    private var query: Job? = null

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
                PlayerActivity.musicService?.historyChanged(clear = true)
                getSharedPreferences("PLAYBACK_PROGRESS", MODE_PRIVATE).edit()
                    .remove("counterId").remove("counterMs").apply()
                getSharedPreferences("PLAYBACK_CYCLES", MODE_PRIVATE).edit().clear().apply()
                prefs.edit().remove("tracks").putLong("since", System.currentTimeMillis()).apply()
                lifecycleScope.launch {
                    val success = ListeningHistory.clear(applicationContext)
                    notice(if (success) R.string.listening_done else R.string.listening_unavailable)
                    render()
                }
            }.show()
    }

    private fun render() = with(binding) {
        query?.cancel()
        paused.isVisible = historyPaused
        intro.isVisible = !statsEnabled
        ranges.isVisible = statsEnabled
        status.isVisible = statsEnabled
        results.isVisible = false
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
                status.setText(R.string.listening_unavailable)
                return@launch
            }
            val tracks = MainActivity.MusicListMA.toList()
            val summary = withContext(Dispatchers.Default) { ListeningSummary(rows, tracks) }
            val seconds = summary.millis / 1000
            time.text = getString(R.string.listening_duration, seconds / 3600, seconds / 60 % 60, seconds % 60)
            plays.text = summary.plays.toString()
            unique.text = summary.unique.toString()
            ranking.removeAllViews()
            empty.isVisible = summary.top.isEmpty()
            val playlist = summary.top.take(10).map { it.track }
            summary.top.take(10).forEachIndexed { index, song ->
                val row = MusicViewBinding.inflate(layoutInflater, ranking, false)
                row.imageMV.loadCover(song.track)
                row.songNameMV.text = song.track.title
                row.songAlbumMV.text = song.track.displayArtist
                row.songDuration.text = song.plays.toString() + "×"
                row.moreMV.isVisible = false
                row.root.setOnClickListener { playSelection(playlist, index) }
                ranking.addView(row.root)
            }
            artistsTitle.isVisible = summary.artists.isNotEmpty()
            artists.isVisible = artistsTitle.isVisible
            artists.text = summary.artists.take(5).joinToString("\n") { (name, count) -> "$name   ·   $count×" }
            results.isVisible = true
        }
    }
}
