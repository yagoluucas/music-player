package com.harshRajpurohit.musicPlayer

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.addCallback
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.harshRajpurohit.musicPlayer.databinding.ActivityPlayerBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Replaces the cover only. Transport, elapsed time and the playback clock stay with the player. */
internal class LyricsPanel(
    private val activity: PlayerActivity,
    private val player: ActivityPlayerBinding
) {
    private val ui = player.lyricsPanel
    private val accent = MaterialColors.getColor(player.root, R.attr.themeColor)
    private val muted = ContextCompat.getColor(activity, R.color.ink_muted)
    private val layout = LinearLayoutManager(activity)
    private var track: Music? = null
    private var request: Job? = null
    private var timed: LyricsResult.Synced? = null
    private var offsetMs = 0
    private val chooser = LyricsChooser(activity) { load() }
    private val back = activity.onBackPressedDispatcher.addCallback(activity, enabled = false) {
        if (ui.timing.isVisible) editTiming(false) else show(false)
    }

    fun bind() = with(ui) {
        player.lyricsBtnPA.setOnClickListener { show(!root.isVisible) }
        retry.setOnClickListener { load() }
        choose.setOnClickListener { track?.let(chooser::show) }
        options.setOnClickListener { track?.let(chooser::show) }
        lines.layoutManager = layout
        lines.itemAnimator = null
        lines.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(view: RecyclerView, state: Int) {
                if (timed != null && state == RecyclerView.SCROLL_STATE_DRAGGING) {
                    editTiming(false)
                    follow.isVisible = true
                }
            }
        })
        follow.setOnClickListener { resumeFollowing() }
        adjust.setOnClickListener {
            resumeFollowing()
            editTiming(true)
        }
        earlier.setOnClickListener { setDelay(offsetMs - 500) }
        later.setOnClickListener { setDelay(offsetMs + 500) }
        reset.setOnClickListener { setDelay(0) }
        done.setOnClickListener { editTiming(false) }
    }

    fun onTrackChanged(song: Music) {
        chooser.cancel()
        track = song
        if (ui.root.isVisible) load()
    }

    private fun show(open: Boolean) {
        ui.root.isVisible = open
        player.songImgPA.isVisible = !open
        back.isEnabled = open
        with(player.lyricsBtnPA) {
            setText(if (open) R.string.lyrics_close else R.string.lyrics_open)
            setIconResource(if (open) R.drawable.cover_icon else R.drawable.lyrics_icon)
            val tint = if (open) accent else muted
            setTextColor(tint)
            iconTint = ColorStateList.valueOf(tint)
        }
        if (open) load() else {
            chooser.cancel()
            request?.cancel()
            timed = null
            ui.lines.adapter = null
        }
    }

    private fun load() {
        val song = track ?: return
        request?.cancel()
        timed = null
        ui.lines.adapter = null
        ui.follow.isVisible = false
        notice(R.string.lyrics_loading)
        request = activity.lifecycleScope.launch {
            // load suspends on IO. Cancellation prevents an old response replacing the next song.
            when (val result = LyricsRepository.load(activity, song)) {
                is LyricsResult.Synced -> {
                    timed = result
                    offsetMs = LyricsRepository.offsetMs(activity, song)
                    renderOffset()
                    display(result.lines.map { it.text })
                }
                is LyricsResult.Plain -> display(result.text.lines())
                LyricsResult.Instrumental -> notice(R.string.lyrics_instrumental)
                LyricsResult.NotFound -> notice(
                    if (activity.lyricMode() == LyricMode.OFFLINE) R.string.lyrics_offline
                    else R.string.lyrics_missing
                )
                LyricsResult.Unavailable -> notice(R.string.lyrics_unavailable)
            }
        }
    }

    private fun notice(message: Int) = with(ui) {
        lines.isVisible = false
        footer.isVisible = false
        timing.isVisible = false
        notice.isVisible = true
        status.setText(message)
        loading.isVisible = message == R.string.lyrics_loading
        retry.isVisible = message == R.string.lyrics_unavailable
        choose.isVisible = message == R.string.lyrics_missing || message == R.string.lyrics_instrumental
    }

    private fun display(text: List<String>) = with(ui) {
        notice.isVisible = false
        lines.isVisible = true
        footer.isVisible = true
        val synced = timed != null
        adjust.isVisible = synced
        source.setText(if (synced) R.string.lyrics_source else R.string.lyrics_plain)
        val active = timed?.indexAt(MusicService.positionMs().toLong(), offsetMs) ?: -1
        val adapter = LineAdapter(text, active, if (synced) ::seek else null)
        lines.adapter = adapter
        lines.doOnLayout { view ->
            // Wait until RecyclerView has finished laying out the first frame.
            // A paused track may never issue another position change.
            view.post {
                if (lines.adapter !== adapter) return@post
                view.setPadding(0, 0, 0, if (synced) view.height / 2 else 0)
                if (synced) resumeFollowing() else layout.scrollToPositionWithOffset(0, 0)
            }
        }
    }

    private fun seek(index: Int) {
        val line = timed?.lines?.getOrNull(index) ?: return
        val position = (line.timeMs + offsetMs).coerceIn(0, player.seekBarPA.max.toLong()).toInt()
        MusicService.seekToPosition(position)
        resumeFollowing(position)
    }

    private fun editTiming(edit: Boolean) {
        ui.timing.isVisible = edit
        ui.footer.isVisible = !edit
    }

    private fun setDelay(ms: Int) {
        val song = track ?: return
        val limit = LyricsRepository.MAX_OFFSET_MS
        offsetMs = ms.coerceIn(-limit, limit)
        LyricsRepository.setOffsetMs(activity, song, offsetMs)
        renderOffset()
        resumeFollowing()
    }

    private fun renderOffset() = with(ui) {
        offset.text = when {
            offsetMs == 0 -> activity.getString(R.string.lyrics_zero)
            offsetMs < 0 -> activity.getString(R.string.lyrics_before, -offsetMs / 1000.0)
            else -> activity.getString(R.string.lyrics_after, offsetMs / 1000.0)
        }
        earlier.isEnabled = offsetMs > -LyricsRepository.MAX_OFFSET_MS
        later.isEnabled = offsetMs < LyricsRepository.MAX_OFFSET_MS
        reset.isEnabled = offsetMs != 0
        adjust.text = if (offsetMs == 0) activity.getString(R.string.lyrics_adjust) else offset.text
    }

    private fun resumeFollowing(position: Int = MusicService.positionMs()) {
        ui.follow.isVisible = false
        ui.lines.stopScroll()
        updatePosition(position, force = true)
    }

    fun updatePosition(position: Int, force: Boolean = false) {
        val index = timed?.indexAt(position.toLong(), offsetMs) ?: return
        val adapter = ui.lines.adapter as? LineAdapter ?: return
        if (index == adapter.active && !force) return
        adapter.highlight(index)
        if (ui.follow.isVisible) return
        val target = index.coerceAtLeast(0)
        val row = layout.findViewByPosition(target)
        val top = if (target == 0) 0 else ui.lines.height / 3
        if (row == null || force) layout.scrollToPositionWithOffset(target, top)
        else ui.lines.smoothScrollBy(0, row.top - top)
    }

    private inner class LineAdapter(
        private val text: List<String>,
        initialIndex: Int,
        private val onSeek: ((Int) -> Unit)?
    ) : RecyclerView.Adapter<LineHolder>() {
        var active = initialIndex
            private set

        fun highlight(index: Int) {
            if (active == index) return
            val previous = active
            active = index
            if (previous >= 0) notifyItemChanged(previous)
            if (index >= 0) notifyItemChanged(index)
        }

        override fun getItemCount() = text.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LineHolder {
            val row = LayoutInflater.from(parent.context)
                .inflate(R.layout.lyric_line, parent, false) as TextView
            val holder = LineHolder(row)
            if (onSeek != null) {
                row.setBackgroundResource(android.R.drawable.list_selector_background)
                row.setOnClickListener {
                    val index = holder.bindingAdapterPosition
                    if (index != RecyclerView.NO_POSITION) onSeek.invoke(index)
                }
            }
            return holder
        }

        override fun onBindViewHolder(holder: LineHolder, position: Int) {
            holder.label.text = text[position]
            holder.label.setTextColor(when {
                onSeek == null -> ContextCompat.getColor(activity, R.color.ink)
                position == active -> accent
                else -> muted
            })
        }
    }

    private class LineHolder(val label: TextView) : RecyclerView.ViewHolder(label)
}
