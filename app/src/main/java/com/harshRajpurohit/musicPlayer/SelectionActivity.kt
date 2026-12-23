package com.harshRajpurohit.musicPlayer

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.harshRajpurohit.musicPlayer.databinding.ActivitySelectionBinding

class SelectionActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySelectionBinding
    private lateinit var adapter: MusicAdapter
    private var selectionChanged = false
    private val deletion = TrackDeletion(this, ::render)

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        val index = intent.getIntExtra("index", -1)
        val selected = PlaylistActivity.musicPlaylist.ref.getOrNull(index) ?: return finish()
        PlaylistDetails.currentPlaylistPos = index
        binding = ActivitySelectionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = MusicAdapter(this, MainActivity.MusicListMA, deletion, selectionActivity = true) { count ->
            selectionChanged = true
            updateCount(count)
        }
        binding.selectionRV.layoutManager = LinearLayoutManager(this)
        binding.selectionRV.adapter = adapter
        binding.backBtnSA.setOnClickListener { finish() }
        binding.doneSA.setOnClickListener { finish() }
        updateCount(selected.playlist.downloadedOnly().size)

        binding.searchViewSA.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                binding.searchViewSA.clearFocus()
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                showResults(newText.orEmpty())
                return true
            }
        })
        binding.searchViewSA.clearFocus()
    }

    override fun onResume() {
        super.onResume()
        if (!hasAudioAccess()) return finish()
        refreshDownloads(::render)
    }

    private fun render() {
        val selected = PlaylistActivity.musicPlaylist.ref.getOrNull(PlaylistDetails.currentPlaylistPos)
        updateCount(selected?.playlist.orEmpty().downloadedOnly().size)
        showResults(binding.searchViewSA.query.toString())
    }

    override fun onPause() {
        super.onPause()
        if (selectionChanged) {
            saveLibrary()
            selectionChanged = false
        }
    }

    private fun updateCount(count: Int) {
        binding.doneSA.text = if (count == 0) getString(R.string.done)
            else getString(R.string.pla_selected, resources.getQuantityString(R.plurals.song_count, count, count))
    }

    private fun showResults(query: String) {
        val results = filterSongs(MainActivity.MusicListMA, query)
        adapter.updateMusicList(results)
        binding.emptySA.isVisible = results.isEmpty()
        binding.emptySA.setText(if (query.isBlank()) R.string.no_tracks else R.string.no_results)
    }
}
