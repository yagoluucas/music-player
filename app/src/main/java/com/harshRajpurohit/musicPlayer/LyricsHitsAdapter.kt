package com.harshRajpurohit.musicPlayer

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.harshRajpurohit.musicPlayer.databinding.MusicViewBinding

internal class LyricsHitsAdapter(private val deletion: TrackDeletion) :
    RecyclerView.Adapter<LyricsHitsAdapter.Holder>() {
    class Holder(val ui: MusicViewBinding) : RecyclerView.ViewHolder(ui.root)

    private var hits = emptyList<LyricsHit>()

    fun submit(results: List<LyricsHit>) {
        val previous = hits.size
        hits = results
        if (previous > 0) notifyItemRangeRemoved(0, previous)
        if (hits.isNotEmpty()) notifyItemRangeInserted(0, hits.size)
    }

    override fun getItemCount() = hits.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(MusicViewBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.ui) {
        val hit = hits[position]
        val song = hit.track
        imageMV.loadCover(song)
        songNameMV.text = root.context.getString(R.string.lyrics_track, song.title, song.displayArtist)
        songAlbumMV.text = root.context.getString(R.string.lyrics_excerpt, hit.excerpt)
        songDuration.text = hit.positionMs?.let { formatDuration(it.toLong()) }.orEmpty()
        moreMV.setOnClickListener { showTrackOptions(root, song, deletion) }
        root.setOnLongClickListener {
            showTrackOptions(root, song, deletion)
            true
        }
        root.setOnClickListener {
            val index = holder.bindingAdapterPosition
            if (hits.getOrNull(index) == hit) {
                root.context.playSelection(hits.map { it.track }, index, hit.positionMs ?: 0)
            }
        }
    }
}
