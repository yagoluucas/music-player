package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.content.Intent
import android.text.SpannableStringBuilder
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.text.bold
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.harshRajpurohit.musicPlayer.databinding.MoreFeaturesBinding
import com.harshRajpurohit.musicPlayer.databinding.MusicViewBinding

internal class MusicAdapter(
    private val context: Context,
    private var musicList: ArrayList<Music>,
    private val deletion: TrackDeletion,
    private val playlistDetails: Boolean = false,
    private val selectionActivity: Boolean = false,
    private val onSelectionChanged: (Int) -> Unit = {}
) : RecyclerView.Adapter<MusicAdapter.MyHolder>() {

    class MyHolder(val binding: MusicViewBinding) : RecyclerView.ViewHolder(binding.root)

    private var activeId: String? = null

    init {
        if (!selectionActivity && context is LifecycleOwner) {
            MusicService.playback.observe(context) { playback ->
                val previous = activeId
                activeId = playback?.track?.id
                if (previous != activeId) {
                    musicList.forEachIndexed { index, song ->
                        if (song.id == previous || song.id == activeId) notifyItemChanged(index)
                    }
                }
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MyHolder {
        val holder = MyHolder(MusicViewBinding.inflate(LayoutInflater.from(context), parent, false))
        if (playlistDetails) {
            for ((distance, label) in listOf(-1 to R.string.queue_move_up, 1 to R.string.queue_move_down)) {
                ViewCompat.addAccessibilityAction(holder.itemView, context.getString(label)) { _, _ ->
                    val from = holder.bindingAdapterPosition
                    val moved = movePlaylistItem(from, from + distance)
                    if (moved) context.saveLibrary()
                    moved
                }
            }
        }
        return holder
    }

    override fun onBindViewHolder(holder: MyHolder, position: Int) {
        val song = musicList[position]
        val binding = holder.binding
        binding.songNameMV.text = song.title
        binding.songNameMV.setTextColor(
            if (song.id == activeId) MaterialColors.getColor(binding.root, R.attr.themeColor)
            else ContextCompat.getColor(context, R.color.ink)
        )
        binding.songAlbumMV.text = song.displayArtist
        binding.songDuration.text = formatDuration(song.duration)
        binding.imageMV.loadCover(song)
        if (!playlistDetails) binding.root.setOnLongClickListener {
            showTrackOptions(binding.root, song, deletion)
            true
        }

        if (selectionActivity) {
            val playlist = PlaylistActivity.musicPlaylist.ref[PlaylistDetails.currentPlaylistPos].playlist
            fun updateCheckmark() {
                val selected = playlist.any { it.id == song.id }
                binding.moreMV.setImageResource(if (selected) R.drawable.check_icon else R.drawable.add_icon)
                binding.moreMV.setColorFilter(
                    if (selected) MaterialColors.getColor(binding.moreMV, R.attr.themeColor)
                    else ContextCompat.getColor(context, R.color.ink)
                )
                binding.moreMV.contentDescription = context.getString(
                    if (selected) R.string.pla_remove else R.string.pla_add
                )
            }
            updateCheckmark()
            binding.root.setOnClickListener {
                if (!playlist.removeAll { it.id == song.id }) playlist.add(song)
                updateCheckmark()
                onSelectionChanged(playlist.downloadedOnly().size)
            }
            binding.moreMV.setOnClickListener { binding.root.performClick() }
            return
        }

        binding.moreMV.setOnClickListener { showTrackOptions(binding.root, song, deletion) }
        binding.root.setOnClickListener {
            val index = holder.bindingAdapterPosition
            if (index == RecyclerView.NO_POSITION) return@setOnClickListener
            val source = when {
                playlistDetails -> "PlaylistDetailsAdapter"
                MainActivity.search -> "MusicAdapterSearch"
                song.id == PlayerActivity.nowPlayingId -> "NowPlaying"
                else -> "MusicAdapter"
            }
            context.startActivity(Intent(context, PlayerActivity::class.java).apply {
                putExtra("index", if (source == "NowPlaying") PlayerActivity.songPosition else index)
                putExtra("class", source)
            })
        }
    }

    fun movePlaylistItem(from: Int, to: Int): Boolean {
        if (!playlistDetails) return false
        val playlist = PlaylistActivity.musicPlaylist.ref.getOrNull(PlaylistDetails.currentPlaylistPos) ?: return false
        if (!playlist.playlist.moveVisibleTrack(musicList, MainActivity.downloadsById.keys, from, to)) return false
        notifyItemMoved(from, to)
        return true
    }

    override fun getItemCount(): Int = musicList.size

    fun updateMusicList(searchList: ArrayList<Music>) {
        musicList = ArrayList(searchList)
        notifyDataSetChanged()
    }

}

internal fun showTrackOptions(
    anchor: View, song: Music, deletion: TrackDeletion, removeFromQueue: (() -> Unit)? = null
) {
    val context = anchor.context
    val actions = MoreFeaturesBinding.inflate(LayoutInflater.from(context))
    actions.cover.loadCover(song)
    actions.title.text = song.title
    actions.artist.text = song.displayArtist
    val dialog = MaterialAlertDialogBuilder(context)
        .setView(actions.root)
        .show()
    if (song.deletionMediaId == null && PreviousLibrary.fileName(song) == null) {
        actions.deleteBtn.visibility = View.GONE
    }
    actions.deleteBtn.setOnClickListener {
        dialog.dismiss()
        deletion.confirm(song)
    }
    fun enqueue(next: Boolean) {
        dialog.dismiss()
        val tracks = PlayerActivity.musicListPA
        val index = PlayerActivity.songPosition
        if (MusicService.playback.value == null || index !in tracks.indices) {
            Snackbar.make(anchor, "Toque uma música primeiro", Snackbar.LENGTH_SHORT).show()
            return
        }
        val cycle = PlayerActivity.cycle
        if (cycle != null && (tracks[index].id == song.id || song.id in PlaybackStore(context).heard(cycle))) {
            Snackbar.make(anchor, "Já tocou neste ciclo. Toque na faixa para repetir.", Snackbar.LENGTH_LONG).show()
            return
        }
        PlayerActivity.songPosition = tracks.enqueue(song, index, next, unique = cycle != null)
        PlayNext.edited()
        val status = if (next) "A música vai tocar a seguir" else "Música adicionada ao fim da fila"
        Snackbar.make(anchor, status, Snackbar.LENGTH_SHORT).show()
    }
    if (removeFromQueue != null) {
        actions.playSoon.visibility = View.GONE
        actions.AddToPNBtn.setText(R.string.queue_remove)
        actions.AddToPNBtn.setIconResource(R.drawable.remove_icon)
        actions.AddToPNBtn.setOnClickListener {
            dialog.dismiss()
            removeFromQueue()
        }
    } else {
        actions.playSoon.setOnClickListener { enqueue(next = true) }
        actions.AddToPNBtn.setOnClickListener { enqueue(next = false) }
    }
    actions.infoBtn.setOnClickListener {
        dialog.dismiss()
        val details = SpannableStringBuilder()
            .bold { append("Artista\n") }.append(song.displayArtist)
            .bold { append("\n\nDuração\n") }.append(formatDuration(song.duration))
            .bold { append("\n\nArquivo\n") }.append(song.path)
        MaterialAlertDialogBuilder(context)
            .setTitle(song.title)
            .setMessage(details)
            .setPositiveButton("Fechar", null)
            .show()
    }
}
