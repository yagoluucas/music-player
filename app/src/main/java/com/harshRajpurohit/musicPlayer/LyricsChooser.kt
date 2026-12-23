package com.harshRajpurohit.musicPlayer

import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.databinding.LyricsChoiceBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Dialogs and their callbacks belong to the song that was visible when the user opened them. */
internal class LyricsChooser(
    private val activity: PlayerActivity,
    private val refresh: () -> Unit
) : DefaultLifecycleObserver {
    private var dialog: AlertDialog? = null
    private var request: Job? = null

    init {
        activity.lifecycle.addObserver(this)
    }

    override fun onDestroy(owner: LifecycleOwner) = cancel()

    fun cancel() {
        request?.cancel()
        dialog?.dismiss()
        dialog = null
    }

    fun show(track: Music) {
        cancel()
        request = activity.lifecycleScope.launch {
            val chosen = LyricsRepository.hasChoice(activity, track)
            if (activity.lyricMode() == LyricMode.OFFLINE) {
                if (chosen) dialog = MaterialAlertDialogBuilder(activity)
                    .setMessage(R.string.lyrics_choice_restore_message)
                    .setPositiveButton(R.string.lyrics_choice_restore) { _, _ -> select(track, null) }
                    .setNegativeButton(R.string.cancel, null).show()
                else showLyricsPrivacy(activity)
                return@launch
            }
            val form = LyricsChoiceBinding.inflate(activity.layoutInflater)
            val query = track.lyricQueries().lastOrNull()
            val title = (query?.title ?: track.title.withoutVideoLabels()).take(300).baseSongTitle()
            form.songTitle.setText(title)
            val artist = query?.artist ?: LyricsQuery.validated(title, track.artist.trim(), track.duration)?.artist
            form.songArtist.setText(artist.orEmpty())
            val builder = MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.lyrics_choice)
                .setView(form.root)
                .setPositiveButton(R.string.lyrics_choice_search, null)
                .setNegativeButton(R.string.cancel) { _, _ -> request?.cancel() }
                .setOnCancelListener { request?.cancel() }
            if (chosen) builder.setNeutralButton(R.string.lyrics_choice_restore) { _, _ -> select(track, null) }
            val editor = builder.show()
            dialog = editor
            val search = editor.getButton(AlertDialog.BUTTON_POSITIVE)
            search.setOnClickListener {
                val input = LyricsQuery.validated(
                    form.songTitle.text.toString().trim(), form.songArtist.text.toString().trim(), track.duration
                )
                if (input == null) {
                    form.explanation.setText(R.string.lyrics_choice_invalid)
                    return@setOnClickListener
                }
                form.explanation.setText(R.string.lyrics_loading)
                search.isEnabled = false
                request = activity.lifecycleScope.launch lookup@ {
                    val choices = LyricsRepository.alternatives(activity, input)
                    if (!editor.isShowing) return@lookup
                    search.isEnabled = true
                    when {
                        choices == null -> form.explanation.setText(R.string.lyrics_unavailable)
                        choices.isEmpty() -> form.explanation.setText(R.string.lyrics_missing)
                        else -> {
                            editor.dismiss()
                            pick(track, choices)
                        }
                    }
                }
            }
        }
    }

    private fun pick(track: Music, choices: List<LyricsRecord>) {
        val rows = choices.map {
            val time = it.duration?.takeIf { seconds -> seconds.isFinite() && seconds > 0 }
                ?.let { seconds -> " · " + formatDuration((seconds * 1_000).toLong()) }.orEmpty()
            "${it.trackName?.take(120)} · ${it.artistName?.take(80)}$time"
        }.toTypedArray()
        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.lyrics_choice_select)
            .setItems(rows) { _, index -> select(track, choices[index]) }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun select(track: Music, choice: LyricsRecord?) {
        request?.cancel()
        request = activity.lifecycleScope.launch {
            if (LyricsRepository.choose(activity, track, choice)) refresh()
            else Toast.makeText(activity, R.string.lyrics_choice_save_error, Toast.LENGTH_LONG).show()
        }
    }
}
