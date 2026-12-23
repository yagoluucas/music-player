package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.google.android.material.snackbar.Snackbar
import com.harshRajpurohit.musicPlayer.databinding.FavouriteViewBinding

internal class FavouriteAdapter(
    private val context: Context,
    private val musicList: ArrayList<Music>,
    private val deletion: TrackDeletion,
    private val playNext: Boolean = false
) : RecyclerView.Adapter<FavouriteAdapter.MyHolder>() {

    class MyHolder(val binding: FavouriteViewBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MyHolder {
        return MyHolder(FavouriteViewBinding.inflate(LayoutInflater.from(context), parent, false))
    }

    override fun onBindViewHolder(holder: MyHolder, position: Int) {
        val song = musicList[position]
        val binding = holder.binding
        binding.songNameFV.text = song.title
        if (playNext) binding.songNameFV.setTextColor(
            if (position == PlayerActivity.songPosition && song.id == PlayerActivity.nowPlayingId)
                MaterialColors.getColor(binding.root, R.attr.themeColor)
            else ContextCompat.getColor(context, R.color.ink)
        )
        binding.songArtistFV.text = song.displayArtist
        binding.songImgFV.loadCover(song)
        binding.root.setOnClickListener {
            val index = holder.bindingAdapterPosition
            if (index == RecyclerView.NO_POSITION) return@setOnClickListener
            context.startActivity(Intent(context, PlayerActivity::class.java).apply {
                putExtra("index", index)
                val source = when {
                    !playNext -> "FavouriteAdapter"
                    index == PlayerActivity.songPosition && song.id == PlayerActivity.nowPlayingId -> "NowPlaying"
                    else -> "PlayNext"
                }
                putExtra("class", source)
            })
        }
        binding.moreFV.setOnClickListener {
            if (playNext) showTrackOptions(binding.root, song, deletion) { removeFromQueue(holder) }
            else showTrackOptions(binding.root, song, deletion)
        }
        binding.root.setOnLongClickListener { binding.moreFV.performClick() }
    }

    private fun removeFromQueue(holder: MyHolder) {
        val index = holder.bindingAdapterPosition
        if (index !in musicList.indices) return
        if (index == PlayerActivity.songPosition) {
            Snackbar.make(holder.itemView, "A música atual precisa ficar na fila", Snackbar.LENGTH_SHORT).show()
            return
        }
        if (index < PlayerActivity.songPosition) PlayerActivity.songPosition--
        musicList.removeAt(index)
        PlayerActivity.musicListPA = ArrayList(musicList)
        MusicService.queueChanged()
        notifyItemRemoved(index)
    }

    override fun getItemCount(): Int = musicList.size
}
