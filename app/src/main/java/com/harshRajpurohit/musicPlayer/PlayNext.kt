package com.harshRajpurohit.musicPlayer

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import com.harshRajpurohit.musicPlayer.databinding.ActivityPlayNextBinding

class PlayNext : AppCompatActivity() {
    companion object {
        var manualQueue = false
        private val empty = arrayListOf<Music>()

        internal val visibleQueue: ArrayList<Music>
            get() = if (MusicService.playback.value != null) PlayerActivity.musicListPA else empty

        internal fun edited() {
            manualQueue = true
            MusicService.queueChanged()
        }
    }

    private lateinit var binding: ActivityPlayNextBinding
    private var displayedQueue: List<Music>? = null
    private var activeIndex = -1
    private val deletion = TrackDeletion(this, ::render)

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        binding = ActivityPlayNextBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.playNextRV.layoutManager = LinearLayoutManager(this)
        binding.backBtnPN.setOnClickListener { finish() }
        binding.saveQueue.setOnClickListener {
            val snapshot = visibleQueue.toList()
            if (snapshot.isNotEmpty()) showCreatePlaylist(snapshot, R.string.queue_save) {
                Snackbar.make(binding.root, "Fila salva como playlist", Snackbar.LENGTH_SHORT).show()
            }
        }
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun onMove(view: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
                val adapter = view.adapter as? FavouriteAdapter ?: return false
                return adapter.move(from.bindingAdapterPosition, to.bindingAdapterPosition)
            }
            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit
        }).attachToRecyclerView(binding.playNextRV)
        MusicService.playback.observe(this) {
            if (displayedQueue !== visibleQueue) render()
            else if (activeIndex != PlayerActivity.songPosition) {
                val previous = activeIndex
                activeIndex = PlayerActivity.songPosition
                if (previous in visibleQueue.indices) binding.playNextRV.adapter?.notifyItemChanged(previous)
                if (activeIndex in visibleQueue.indices) binding.playNextRV.adapter?.notifyItemChanged(activeIndex)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val tracks = visibleQueue
        displayedQueue = tracks
        activeIndex = PlayerActivity.songPosition
        binding.playNextRV.adapter = FavouriteAdapter(this, tracks, deletion, playNext = true) {
            activeIndex = PlayerActivity.songPosition
            binding.dragHint.isVisible = tracks.size > 1
        }
        binding.dragHint.isVisible = tracks.size > 1
        binding.saveQueue.isVisible = tracks.isNotEmpty()
        binding.instructionPN.isVisible = tracks.isEmpty()
        if (activeIndex in tracks.indices) binding.playNextRV.scrollToPosition(activeIndex)
    }
}
