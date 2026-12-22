package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.databinding.PlaylistViewBinding

class PlaylistViewAdapter(
    private val context: Context,
    private var playlistList: ArrayList<Playlist>,
    private val onDeleted: () -> Unit = {}
) : RecyclerView.Adapter<PlaylistViewAdapter.MyHolder>() {

    class MyHolder(val binding: PlaylistViewBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MyHolder {
        return MyHolder(PlaylistViewBinding.inflate(LayoutInflater.from(context), parent, false))
    }

    override fun onBindViewHolder(holder: MyHolder, position: Int) {
        val playlist = playlistList[position]
        val binding = holder.binding
        val visible = playlist.playlist.downloadedOnly()
        val count = visible.size
        binding.playlistName.text = playlist.name
        binding.playlistCount.text = if (count == 0) context.getString(R.string.pla_empty)
            else context.resources.getQuantityString(R.plurals.song_count, count, count)
        binding.playlistImg.loadCover(playlist, visible)
        binding.playlistDeleteBtn.contentDescription = context.getString(R.string.pla_delete_named, playlist.name)
        binding.playlistDeleteBtn.setOnClickListener {
            MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.pla_delete_title, playlist.name))
                .setMessage(R.string.pla_files_kept)
                .setPositiveButton(R.string.pla_delete) { _, _ ->
                    PlaylistActivity.musicPlaylist.ref.remove(playlist)
                    refreshPlaylist()
                    onDeleted()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        binding.root.setOnClickListener {
            val index = holder.bindingAdapterPosition
            if (index == RecyclerView.NO_POSITION) return@setOnClickListener
            context.startActivity(Intent(context, PlaylistDetails::class.java).putExtra("index", index))
        }
    }

    override fun getItemCount(): Int = playlistList.size

    fun refreshPlaylist() {
        playlistList = PlaylistActivity.musicPlaylist.ref
        notifyDataSetChanged()
    }
}
