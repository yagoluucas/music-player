package com.harshRajpurohit.musicPlayer

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.harshRajpurohit.musicPlayer.databinding.ActivityPlayNextBinding

class PlayNext : AppCompatActivity() {
    companion object {
        var playNextList = arrayListOf<Music>()

        // Until the user builds a manual queue, the active library, favourites
        // or shuffled playlist order is the queue the player actually follows.
        internal val visibleQueue: ArrayList<Music>
            get() = if (playNextList.isEmpty() && MusicService.playback.value != null)
                PlayerActivity.musicListPA else playNextList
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
        binding.playNextRV.adapter = FavouriteAdapter(this, tracks, deletion, playNext = true)
        binding.instructionPN.isVisible = tracks.isEmpty()
        if (activeIndex in tracks.indices) binding.playNextRV.scrollToPosition(activeIndex)
    }
}
