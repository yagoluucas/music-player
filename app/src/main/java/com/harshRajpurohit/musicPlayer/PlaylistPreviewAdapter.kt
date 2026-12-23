package com.harshRajpurohit.musicPlayer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.harshRajpurohit.musicPlayer.databinding.DownloadPlaylistTrackBinding

internal class PlaylistPreviewAdapter(
    val selection: PlaylistSelection,
    private val onChange: () -> Unit
) : RecyclerView.Adapter<PlaylistPreviewAdapter.Row>() {

    inner class Row(val views: DownloadPlaylistTrackBinding) : RecyclerView.ViewHolder(views.root) {
        init {
            views.root.setOnClickListener {
                val index = bindingAdapterPosition
                if (index == RecyclerView.NO_POSITION) return@setOnClickListener
                selection.toggle(index)
                views.tick.isSelected = selection.isSelected(index)
                onChange()
            }
            views.root.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = CheckBox::class.java.name
                    info.isCheckable = host.isEnabled
                    info.isChecked = views.tick.isSelected
                }
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
        Row(DownloadPlaylistTrackBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = selection.tracks.size

    override fun onBindViewHolder(holder: Row, position: Int) = with(holder.views) {
        val track = selection.tracks[position]
        title.text = if (track.available) track.title
            else root.context.getString(R.string.playlist_unavailable_position, position + 1)
        duration.text = when {
            !track.available -> track.title
            track.durationSeconds == null -> root.context.getString(R.string.playlist_duration_unknown)
            else -> formatDuration(track.durationSeconds * 1000L)
        }
        if (track.available) {
            val hint = when {
                selection.saved(track) -> R.string.playlist_already_here
                selection.similarTitle(track) -> R.string.playlist_title_hint
                else -> R.string.playlist_new_video
            }
            duration.text = root.context.getString(R.string.playlist_row_info, root.context.getString(hint), duration.text)
        }
        tick.isSelected = selection.isSelected(position)
        tick.isVisible = track.available
        root.isEnabled = track.available
        root.alpha = if (track.available) 1f else 0.55f
        root.contentDescription = listOf(title.text, duration.text).joinToString(", ")
        Glide.with(cover).load(track.thumbnailUrl).placeholder(R.drawable.record)
            .error(R.drawable.record).centerCrop().into(cover)
        Unit
    }
}
