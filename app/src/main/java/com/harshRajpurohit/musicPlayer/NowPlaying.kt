package com.harshRajpurohit.musicPlayer

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.harshRajpurohit.musicPlayer.databinding.FragmentNowPlayingBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class NowPlaying : Fragment(R.layout.fragment_now_playing) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentNowPlayingBinding.bind(view)
        binding.root.isVisible = false
        binding.songNameNP.isSelected = true
        binding.playPauseBtnNP.setOnClickListener {
            PlayerActivity.musicService?.handlePlayPause()
        }
        binding.nextBtnNP.setOnClickListener {
            PlayerActivity.musicService?.prevNextSong(increment = true)
        }
        binding.root.setOnClickListener {
            if (MusicService.playback.value == null) return@setOnClickListener
            startActivity(Intent(requireContext(), PlayerActivity::class.java).apply {
                putExtra("index", PlayerActivity.songPosition)
                putExtra("class", "NowPlaying")
            })
        }

        var displayed: Music? = null
        var progress: Job? = null
        MusicService.playback.observe(viewLifecycleOwner) { state ->
            progress?.cancel()
            binding.root.isVisible = state != null
            if (state == null) return@observe

            if (state.track != displayed) {
                displayed = state.track
                binding.songNameNP.text = state.track.title
                binding.songArtistNP.text = state.track.displayArtist
                binding.songImgNP.loadCover(state.track)
            }
            binding.playPauseBtnNP.setIconResource(
                if (state.isPlaying) R.drawable.pause_icon else R.drawable.play_icon
            )
            binding.playPauseBtnNP.contentDescription = if (state.isPlaying) "Pausar" else "Reproduzir"

            progress = viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    do {
                        val player = PlayerActivity.musicService?.mediaPlayer
                        val duration = player?.duration ?: 0
                        binding.progressNP.progress = if (player != null && duration > 0) {
                            (player.currentPosition.toLong() * binding.progressNP.max / duration).toInt()
                        } else 0
                        if (!state.isPlaying) break
                        delay(500L)
                    } while (true)
                }
            }
        }
    }
}
