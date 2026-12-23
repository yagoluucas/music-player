package com.harshRajpurohit.musicPlayer

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.databinding.ActivityPlaylistDetailsBinding

class PlaylistDetails : AppCompatActivity() {

    private lateinit var binding: ActivityPlaylistDetailsBinding
    private lateinit var adapter: MusicAdapter
    private var orderChanged = false
    private val index by lazy { intent.getIntExtra("index", -1) }
    private val deletion = TrackDeletion(this) {
        PlaylistActivity.musicPlaylist.ref.getOrNull(index)?.let(::render)
    }

    companion object {
        var currentPlaylistPos = -1
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        val selected = PlaylistActivity.musicPlaylist.ref.getOrNull(index) ?: return finish()
        currentPlaylistPos = index
        binding = ActivityPlaylistDetailsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = MusicAdapter(this, arrayListOf(), deletion, playlistDetails = true)
        binding.playlistDetailsRV.layoutManager = LinearLayoutManager(this)
        binding.playlistDetailsRV.adapter = adapter
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun onMove(view: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
                val moved = adapter.movePlaylistItem(from.bindingAdapterPosition, to.bindingAdapterPosition)
                if (moved) orderChanged = true
                return moved
            }

            override fun clearView(view: RecyclerView, holder: RecyclerView.ViewHolder) {
                super.clearView(view, holder)
                saveOrder()
            }

            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit
        }).attachToRecyclerView(binding.playlistDetailsRV)

        binding.backBtnPD.setOnClickListener { finish() }
        binding.addBtnPD.setOnClickListener {
            startActivity(Intent(this, SelectionActivity::class.java).putExtra("index", index))
        }
        binding.shuffleBtnPD.setOnClickListener {
            startActivity(Intent(this, PlayerActivity::class.java).apply {
                putExtra("index", 0)
                putExtra("class", "PlaylistDetailsShuffle")
            })
        }
        binding.removeAllPD.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pla_clear_title)
                .setMessage(R.string.pla_files_kept)
                .setPositiveButton(R.string.pla_clear) { _, _ ->
                    selected.playlist.removeAll { it.id in MainActivity.downloadsById }
                    saveLibrary()
                    render(selected)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun saveOrder() {
        if (!orderChanged) return
        orderChanged = false
        saveLibrary()
        PlaylistActivity.musicPlaylist.ref.getOrNull(index)?.let {
            binding.playlistImgPD.loadCover(it, it.playlist.downloadedOnly())
        }
    }

    override fun onPause() {
        saveOrder()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        val selected = PlaylistActivity.musicPlaylist.ref.getOrNull(index) ?: return finish()
        currentPlaylistPos = index
        refreshDownloads { render(selected) }
    }

    private fun render(selected: Playlist) {
        val visible = selected.playlist.downloadedOnly()
        val count = visible.size
        val hasAccess = hasAudioAccess()
        val countText = if (count == 0) getString(R.string.pla_empty)
            else resources.getQuantityString(R.plurals.song_count, count, count)
        val subtitle = if (selected.createdBy.isNotBlank()) getString(R.string.pla_creator, selected.createdBy)
            else selected.createdOn
        binding.playlistNamePD.text = selected.name
        binding.moreInfoPD.text = listOf(countText, subtitle).filter { it.isNotBlank() }.joinToString("\n")
        binding.playlistImgPD.loadCover(selected, visible)
        binding.addBtnPD.isVisible = hasAccess
        binding.shuffleBtnPD.isVisible = hasAccess && count > 0
        binding.removeAllPD.isVisible = hasAccess && count > 0
        binding.orderHint.isVisible = hasAccess && count > 1
        binding.playlistDetailsRV.isVisible = hasAccess && count > 0
        binding.emptyPD.isVisible = !hasAccess || count == 0
        binding.emptyPD.setText(if (hasAccess) R.string.empty_playlist else R.string.pla_audio_access)
        adapter.updateMusicList(visible)
    }
}
