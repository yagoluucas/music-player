package com.harshRajpurohit.musicPlayer

import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.harshRajpurohit.musicPlayer.databinding.ActivityMainBinding
import com.harshRajpurohit.musicPlayer.databinding.LibraryHeaderBinding
import com.harshRajpurohit.musicPlayer.databinding.RecentTrackBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
    companion object {
        var MusicListMA = arrayListOf<Music>()
            internal set(value) {
                field = value
                downloadsById = value.associateBy(Music::id)
            }
        internal var downloadsById: Map<String, Music> = emptyMap()
            private set
        var musicListSearch = arrayListOf<Music>()
        var search = false
        var themeIndex = 4
        val currentTheme = arrayOf(R.style.Berry, R.style.Ocean, R.style.Violet, R.style.Mint, R.style.PlayerTheme)
        var sortOrder = 0
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var tracks: MusicAdapter
    private lateinit var header: LibraryHeaderBinding
    private var reload: Job? = null
    private val deletion = TrackDeletion(this) {
        showResults()
        loadMusic()
    }
    private val lyricHits = LyricsHitsAdapter(deletion)
    private var lyricsIndex = LyricsSearch()
    private var lyricSearch: Job? = null
    private var observing = false
    private val appliedTheme = themeIndex
    private val mediaChanges = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = loadMusic(debounce = true)
    }
    private val requestAudio = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        loadMusic()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(currentTheme[themeIndex])
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.musicRV.layoutManager = LinearLayoutManager(this)
        header = LibraryHeaderBinding.inflate(layoutInflater, binding.musicRV, false)
        tracks = MusicAdapter(this, MusicListMA, deletion)
        binding.musicRV.adapter = ConcatAdapter(HeaderAdapter(header), tracks, lyricHits)
        binding.refreshLayout.setColorSchemeColors(MaterialColors.getColor(binding.root, R.attr.themeColor))
        binding.refreshLayout.setProgressBackgroundColorSchemeResource(R.color.surface_raised)
        binding.refreshLayout.setOnRefreshListener { loadMusic() }
        binding.settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.playNextBtn.setOnClickListener { startActivity(Intent(this, PlayNext::class.java)) }
        header.sort.setOnClickListener { selectOrder { loadMusic() } }
        header.shuffleBtn.setOnClickListener {
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("class", "MainActivity"))
        }
        binding.searchLyrics.setOnCheckedChangeListener { _, _ ->
            if (binding.searchView.query.isNotBlank()) {
                showResults()
                binding.musicRV.scrollToPosition(0)
            }
        }
        binding.searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                binding.searchView.clearFocus()
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                showResults()
                binding.musicRV.scrollToPosition(0)
                return true
            }
        })
        MusicService.playback.observe(this) { if (it?.isPlaying == true) showHistory() }
        AppUpdates.onLaunch(this)
    }

    override fun onStart() {
        super.onStart()
        if (appliedTheme != themeIndex) {
            recreate()
            return
        }
        loadMusic()
    }

    override fun onStop() {
        if (MusicService.playback.value != null) MusicService.checkpoint()
        if (observing) contentResolver.unregisterContentObserver(mediaChanges)
        observing = false
        reload?.cancel()
        lyricSearch?.cancel()
        lyricsIndex = LyricsSearch()
        super.onStop()
    }

    private fun loadMusic(debounce: Boolean = false) {
        reload?.cancel()
        if (!hasAudioAccess()) {
            MusicListMA = arrayListOf()
            showResults()
            return
        }
        if (!observing) {
            contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaChanges)
            observing = true
        }
        sortOrder = savedOrder()
        reload = lifecycleScope.launch {
            if (debounce) delay(350)
            MusicListMA = withContext(Dispatchers.IO) {
                try {
                    readTracks(sortOrder)
                } catch (_: SecurityException) {
                    arrayListOf()
                }
            }
            showResults()
            MusicService.restore(this@MainActivity, downloadsById)
        }
    }

    private fun showResults() {
        val query = binding.searchView.query.toString().trim()
        search = query.isNotEmpty()
        lyricSearch?.cancel()
        lyricHits.submit(emptyList())
        binding.searchView.isVisible = MusicListMA.isNotEmpty()
        binding.searchLyrics.isVisible = search && MusicListMA.isNotEmpty()
        if (!search) binding.searchLyrics.isChecked = false
        header.sort.text = resources.getStringArray(R.array.sort_labels)[sortOrder]
        if (binding.searchLyrics.isVisible && binding.searchLyrics.isChecked) {
            searchLyrics(query)
            return
        }
        musicListSearch = if (search) filterSongs(MusicListMA, query) else arrayListOf()
        val list = if (search) musicListSearch else MusicListMA
        tracks.updateMusicList(list)
        binding.refreshLayout.isRefreshing = false
        binding.emptyState.isVisible = list.isEmpty()
        binding.refreshLayout.isVisible = list.isNotEmpty()
        header.songHeading.setText(if (search) R.string.results else R.string.songs)
        header.shuffleBtn.isVisible = !search
        showHistory()
        if (list.isNotEmpty()) return
        when {
            !hasAudioAccess() -> empty(R.string.need_permission, R.string.permission_hint, R.string.grant) {
                val prefs = getSharedPreferences("PERMISSIONS", MODE_PRIVATE)
                if (prefs.getBoolean("asked", false) && !shouldShowRequestPermissionRationale(audioPermission)) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                } else {
                    prefs.edit().putBoolean("asked", true).apply()
                    requestAudio.launch(audioPermission)
                }
            }
            MusicListMA.isEmpty() -> empty(R.string.library_empty, R.string.no_tracks, R.string.download_action) {
                startActivity(Intent(this, BaixarMusicas::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
            else -> empty(R.string.no_results, R.string.try_search, R.string.clear_search) {
                binding.searchView.setQuery("", false)
            }
        }
    }

    private fun searchLyrics(query: String) {
        musicListSearch = arrayListOf()
        tracks.updateMusicList(musicListSearch)
        header.songHeading.setText(R.string.results)
        header.shuffleBtn.isVisible = false
        header.history.isVisible = false
        binding.emptyState.isVisible = false
        binding.refreshLayout.isVisible = true
        binding.refreshLayout.isRefreshing = true
        val library = MusicListMA.toList()
        lyricSearch = lifecycleScope.launch {
            delay(250)
            val hits = LyricsRepository.searchSaved(this@MainActivity, lyricsIndex, library, query)
            lyricHits.submit(hits)
            binding.refreshLayout.isRefreshing = false
            binding.refreshLayout.isVisible = hits.isNotEmpty()
            binding.emptyState.isVisible = hits.isEmpty()
            if (hits.isEmpty()) empty(R.string.no_results, R.string.lyrics_empty, R.string.clear_search) {
                binding.searchView.setQuery("", false)
            }
        }
    }

    private fun empty(title: Int, note: Int, action: Int, onClick: () -> Unit) {
        binding.emptyTitle.setText(title)
        binding.emptyNote.setText(note)
        binding.emptyAction.setText(action)
        binding.emptyAction.setOnClickListener { onClick() }
    }

    private fun showHistory() {
        val ids = recentIds()
        header.history.isVisible = false
        if (search || ids.size < 2 || MusicListMA.isEmpty()) return
        val container = header.recentTracks
        container.removeAllViews()
        for (id in ids) {
            val index = MusicListMA.indexOfFirst { it.id == id }
            if (index < 0) continue
            val track = MusicListMA[index]
            val tile = RecentTrackBinding.inflate(layoutInflater, container, false)
            tile.cover.loadCover(track)
            tile.title.text = track.title
            tile.artist.text = track.displayArtist
            tile.root.setOnLongClickListener {
                showTrackOptions(tile.root, track, deletion)
                true
            }
            tile.root.setOnClickListener {
                val source = if (track.id == PlayerActivity.nowPlayingId) "NowPlaying" else "MusicAdapter"
                startActivity(Intent(this, PlayerActivity::class.java)
                    .putExtra("class", source).putExtra("index", index))
            }
            container.addView(tile.root)
        }
        header.history.isVisible = container.childCount >= 2
    }

    private class HeaderAdapter(private val header: LibraryHeaderBinding) :
        RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            object : RecyclerView.ViewHolder(header.root) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }
}
